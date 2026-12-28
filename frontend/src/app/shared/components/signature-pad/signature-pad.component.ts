import { Component, ElementRef, ViewChild, inject, input, model, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, currentPosition } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { IconComponent } from '../icon/icon.component';

/** Finger / stylus signature pad -> uploaded as PNG -> [{fileId}] */
@Component({
  selector: 'app-signature-pad',
  templateUrl: './signature-pad.component.html',
  styleUrl: './signature-pad.component.scss',
})
export class SignaturePadComponent {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private toast = inject(ToastService);
  @ViewChild('c') canvas?: ElementRef<HTMLCanvasElement>;
  value = model<any[]>([]);
  readonly = input(false);
  busy = signal(false);
  dirty = false;
  private drawing = false;

  private ctx() {
    const c = this.canvas!.nativeElement;
    const x = c.getContext('2d')!;
    x.lineWidth = 2.5;
    x.lineCap = 'round';
    x.strokeStyle = '#0d47a1';
    return { c, x };
  }

  private pt(e: PointerEvent) {
    const c = this.canvas!.nativeElement;
    const r = c.getBoundingClientRect();
    return [((e.clientX - r.left) * c.width) / r.width, ((e.clientY - r.top) * c.height) / r.height];
  }

  down(e: PointerEvent) {
    this.drawing = true;
    const { x } = this.ctx();
    const [px, py] = this.pt(e);
    x.beginPath();
    x.moveTo(px, py);
  }

  move(e: PointerEvent) {
    if (!this.drawing) return;
    const { x } = this.ctx();
    const [px, py] = this.pt(e);
    x.lineTo(px, py);
    x.stroke();
    this.dirty = true;
  }

  up() {
    this.drawing = false;
  }

  clear() {
    const { c, x } = this.ctx();
    x.clearRect(0, 0, c.width, c.height);
    this.dirty = false;
  }

  async save() {
    this.busy.set(true);
    try {
      const blob: Blob = await new Promise((res) => this.canvas!.nativeElement.toBlob((b) => res(b!), 'image/png'));
      const a = await this.api.upload(new File([blob], 'signature.png', { type: 'image/png' }));
      this.value.set([{ fileId: a.id, fileName: a.fileName, contentType: 'image/png' }]);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
