import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { IconComponent } from '../../components/icon/icon.component';
import { ValueAccessorBase } from '../base/value-accessor.base';

export type UiInputType = 'text' | 'email' | 'password' | 'number' | 'tel' | 'date' | 'datetime-local' | 'time' | 'month' | 'search' | 'url';

/**
 * Text-like input with label, prefix icon, password reveal, hint and validation message.
 *
 * <app-ui-input label="Username" icon="user" formControlName="username" />
 */
@Component({
  selector: 'app-ui-input',
  imports: [IconComponent],
  templateUrl: './ui-input.component.html',
  styleUrl: './ui-input.component.scss',
  changeDetection: ChangeDetectionStrategy.Default,
})
export class UiInputComponent extends ValueAccessorBase<string | number | null> {
  readonly type = input<UiInputType>('text');
  readonly placeholder = input<string>('');
  readonly icon = input<string | null>(null);
  readonly autocomplete = input<string>('off');
  readonly maxlength = input<number | null>(null);
  readonly min = input<number | string | null>(null);
  readonly max = input<number | string | null>(null);
  readonly step = input<number | string | null>(null);
  readonly inputmode = input<string | null>(null);

  readonly reveal = signal(false);
  readonly effectiveType = computed(() => (this.type() === 'password' && this.reveal() ? 'text' : this.type()));

  protected emptyValue(): string | number | null {
    return null;
  }

  onInput(raw: string): void {
    if (this.type() === 'number') {
      this.commit(raw === '' ? null : Number(raw));
    } else {
      this.commit(raw);
    }
  }
}
