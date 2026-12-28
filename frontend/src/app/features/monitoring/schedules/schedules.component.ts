import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MonitoringApi } from '../../../core/services/http/monitoring.api';
import { DialogService } from '../../../core/services/dialog.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { ScheduleDto, ScheduleOptions, ScheduleRequest } from '../../../core/models/monitoring.models';
import { ApoApi } from '../../../core/services/http/apo.api';
import { ApoOption, ApoPackageView } from '../../../core/models/apo.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import {
  UiEmptyStateComponent, UiInputComponent, UiModalComponent, UiMultiselectComponent, UiPageBannerComponent, UiPanelComponent,
  UiSelectComponent, UiStatusPillComponent, UiTextareaComponent,
} from '../../../shared/ui';

export interface ScheduleForm {
  id: number | null;
  stateId: number | null;
  cycle: string | null;
  apoPackageId: number | null;
  selectionDate: string;
  originalDate: string | null;
  entityUserId: number | null;
  logframeCodes: string[];
  reason: string;
}

export const emptyScheduleForm = (): ScheduleForm => ({
  id: null, stateId: null, cycle: null, apoPackageId: null, selectionDate: '', originalDate: null, entityUserId: null,
  logframeCodes: [], reason: '',
});

/** BRD: a reason is mandatory whenever an existing selection date is revised. */
export function scheduleFormError(f: ScheduleForm): string | null {
  if (!f.stateId) return 'Select a State/UT';
  if (!f.cycle) return 'Select the financial year';
  if (!f.apoPackageId) return 'Select a generated package (APO Package Generation)';
  if (!f.selectionDate) return 'Choose the selection date';
  if (f.id && f.originalDate && f.originalDate !== f.selectionDate && f.reason.trim().length < 5)
    return 'Enter the reason for revising the date (min 5 characters)';
  return null;
}

/** Dropdown label of a generated APO package, e.g. "Package 1 - 24 activities (50% of 48) - job #7, 02 Dec 2026". */
export function apoPackageLabel(p: ApoPackageView): string {
  const n = p.packageType === 'PACKAGE_1' ? 'Package 1' : 'Package 2';
  const sample = p.samplePercent && p.samplePercent < 100 ? ` (${p.samplePercent}% of ${p.eligibleCount})` : '';
  const when = p.completedAt ? `, ${new Date(p.completedAt).toLocaleDateString('en-GB', { day: '2-digit', month: 'short', year: 'numeric' })}` : '';
  return `${n} - ${p.activityCount} activities${sample} - job #${p.generationJobId}${when}`;
}

/** National Authority: State/UT-wise random selection schedules with revision history (BRD UC-PL-01). */
@Component({
  selector: 'app-schedules',
  imports: [
    DatePipe, FormsModule, RouterLink, IconComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent, UiEmptyStateComponent,
    UiModalComponent, UiSelectComponent, UiMultiselectComponent, UiInputComponent, UiTextareaComponent,
  ],
  templateUrl: './schedules.component.html',
  styleUrl: './schedules.component.scss',
})
export class SchedulesComponent implements OnInit {
  private api = inject(MonitoringApi);
  private apo = inject(ApoApi);
  private dialog = inject(DialogService);
  private toast = inject(ToastService);

  rows = signal<ScheduleDto[] | null>(null);
  opts = signal<ScheduleOptions | null>(null);
  apoStates = signal<ApoOption[]>([]);
  /** Completed APO packages of the State/UT chosen in the form (null while loading). */
  apoPackages = signal<ApoPackageView[] | null>([]);
  formCycle = signal<string | null>(null);
  error = signal('');
  busy = signal(false);
  editing = signal(false);
  expanded = signal<number | null>(null);
  form: ScheduleForm = emptyScheduleForm();

  stateOptions = computed(() => {
    const seen = new Map<number, { value: number; label: string; hint?: string }>();
    for (const s of this.opts()?.states ?? []) seen.set(s.id, { value: s.id, label: s.name, hint: `${s.works} works` });
    for (const s of this.apoStates()) if (!seen.has(s.id)) seen.set(s.id, { value: s.id, label: s.name });
    return [...seen.values()].sort((a, b) => a.label.localeCompare(b.label));
  });
  /** Financial years for which the State/UT has a generated package. */
  cycleOptions = computed(() => [...new Set((this.apoPackages() ?? []).map((p) => p.referenceFinancialYear))].sort().reverse());
  packageOptions = computed(() =>
    (this.apoPackages() ?? []).filter((p) => p.referenceFinancialYear === this.formCycle()).sort((a, b) => b.id - a.id)
      .map((p) => ({ value: p.id, label: apoPackageLabel(p), hint: `${p.plantationCount} plantation / ${p.civilOtherCount} civil & other` })));
  entityOptions = computed(() => (this.opts()?.entities ?? []).map((e: any) => ({ value: e.id, label: e.name, hint: [e.stateName, e.packageNos?.length ? 'Package ' + e.packageNos.join(', ') : null, e.organisation].filter(Boolean).join(' | ') })));
  logframeOptions = computed(() => (this.opts()?.logframes ?? []).map((l) => ({ value: l.code, label: `${l.code} - ${l.name}` })));
  dateChanged = () => !!this.form.id && !!this.form.originalDate && this.form.originalDate !== this.form.selectionDate;
  formError = () => scheduleFormError(this.form);

