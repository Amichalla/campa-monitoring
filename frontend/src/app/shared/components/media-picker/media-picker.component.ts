import { Component, ElementRef, OnDestroy, effect, inject, input, model, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, currentPosition } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { apiUrl } from '../../../core/config/api-url';
import { IconComponent } from '../icon/icon.component';

export interface CameraSettings {
  zoom?: number;
  iso?: number;
  exposureCompensation?: number;
  brightness?: number; // 100 = normal
  contrast?: number;
  saturation?: number;
}

type Pos = Awaited<ReturnType<typeof currentPosition>> | null;

const CAMERA_DEFAULTS: CameraSettings = { zoom: 3, brightness: 130, contrast: 100, saturation: 100 };

/** Camera / file picker with compression and automatic geo-tagging. Value: [{fileId, fileName, contentType, caption, credit, latitude, longitude}] */
@Component({
  selector: 'app-media-picker',
  imports: [IconComponent, FormsModule],
  templateUrl: './media-picker.component.html',
  styleUrl: './media-picker.component.scss',
})
export class MediaPickerComponent implements OnDestroy {
  private api = inject(ApiService);
  private auth = inject(AuthService);
  private toast = inject(ToastService);

  value = model<any[]>([]);
  accept = input('image/*');
  multiple = input(true);
  readonly = input(false);
  captions = input(false);
  publicFile = input(false);
  publicUrls = input(false);
  geotag = input(true);
  label = input('');
  cameraSettings = input<CameraSettings>({});
  busy = signal(false);
  dropping = signal(false);
  stream = signal<MediaStream | null>(null);
  capturing = signal(false);
  digitalZoom = signal(1);
  pending = signal<{ file: File; pos: Pos }[]>([]);
  private camDialog = viewChild<ElementRef<HTMLDialogElement>>('dlg');
  private opening = false;
  private destroyed = false;
  private onOnline = () => this.retry();

  constructor() {
    effect(() => {
      const d = this.camDialog()?.nativeElement;
      if (d && !d.open) d.showModal();
    });
    window.addEventListener('online', this.onOnline);
  }

  private settings(): CameraSettings {
    return { ...CAMERA_DEFAULTS, ...this.cameraSettings() };
  }

  filter() {
    const s = this.settings();
    return `brightness(${s.brightness}%) contrast(${s.contrast}%) saturate(${s.saturation}%)`;
  }

