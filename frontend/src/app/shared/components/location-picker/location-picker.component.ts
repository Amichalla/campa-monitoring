import { Component, OnInit, booleanAttribute, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { UiSelectComponent } from '../../ui/select/ui-select.component';
import { ValueAccessorBase } from '../../ui/base/value-accessor.base';
import { MasterApi } from '../../../core/services/http/master.api';
import { LocationValue, MasterCircle, MasterDivision, MasterState } from '../../../core/models/master.models';

const EMPTY: LocationValue = { stateId: null, stateName: null, circleId: null, circleName: null, divId: null, divisionName: null };

/**
 * Cascading State/UT → Circle → Division picker backed by the PARIVESH hierarchy (/api/master).
 *
 * <app-location-picker [(ngModel)]="loc" />                       full cascade
 * <app-location-picker [(ngModel)]="loc" [showDivision]="false" />  state + circle only
 * <app-location-picker [(ngModel)]="loc" lockState />               state fixed (e.g. State users)
 */
@Component({
  selector: 'app-location-picker',
  imports: [FormsModule, UiSelectComponent],
  templateUrl: './location-picker.component.html',
  styleUrl: './location-picker.component.scss',
  host: { '[class.compact]': 'compact()' },
})
export class LocationPickerComponent extends ValueAccessorBase<LocationValue> implements OnInit {
  private master = inject(MasterApi);

  readonly showCircle = input(true, { transform: booleanAttribute });
  readonly showDivision = input(true, { transform: booleanAttribute });
  readonly lockState = input(false, { transform: booleanAttribute });
  /** Inline (filter bar) layout without labels. */
  readonly compact = input(false, { transform: booleanAttribute });
  readonly allLabel = input('All');

  readonly states = signal<MasterState[]>([]);
  readonly circles = signal<MasterCircle[]>([]);
  readonly divisions = signal<MasterDivision[]>([]);
  readonly loading = signal(false);
  readonly failed = signal(false);

  readonly stateOptions = computed(() => this.states().map((s) => ({ value: s.id, label: titleCase(s.name), hint: s.abbr })));
  readonly circleOptions = computed(() => this.circles().map((c) => ({ value: c.circleId, label: c.name })));
  readonly divisionOptions = computed(() => this.divisions().map((d) => ({ value: d.divId, label: d.name })));

  protected emptyValue(): LocationValue {
    return { ...EMPTY };
  }

  async ngOnInit(): Promise<void> {
    try {
      this.states.set(await this.master.states());
    } catch {
      this.failed.set(true);
    }
  }

  override writeValue(v: LocationValue | null | undefined): void {
    const prev = this.value();
    super.writeValue(v ? { ...EMPTY, ...v } : null);
    const cur = this.value();
    if (cur.stateId !== prev.stateId || !this.circles().length) void this.loadCircles(cur.stateId);
    if (cur.circleId !== prev.circleId || cur.stateId !== prev.stateId || !this.divisions().length)
      void this.loadDivisions(cur.stateId, cur.circleId);
  }

  async onState(stateId: number | null): Promise<void> {
    const s = this.states().find((x) => x.id === stateId);
    this.commit({ ...EMPTY, stateId, stateName: s ? titleCase(s.name) : null });
    await Promise.all([this.loadCircles(stateId), this.loadDivisions(stateId, null)]);
  }

  async onCircle(circleId: number | null): Promise<void> {
    const v = this.value();
    const c = this.circles().find((x) => x.circleId === circleId);
    this.commit({ ...v, circleId, circleName: c?.name ?? null, divId: null, divisionName: null });
    await this.loadDivisions(v.stateId, circleId);
  }

  onDivision(divId: number | null): void {
    const v = this.value();
    const d = this.divisions().find((x) => x.divId === divId);
    const c = d && !v.circleId ? this.circles().find((x) => x.circleId === d.circleId) : null;
    this.commit({
      ...v, divId, divisionName: d?.name ?? null,
      ...(c ? { circleId: c.circleId, circleName: c.name } : {}),
    });
  }

  private async loadCircles(stateId: number | null): Promise<void> {
    if (!stateId || !this.showCircle()) return this.circles.set([]);
    this.loading.set(true);
    try {
      this.circles.set(await this.master.circles(stateId));
    } catch {
      this.circles.set([]);
    } finally {
      this.loading.set(false);
    }
  }

  private async loadDivisions(stateId: number | null, circleId: number | null): Promise<void> {
    if (!stateId || !this.showDivision()) return this.divisions.set([]);
    try {
      this.divisions.set(await this.master.divisions(stateId, circleId));
    } catch {
      this.divisions.set([]);
    }
  }
}

export function titleCase(s: string): string {
  return s.toLowerCase().replace(/\b([a-z])/g, (m) => m.toUpperCase()).replace(/\b(And|Of|The)\b/g, (m) => m.toLowerCase());
}
