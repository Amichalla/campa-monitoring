import { Component, computed, input } from '@angular/core';
import { IconComponent } from '../../components/icon/icon.component';
import { ValueAccessorBase } from '../base/value-accessor.base';
import { UiOptionsInput, normalizeOptions } from '../base/ui-option';

/**
 * Single select on top of the native <select> (best UX on iOS/Android pickers).
 *
 * <app-ui-select label="State/UT" [options]="states" placeholder="Select State/UT" [(ngModel)]="state" />
 */
@Component({
  selector: 'app-ui-select',
  imports: [IconComponent],
  templateUrl: './ui-select.component.html',
  styleUrl: './ui-select.component.scss',
})
export class UiSelectComponent<T = any> extends ValueAccessorBase<T | null> {
  readonly options = input<UiOptionsInput<T>>([]);
  readonly placeholder = input<string>('Select');
  readonly icon = input<string | null>(null);
  /** Allow choosing the placeholder again to clear the value. */
  readonly clearable = input(true);

  readonly opts = computed(() => normalizeOptions<T>(this.options()));
  readonly selectedIndex = computed(() => this.opts().findIndex((o) => o.value === this.value()));

  protected emptyValue(): T | null {
    return null;
  }

  onSelect(index: string): void {
    const i = Number(index);
    this.commit(i < 0 ? null : this.opts()[i]?.value ?? null);
  }
}