  async openCamera() {
    if (this.opening || this.stream()) return;
    this.opening = true;
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: 'environment', width: { ideal: 1920 }, height: { ideal: 1080 } },
      });
      if (this.destroyed) { stream.getTracks().forEach((t) => t.stop()); return; }
      this.digitalZoom.set(1);
      this.stream.set(stream);
      await this.applySettings(stream.getVideoTracks()[0]);
    } catch {
      this.toast.err('Camera open nahi hua. Permission aur HTTPS check karein.');
    } finally {
      this.opening = false;
    }
  }

  private async applySettings(track: MediaStreamTrack) {
    const caps: any = track.getCapabilities?.() ?? {};
    const cfg = this.settings();
    let hardwareZoom = 1;
    for (const key of ['zoom', 'iso', 'exposureCompensation'] as const) {
      const value = cfg[key];
      const range = caps[key];
      if (value === undefined || !range) continue;
      const v = Math.min(range.max, Math.max(range.min, value));
      const c: any = { [key]: v };
      if (key === 'iso') c.exposureMode = 'manual';
      try {
        await track.applyConstraints({ advanced: [c] });
        if (key === 'zoom') hardwareZoom = v;
      } catch (e) { console.warn(key, 'apply nahi hua', e); }
    }
    // phone jitna zoom na de sake, baaki software se
    this.digitalZoom.set(Math.max(1, (cfg.zoom ?? 1) / hardwareZoom));
  }

  async takePhoto(video: HTMLVideoElement) {
    if (!video.videoWidth || this.capturing()) return;
    this.capturing.set(true);

    const z = this.digitalZoom();
    const sw = video.videoWidth / z, sh = video.videoHeight / z;
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(sw);
    canvas.height = Math.round(sh);
    const ctx = canvas.getContext('2d')!;
    ctx.drawImage(video, (video.videoWidth - sw) / 2, (video.videoHeight - sh) / 2, sw, sh, 0, 0, canvas.width, canvas.height);
    this.applyColors(ctx, canvas.width, canvas.height);

    const pos: Pos = this.geotag() ? await currentPosition(15000) : null;
    if (this.geotag()) this.stamp(ctx, canvas.width, canvas.height, pos);

    canvas.toBlob((blob) => {
      this.capturing.set(false);
      if (!blob) return;
      this.closeCamera();
      this.upload([new File([blob], `photo-${Date.now()}.jpg`, { type: 'image/jpeg' })], pos);
    }, 'image/jpeg', 0.92);
  }

  private stamp(ctx: CanvasRenderingContext2D, w: number, h: number, pos: Pos) {
    const lines = [
      pos ? `Lat: ${pos.lat.toFixed(6)}  Lng: ${pos.lng.toFixed(6)}` : 'Location not available',
      new Date().toLocaleString('en-IN'),
    ];
    const size = Math.max(14, Math.round(w / 30));
    const bar = size * 3;
    ctx.fillStyle = 'rgba(0,0,0,0.55)';
    ctx.fillRect(0, h - bar, w, bar);
    ctx.fillStyle = '#fff';
    ctx.font = `${size}px sans-serif`;
    lines.forEach((t, i) => ctx.fillText(t, size / 2, h - bar + size * (1.2 + i * 1.3), w - size));
  }

  private applyColors(ctx: CanvasRenderingContext2D, w: number, h: number) {
    const { brightness = 100, contrast = 100, saturation = 100 } = this.settings();
    if (brightness === 100 && contrast === 100 && saturation === 100) return;
    const img = ctx.getImageData(0, 0, w, h);
    const d = img.data;
    const adjust = (x: number) =>
      Math.min(255, Math.max(0, (Math.min(255, (x * brightness) / 100) - 127.5) * (contrast / 100) + 127.5));
    for (let i = 0; i < d.length; i += 4) {
      const r = adjust(d[i]), g = adjust(d[i + 1]), b = adjust(d[i + 2]);
      const gray = 0.2126 * r + 0.7152 * g + 0.0722 * b;
      d[i] = gray + ((r - gray) * saturation) / 100;
      d[i + 1] = gray + ((g - gray) * saturation) / 100;
      d[i + 2] = gray + ((b - gray) * saturation) / 100;
    }
    ctx.putImageData(img, 0, 0);
  }

  closeCamera() {
    this.stream()?.getTracks().forEach((t) => t.stop());
    this.stream.set(null);
  }

  retry() {
    if (this.busy() || !this.pending().length) return;
    const list = this.pending();
    this.pending.set([]);
    (async () => { for (const p of list) await this.upload([p.file], p.pos); })();
  }

  ngOnDestroy() {
    this.destroyed = true;
    window.removeEventListener('online', this.onOnline);
    this.closeCamera();
  }

  dragOver(e: DragEvent) {
    if (this.readonly() || !e.dataTransfer?.types?.includes('Files')) return;
    e.preventDefault();
    this.dropping.set(true);
  }

  dropped(e: DragEvent) {
    if (this.readonly() || !e.dataTransfer?.files?.length) return;
    e.preventDefault();
    this.dropping.set(false);
    if (this.isImageOnlyAccept()) {
      this.toast.err('Use Camera capture for photo evidence');
      return;
    }
    let files = Array.from(e.dataTransfer.files).filter((f) => this.accepts(f));
    if (!this.multiple()) files = files.slice(0, 1);
    if (!files.length) { this.toast.err('File type not allowed here'); return; }
    this.upload(files);
  }

  private accepts(f: File) {
    const rules = this.accept().split(',').map((x) => x.trim().toLowerCase()).filter(Boolean);
    const n = f.name.toLowerCase();
    const t = (f.type || '').toLowerCase();
    return !rules.length || rules.some((r) => (r.endsWith('/*') ? t.startsWith(r.slice(0, -1)) : r.startsWith('.') ? n.endsWith(r) : t === r));
  }

  url(id: number) {
    return this.publicUrls() ? apiUrl(`/api/public/files/${id}`) : this.auth.fileUrl(id);
  }

  isImage(m: any) {
    return (m.contentType || '').startsWith('image/') || /\.(jpe?g|png|gif|webp)$/i.test(m.fileName || '');
  }

  isVideo(m: any) {
    return (m.contentType || '').startsWith('video/') || /\.(mp4|webm|mov|m4v)$/i.test(m.fileName || '');
  }

  docIcon(m: any) {
    const n = (m.fileName || '').toLowerCase();
    if (n.endsWith('.pdf')) return 'pdf';
    if (/\.(xlsx?|csv|ods)$/.test(n)) return 'excel';
    if (/\.(pptx?|odp)$/.test(n)) return 'slides';
    if (/\.(zip|kmz)$/.test(n)) return 'archive';
    if (/\.(mp3|m4a|wav|ogg)$/.test(n)) return 'mic';
    return 'file-text';
  }

  async picked(ev: Event) {
    const inp = ev.target as HTMLInputElement;
    const files = Array.from(inp.files || []);
    inp.value = '';
    if (!files.length) return;
    await this.upload(files);
  }

  private async upload(files: File[], known?: Pos) {
    this.busy.set(true);
    const pos: Pos = known !== undefined ? known : this.geotag() ? await currentPosition(8000) : null;
    for (const f of files) {
      if (!navigator.onLine) {
        this.pending.update((l) => [...l, { file: f, pos }]);
        continue;
      }
      try {
        const a = await this.api.upload(f, { latitude: pos?.lat, longitude: pos?.lng, publicFile: this.publicFile() });
        const ref = { fileId: a.id, fileName: a.fileName, contentType: a.contentType, sizeBytes: a.sizeBytes, latitude: a.latitude ?? pos?.lat, longitude: a.longitude ?? pos?.lng, capturedAt: a.capturedAt };
        this.value.set(this.multiple() ? [...(this.value() || []), ref] : [ref]);
      } catch (e) {
        this.pending.update((l) => [...l, { file: f, pos }]);
        this.toast.err('Upload failed: ' + errorMessage(e));
      }
    }
    this.busy.set(false);
  }

  remove(i: number) {
    const l = [...(this.value() || [])];
    l.splice(i, 1);
    this.value.set(l);
  }

  touch() {
    this.value.set([...(this.value() || [])]);
  }

  isImageOnlyAccept(): boolean {
    const rules = this.accept().split(',').map((x) => x.trim().toLowerCase()).filter(Boolean);
    return !!rules.length && rules.every((r) => r.startsWith('image/'));
  }
}