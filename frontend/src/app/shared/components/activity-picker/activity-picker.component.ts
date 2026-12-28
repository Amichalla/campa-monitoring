import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { UiSelectComponent } from '../../ui/select/ui-select.component';
import { UiInputComponent } from '../../ui/input/ui-input.component';
import { IconComponent } from '../icon/icon.component';
import { MasterApi } from '../../../core/services/http/master.api';
import { CampaActivity, CampaHeading, CampaWorkType } from '../../../core/models/master.models';

/**
 * CAMPA activity browser: Heading → Sub-activity → Work type → activities (multi-select).
 * Shows which log frame each activity is already linked to and emits the chosen rows.
 *
 * <app-activity-picker [currentLogframeId]="lf.id" (picked)="link($event)" />
 */
@Component({
  selector: 'app-activity-picker',
  imports: [FormsModule, UiSelectComponent, UiInputComponent, IconComponent],
  templateUrl: './activity-picker.component.html',
  styleUrl: './activity-picker.component.scss',
})
export class ActivityPickerComponent implements OnInit {
  private master = inject(MasterApi);

  /** Rows already linked to this log frame are shown as such and cannot be picked again. */
  readonly currentLogframeId = input<number | null>(null);
  readonly actionLabel = input('Link selected');
  /** A form is built once per activity: rows already linked to another log frame cannot be picked. */
  readonly lockLinked = input(true);
  readonly picked = output<CampaActivity[]>();

  readonly headings = signal<CampaHeading[]>([]);
  readonly subs = signal<CampaHeading[]>([]);
  readonly workTypes = signal<CampaWorkType[]>([]);
  readonly rows = signal<CampaActivity[]>([]);
  readonly loading = signal(false);

  readonly headingId = signal<number | null>(null);
  readonly subId = signal<number | null>(null);
  readonly workTypeId = signal<number | null>(null);
  readonly q = signal('');
  readonly onlyUnlinked = signal(false);
  readonly selected = signal<Set<number>>(new Set());

  readonly headingOptions = computed(() => this.headings().map((h) => ({ value: h.id, label: h.name, hint: `${h.linkedCount}/${h.activityCount}` })));
  readonly subOptions = computed(() => this.subs().map((h) => ({ value: h.id, label: `${h.name} (${h.linkedCount}/${h.activityCount})` })));
  readonly workTypeOptions = computed(() => this.workTypes().map((w) => ({ value: w.id, label: `${w.name} (${w.activityCount})` })));

  readonly visible = computed(() => {
    const q = this.q().trim().toLowerCase();
    return this.rows().filter((r) =>
      (!q || r.name.toLowerCase().includes(q) || (r.subActivityName ?? '').toLowerCase().includes(q)) &&
      (!this.onlyUnlinked() || !r.logframeId));
  });
  readonly pickable = computed(() => this.visible().filter((r) => !this.isMine(r) && !this.isLocked(r)));
  readonly allChecked = computed(() => this.pickable().length > 0 && this.pickable().every((r) => this.selected().has(r.id)));

  async ngOnInit(): Promise<void> {
    this.headings.set(await this.master.headings());
  }

  async setHeading(id: number | null): Promise<void> {
    this.headingId.set(id);
    this.subId.set(null);
    this.workTypeId.set(null);
    this.workTypes.set([]);
    this.subs.set(id ? await this.master.subActivities(id) : []);
    await this.load();
  }

  async setSub(id: number | null): Promise<void> {
    this.subId.set(id);
    this.workTypeId.set(null);
    this.workTypes.set(id ? await this.master.workTypes(id) : []);
    await this.load();
  }

  async setWorkType(id: number | null): Promise<void> {
    this.workTypeId.set(id);
    await this.load();
  }

  async load(): Promise<void> {
    this.selected.set(new Set());
    if (!this.headingId()) return this.rows.set([]);
    this.loading.set(true);
    try {
      this.rows.set(await this.master.activities({
        headingId: this.headingId(), subActivityId: this.subId(), workTypeId: this.workTypeId(),
      }));
    } finally {
      this.loading.set(false);
    }
  }

  isMine(r: CampaActivity): boolean {
    return !!this.currentLogframeId() && r.logframeId === this.currentLogframeId();
  }

  isLocked(r: CampaActivity): boolean {
    return this.lockLinked() && !!r.logframeId && !this.isMine(r);
  }

  toggle(r: CampaActivity): void {
    if (this.isLocked(r) || this.isMine(r)) return;
    const s = new Set(this.selected());
    s.has(r.id) ? s.delete(r.id) : s.add(r.id);
    this.selected.set(s);
  }

  toggleAll(): void {
    this.selected.set(this.allChecked() ? new Set() : new Set(this.pickable().map((r) => r.id)));
  }

  emit(): void {
    const ids = this.selected();
    this.picked.emit(this.rows().filter((r) => ids.has(r.id)));
    this.selected.set(new Set());
  }
}
