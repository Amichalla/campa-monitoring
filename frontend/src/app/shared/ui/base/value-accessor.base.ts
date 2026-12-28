import { Directive, booleanAttribute, inject, input, signal } from '@angular/core';
import { ControlValueAccessor, NgControl, ValidationErrors, Validators } from '@angular/forms';

let nextId = 0;

/** Human readable message for the first validation error of a control. */
export function validationMessage(errors: ValidationErrors | null | undefined, label = 'This field'): string | null {
  if (!errors) return null;
  const [key, val] = Object.entries(errors)[0];
  switch (key) {
    case 'required': return `${label} is required.`;
    case 'email': return 'Enter a valid email address.';
    case 'minlength': return `Enter at least ${val.requiredLength} characters.`;
    case 'maxlength': return `Use at most ${val.requiredLength} characters.`;
    case 'min': return `Minimum value is ${val.min}.`;
    case 'max': return `Maximum value is ${val.max}.`;
    case 'pattern': return `${label} is not in the expected format.`;
    case 'mobile': return 'Enter a valid 10-digit mobile number.';
    default: return typeof val === 'string' ? val : `${label} is invalid.`;
  }
}

/**
 * Base class for every shared form control. Works with template-driven
 * (`[(ngModel)]`) and reactive (`formControlName`) forms, and shows the bound
 * control's validation message under the field once it is touched.
 */
@Directive()
export abstract class ValueAccessorBase<T> implements ControlValueAccessor {
  readonly label = input<string>('');
  readonly hint = input<string>('');
  /** Explicit error text; overrides the bound control's validation message. */
  readonly error = input<string | null>(null);
  readonly required = input(false, { transform: booleanAttribute });
  readonly readonly = input(false, { transform: booleanAttribute });
  readonly inputId = input<string>(`ui-ctl-${++nextId}`);

  readonly value = signal<T>(this.emptyValue());
  readonly disabled = signal(false);
  readonly touched = signal(false);

  protected readonly ngControl = inject(NgControl, { self: true, optional: true });
  private onChange: (v: T) => void = () => {};
  private onTouched: () => void = () => {};

  constructor() {
    if (this.ngControl) this.ngControl.valueAccessor = this;
  }

  protected abstract emptyValue(): T;

  get errorText(): string | null {
    if (this.error()) return this.error();
    const c = this.ngControl?.control;
    if (!c || !c.invalid || !(c.touched || c.dirty)) return null;
    return validationMessage(c.errors, this.label() || 'This field');
  }

  get isRequired(): boolean {
    return this.required() || !!this.ngControl?.control?.hasValidator(Validators.required);
  }

  writeValue(v: T | null | undefined): void {
    this.value.set(v ?? this.emptyValue());
  }

  registerOnChange(fn: (v: T) => void): void {
    this.onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.onTouched = fn;
  }

  setDisabledState(d: boolean): void {
    this.disabled.set(d);
  }

  /** Call from the template whenever the user changes the value. */
  protected commit(v: T): void {
    this.value.set(v);
    this.onChange(v);
  }

  markTouched(): void {
    if (!this.touched()) this.touched.set(true);
    this.onTouched();
  }
}
