import { Component } from '@angular/core';
import { ValueAccessorBase } from '../base/value-accessor.base';

/** Checkbox bound to a boolean. Projected content is the label. */
@Component({
  selector: 'app-ui-checkbox',
  templateUrl: './ui-checkbox.component.html',
  styleUrl: './ui-checkbox.component.scss',
})
export class UiCheckboxComponent extends ValueAccessorBase<boolean> {
  protected emptyValue(): boolean {
    return false;
  }

  onToggle(checked: boolean): void {
    this.commit(checked);
    this.markTouched();
  }
}
