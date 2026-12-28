import { Component, ElementRef, effect, input, output, viewChild } from '@angular/core';
import { IconComponent } from '../../components/icon/icon.component';

/**
 * Accessible modal built on the native <dialog> element (focus trap, Esc, backdrop).
 *
 * <app-ui-modal [open]="show()" heading="Unable to Visit" (closed)="show.set(false)">
 *   ...body...
 *   <div modalFooter>...buttons...</div>
 * </app-ui-modal>
 */
@Component({
  selector: 'app-ui-modal',
  imports: [IconComponent],
  templateUrl: './ui-modal.component.html',
  styleUrl: './ui-modal.component.scss',
})
export class UiModalComponent {
  readonly open = input(false);
  readonly heading = input<string>('');
  readonly icon = input<string | null>(null);
  readonly tone = input<'default' | 'warn' | 'danger'>('default');
  readonly size = input<'sm' | 'md' | 'lg'>('md');
  readonly dismissible = input(true);
  readonly closed = output<void>();

  private readonly dlg = viewChild.required<ElementRef<HTMLDialogElement>>('dlg');

  constructor() {
    effect(() => {
      const d = this.dlg().nativeElement;
      if (this.open() && !d.open) {
        if (typeof d.showModal === 'function') d.showModal();
        else d.setAttribute('open', '');
      } else if (!this.open() && d.open) {
        if (typeof d.close === 'function') d.close();
        else d.removeAttribute('open');
      }
    });
  }

  onCancel(ev: Event) {
    ev.preventDefault();
    if (this.dismissible()) this.closed.emit();
  }

  onBackdrop(ev: MouseEvent) {
    if (this.dismissible() && ev.target === this.dlg().nativeElement) this.closed.emit();
  }
}
