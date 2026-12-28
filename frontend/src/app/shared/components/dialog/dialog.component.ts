import { Component, ElementRef, HostListener, effect, inject, signal, viewChild } from '@angular/core';
import { DialogService, OpenDialog } from '../../../core/services/dialog.service';
import { IconComponent } from '../icon/icon.component';

/** Renders DialogService popups (alert / confirm / prompt). Mounted once in the app root. */
@Component({
  selector: 'app-dialog',
  imports: [IconComponent],
  templateUrl: './dialog.component.html',
  styleUrl: './dialog.component.scss',
})
export class DialogComponent {
  svc = inject(DialogService);
  value = signal('');
  error = signal<string | null>(null);
  private field = viewChild<ElementRef<HTMLInputElement | HTMLTextAreaElement>>('field');
  private okBtn = viewChild<ElementRef<HTMLButtonElement>>('okBtn');
  private lastId = 0;
  private returnFocus: HTMLElement | null = null;

  constructor() {
    effect(() => {
      const d = this.svc.current();
      if (!d) {
        if (this.lastId) { this.returnFocus?.focus?.(); this.returnFocus = null; this.lastId = 0; }
        return;
      }
      if (d.id === this.lastId) return;
      if (!this.lastId) this.returnFocus = document.activeElement as HTMLElement | null;
      this.lastId = d.id;
      this.value.set(d.input?.value ?? '');
      this.error.set(null);
      setTimeout(() => {
        const f = this.field()?.nativeElement;
        if (f) { f.focus(); f.select?.(); } else this.okBtn()?.nativeElement.focus();
      });
    });
  }

  t(_key: string, fallback: string) {
    return fallback;
  }

  icon(d: OpenDialog) {
    const k = d.kind || (d.mode === 'alert' ? 'info' : 'warn');
    return k === 'success' ? 'check-circle' : k === 'danger' ? 'trash' : k === 'warn' && d.mode === 'prompt' ? 'edit' : 'info';
  }

  defaultTitle(d: OpenDialog) {
    return d.mode === 'confirm' ? this.t('common.confirm', 'Please confirm')
      : d.mode === 'prompt' ? this.t('common.enterValue', 'Enter details') : this.t('common.notice', 'Notice');
  }

  onInput(e: Event) {
    this.value.set((e.target as HTMLInputElement).value);
    this.error.set(null);
  }

  ok(d: OpenDialog) {
    if (d.mode !== 'prompt') return this.svc.close(d.mode === 'confirm' ? true : undefined);
    const v = this.value();
    if (d.input?.required && !v.trim()) return this.error.set(this.t('common.required', 'This field is required'));
    const err = d.input?.validate?.(v) ?? null;
    if (err) return this.error.set(err);
    this.svc.close(v);
  }

  dismiss(d: OpenDialog) {
    this.svc.close(this.svc.dismissValue(d));
  }

  @HostListener('document:keydown.escape')
  onEsc() {
    const d = this.svc.current();
    if (d) this.dismiss(d);
  }
}
