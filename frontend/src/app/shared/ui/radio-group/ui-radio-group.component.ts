import { Component, computed, input } from '@angular/core';
import { ValueAccessorBase } from '../base/value-accessor.base';
import { UiOptionsInput, normalizeOptions } from '../base/ui-option';

let groupSeq = 0;

/**
 * Radio buttons rendered as pill segments (inline) or a vertical list.
 *
 * <app-ui-radio-group label="Report type" [options]="['Mid-term', 'Final']" [(ngModel)]="type" />
 */
@Component({
  selector: 'app-ui-radio-group',
  templateUrl: './ui-radio-group.component.html',
  styleUrl: './ui-radio-group.component.scss',
})
export class UiRadioGroupComponent<T = any> extends ValueAccessorBase<T | null> {
  readonly options = input<UiOptionsInput<T>>([]);
  readonly layout = input<'segmented' | 'inline' | 'stacked'>('segmented');

  readonly name = `ui-radio-${++groupSeq}`;
  readonly opts = computed(() => normalizeOptions<T>(this.options()));

  protected emptyValue(): T | null {
    return null;
  }

  pick(v: T): void {
    this.commit(v);
    this.markTouched();
  }
}
