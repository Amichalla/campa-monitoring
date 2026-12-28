import { Component, ElementRef, HostListener, computed, inject, input, signal } from '@angular/core';
import { IconComponent } from '../../components/icon/icon.component';
import { ValueAccessorBase } from '../base/value-accessor.base';
import { UiOption, UiOptionsInput, normalizeOptions } from '../base/ui-option';

/**
 * Multi-select dropdown with search, select-all and removable chips.
 *
 * <app-ui-multiselect label="Divisions" [options]="divisions" [(ngModel)]="selected" />
 */
@Component({
  selector: 'app-ui-multiselect',
  imports: [IconComponent],
  templateUrl: './ui-multiselect.component.html',
  styleUrl: './ui-multiselect.component.scss',
})
export class UiMultiselectComponent<T = any> extends ValueAccessorBase<T[]> {
  private host = inject(ElementRef<HTMLElement>);

  readonly options = input<UiOptionsInput<T>>([]);
  readonly placeholder = input<string>('Select one or more');
  readonly searchable = input(true);
  /** Collapse chips into "N selected" after this many. */
  readonly maxChips = input(3);

  readonly open = signal(false);
  readonly query = signal('');

  readonly opts = computed(() => normalizeOptions<T>(this.options()));
  readonly filtered = computed(() => {
    const q = this.query().trim().toLowerCase();
    return q ? this.opts().filter((o) => o.label.toLowerCase().includes(q)) : this.opts();
  });
  readonly selectedOpts = computed(() => this.opts().filter((o) => this.value().includes(o.value)));
  readonly allSelected = computed(() => {
    const f = this.filtered().filter((o) => !o.disabled);
    return f.length > 0 && f.every((o) => this.value().includes(o.value));
  });

  protected emptyValue(): T[] {
    return [];
  }

  isSelected(o: UiOption<T>): boolean {
    return this.value().includes(o.value);
  }

  toggle(o: UiOption<T>): void {
    if (o.disabled || this.disabled()) return;
    const v = this.value();
    this.commit(v.includes(o.value) ? v.filter((x) => x !== o.value) : [...v, o.value]);
  }

  toggleAll(): void {
    const visible = this.filtered().filter((o) => !o.disabled).map((o) => o.value);
    const v = this.value();
    this.commit(this.allSelected() ? v.filter((x) => !visible.includes(x)) : [...new Set([...v, ...visible])]);
  }

  remove(o: UiOption<T>, ev: Event): void {
    ev.stopPropagation();
    this.commit(this.value().filter((x) => x !== o.value));
  }

  clear(ev: Event): void {
    ev.stopPropagation();
    this.commit([]);
  }

  toggleOpen(): void {
    if (this.disabled() || this.readonly()) return;
    this.open.set(!this.open());
    if (!this.open()) this.markTouched();
  }

  @HostListener('document:click', ['$event'])
  onDocClick(ev: MouseEvent): void {
    if (this.open() && !this.host.nativeElement.contains(ev.target as Node)) {
      this.open.set(false);
      this.markTouched();
    }
  }

  @HostListener('keydown.escape')
  onEscape(): void {
    this.open.set(false);
  }
}