  ngOnInit() {
    this.load();
    this.api.scheduleOptions().then((o) => this.opts.set(o)).catch((e) => this.toast.err(errorMessage(e)));
    this.apo.states().then((s) => this.apoStates.set(s)).catch(() => this.apoStates.set([]));
  }

  async load() {
    this.error.set('');
    try {
      this.rows.set(await this.api.schedules());
    } catch (e) {
      this.error.set(errorMessage(e));
      this.rows.set([]);
    }
  }

  create() {
    this.form = emptyScheduleForm();
    this.formCycle.set(null);
    this.apoPackages.set([]);
    this.editing.set(true);
  }

  edit(s: ScheduleDto) {
    this.form = {
      id: s.id, stateId: s.stateId, cycle: s.cycle, apoPackageId: s.apoPackageId ?? null, selectionDate: s.selectionDate,
      originalDate: s.selectionDate, entityUserId: s.entityUserId ?? null, logframeCodes: [...(s.logframeCodes ?? [])], reason: '',
    };
    this.formCycle.set(s.cycle);
    this.loadPackages(s.stateId, false);
    this.editing.set(true);
  }

  onState(stateId: number | null) {
    this.form.stateId = stateId;
    this.form.cycle = null;
    this.form.apoPackageId = null;
    this.formCycle.set(null);
    this.apoPackages.set([]);
    if (stateId) this.loadPackages(stateId, true);
  }

  onCycle(cycle: string | null) {
    this.form.cycle = cycle;
    this.formCycle.set(cycle);
    const list = this.packageOptions();
    this.form.apoPackageId = list.length === 1 ? list[0].value : null;
  }

  private async loadPackages(stateId: number, pickLatestYear: boolean) {
    this.apoPackages.set(null);
    try {
      const all = (await this.apo.packages(stateId)).filter((p) => p.status === 'COMPLETED' && p.activityCount > 0);
      // a newer generation for the same year supersedes older ones
      const latestJob = new Map<string, number>();
      for (const p of all) latestJob.set(p.referenceFinancialYear, Math.max(latestJob.get(p.referenceFinancialYear) ?? 0, p.generationJobId));
      const list = all.filter((p) => p.generationJobId === latestJob.get(p.referenceFinancialYear) || p.id === this.form.apoPackageId);
      if (this.form.stateId !== stateId) return;
      this.apoPackages.set(list);
      if (pickLatestYear && this.cycleOptions().length) this.onCycle(this.cycleOptions()[0]);
    } catch (e) {
      this.apoPackages.set([]);
      this.toast.err(errorMessage(e));
    }
  }

  async save() {
    const err = this.formError();
    if (err) {
      this.toast.err(err);
      return;
    }
    const f = this.form;
    const body: ScheduleRequest = {
      stateId: f.stateId!,
      stateName: this.stateOptions().find((s) => s.value === f.stateId)?.label,
      apoPackageId: f.apoPackageId!,
      selectionDate: f.selectionDate,
      entityUserId: f.entityUserId,
      logframeCodes: f.logframeCodes,
      reason: this.dateChanged() ? f.reason.trim() : undefined,
    };
    await this.run(async () => {
      if (f.id) await this.api.updateSchedule(f.id, body);
      else await this.api.createSchedule(body);
      this.editing.set(false);
      await this.load();
      this.toast.ok(f.id ? 'Schedule updated' : 'Schedule created');
    });
  }

  async runNow(s: ScheduleDto) {
    const ok = await this.dialog.confirm({
      title: 'Run random selection now',
      message: `Works/sites for ${s.stateName} Package ${s.packageNo} (${s.cycle}) will be drawn now and assigned to ${s.entityName || 'the TPM&E entity'}. This cannot be undone.`,
      kind: 'warn',
      okText: 'Run selection',
    });
    if (!ok) return;
    await this.run(async () => {
      const r = await this.api.runSchedule(s.id);
      await this.load();
      if (r.status === 'FAILED') this.toast.err(r.lastMessage || 'Selection failed');
      else this.toast.ok(r.lastMessage || 'Selection executed');
    });
  }

  async remove(s: ScheduleDto) {
    const ok = await this.dialog.confirm({
      title: 'Delete schedule',
      message: `Delete the selection schedule for ${s.stateName} Package ${s.packageNo} (${s.cycle})?`,
      kind: 'danger',
      okText: 'Delete',
    });
    if (!ok) return;
    await this.run(async () => {
      await this.api.deleteSchedule(s.id);
      await this.load();
      this.toast.ok('Schedule deleted');
    });
  }

  toggle(id: number) {
    this.expanded.update((v) => (v === id ? null : id));
  }

  private async run(fn: () => Promise<void>) {
    this.busy.set(true);
    try {
      await fn();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
