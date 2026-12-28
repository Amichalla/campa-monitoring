import { Component } from '@angular/core';
import { ValueAccessorBase } from '../base/value-accessor.base';

/** On/off switch bound to a boolean (e.g. "Published", "Active"). */
@Component({
  selector: 'app-ui-toggle',
  templateUrl: './ui-toggle.component.html',
  styleUrl: './ui-toggle.component.scss',
})
export class UiToggleComponent extends ValueAccessorBase<boolean> {
  protected emptyValue(): boolean {
    return false;
  }

  flip(): void {
    if (this.disabled() || this.readonly()) return;
    this.commit(!this.value());
    this.markTouched();
  }
}
