import { Component, input, output, signal } from '@angular/core';
import { IconComponent } from '../../components/icon/icon.component';

export interface RejectedFile {
  file: File;
  reason: string;
}

/**
 * Drag & drop / tap-to-browse file picker with type + size validation.
 * Emits accepted files; uploading is left to the caller (ApiService.upload).
 *
 * <app-ui-file-upload accept="application/pdf" [maxSizeMb]="20" (files)="onFiles($event)" />
 */
@Component({
  selector: 'app-ui-file-upload',
  imports: [IconComponent],
  templateUrl: './ui-file-upload.component.html',
  styleUrl: './ui-file-upload.component.scss',
})
export class UiFileUploadComponent {
  readonly label = input<string>('');
  readonly accept = input<string>('');
  readonly multiple = input(false);
  readonly maxSizeMb = input(25);
  readonly disabled = input(false);
  readonly hint = input<string>('');
  /** Opens the camera directly on phones for photo evidence. */
  readonly capture = input<'environment' | 'user' | null>(null);

  readonly files = output<File[]>();
  readonly rejected = output<RejectedFile[]>();

  readonly dragging = signal(false);
  readonly errors = signal<string[]>([]);

  onDrop(ev: DragEvent): void {
    ev.preventDefault();
    this.dragging.set(false);
    if (this.disabled()) return;
    this.handle(Array.from(ev.dataTransfer?.files ?? []));
  }

  onDragOver(ev: DragEvent): void {
    ev.preventDefault();
    if (!this.disabled()) this.dragging.set(true);
  }

  onPick(input: HTMLInputElement): void {
    this.handle(Array.from(input.files ?? []));
    input.value = '';
  }

  handle(list: File[]): void {
    const picked = this.multiple() ? list : list.slice(0, 1);
    const ok: File[] = [];
    const bad: RejectedFile[] = [];
    for (const f of picked) {
      const reason = this.validate(f);
      if (reason) bad.push({ file: f, reason });
      else ok.push(f);
    }
    this.errors.set(bad.map((b) => `${b.file.name}: ${b.reason}`));
    if (bad.length) this.rejected.emit(bad);
    if (ok.length) this.files.emit(ok);
  }

  validate(f: File): string | null {
    if (f.size > this.maxSizeMb() * 1024 * 1024) return `larger than ${this.maxSizeMb()} MB`;
    const accept = this.accept().split(',').map((a) => a.trim().toLowerCase()).filter(Boolean);
    if (!accept.length) return null;
    const name = f.name.toLowerCase();
    const type = (f.type || '').toLowerCase();
    const match = accept.some((a) =>
      a.startsWith('.') ? name.endsWith(a) : a.endsWith('/*') ? type.startsWith(a.slice(0, -1)) : type === a,
    );
    return match ? null : 'file type not allowed';
  }
}
