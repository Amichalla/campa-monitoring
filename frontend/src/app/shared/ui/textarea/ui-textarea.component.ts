import { Component, computed, input } from '@angular/core';
import { ValueAccessorBase } from '../base/value-accessor.base';

/**
 * Multi-line text with optional character counter and auto-grow.
 *
 * <app-ui-textarea label="Official Address" [rows]="3" [maxlength]="500" formControlName="address" />
 */
@Component({
  selector: 'app-ui-textarea',
  templateUrl: './ui-textarea.component.html',
  styleUrl: './ui-textarea.component.scss',
})
export class UiTextareaComponent extends ValueAccessorBase<string> {
  readonly placeholder = input<string>('');
  readonly rows = input(3);
  readonly maxlength = input<number | null>(null);
  readonly autoGrow = input(true);

  readonly count = computed(() => (this.value() || '').length);

  protected emptyValue(): string {
    return '';
  }

  onInput(el: HTMLTextAreaElement): void {
    if (this.autoGrow()) {
      el.style.height = 'auto';
      el.style.height = `${el.scrollHeight + 2}px`;
    }
    this.commit(el.value);
  }
}
