import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AnalyticsApi } from '../../../core/services/http/analytics.api';
import { AnalyticsQuery, TrackedWork, TrackerQuery, TrackerResult, TrackerStatus } from '../../../core/models/analytics.models';
import { LocationValue } from '../../../core/models/master.models';
import { ExportImportService } from '../../../core/services/export-import.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { I18nService, TranslatePipe } from '../../../core/i18n/i18n.service';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { LocationPickerComponent } from '../../../shared/components/location-picker/location-picker.component';
import { ChartSpec, HcChartComponent } from '../../../shared/components/chart/hc-chart.component';
import { UiPageBannerComponent, UiSelectComponent } from '../../../shared/ui';

export const STATUS_META: Record<TrackerStatus, { label: string; icon: string }> = {
  COMPLETE: { label: 'Complete', icon: 'check-circle' },
  IN_PROGRESS: { label: 'In progress', icon: 'hourglass' },
  NOT_STARTED: { label: 'Not started', icon: 'circle-dot' },
};

/**
 * Multi-year work completion tracker: a work counts as 100% only when every activity of the work -
 * across every financial year it spans - is complete.
 */
@Component({
  selector: 'app-work-tracker',
  imports: [FormsModule, DecimalPipe, RouterLink, IconComponent, LocationPickerComponent, HcChartComponent, TranslatePipe, UiSelectComponent, UiPageBannerComponent],
  templateUrl: './work-tracker.component.html',
  styleUrl: './work-tracker.component.scss',
})
export class WorkTrackerComponent {
  private api = inject(AnalyticsApi);
  private exporter = inject(ExportImportService);
  private toast = inject(ToastService);
  private i18n = inject(I18nService);

  readonly statuses = Object.entries(STATUS_META).map(([k, v]) => ({ key: k as TrackerStatus, ...v }));

  readonly loc = signal<LocationValue>({ stateId: null, circleId: null, divId: null });
  readonly finYear = signal<string | null>(null);
  readonly heading = signal<string | null>(null);
  readonly subActivity = signal<string | null>(null);
  readonly workType = signal<string | null>(null);
  readonly status = signal<TrackerStatus | null>(null);
  readonly q = signal('');
  readonly qDebounced = signal('');
  readonly page = signal(0);
  readonly size = signal(25);

  readonly data = signal<TrackerResult | null>(null);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly expanded = signal<Set<string>>(new Set());
  readonly finYears = signal<string[]>([]);
  readonly headings = signal<string[]>([]);
  readonly subActivities = signal<string[]>([]);
  readonly workTypes = signal<string[]>([]);

  readonly query = computed<TrackerQuery>(() => {
    const l = this.loc();
    return {
      stateId: l.stateId, circleId: l.circleId, divId: l.divId, finYear: this.finYear(), heading: this.heading(),
      subActivity: this.subActivity(), workType: this.workType(),
      status: this.status(), q: this.qDebounced(), page: this.page(), size: this.size(),
    };
  });

  readonly pages = computed(() => Math.max(1, Math.ceil((this.data()?.total ?? 0) / this.size())));

  readonly statusSpec = computed<ChartSpec | null>(() => {
    const s = this.data()?.summary;
    if (!s) return null;
    return {
      kind: 'donut',
      categories: [this.i18n.t('Complete'), this.i18n.t('In progress'), this.i18n.t('Not started')],
      series: [{ name: this.i18n.t('Works'), data: [s.complete, s.inProgress, s.notStarted] }],
    };
  });

  readonly yearSpec = computed<ChartSpec | null>(() => {
    const rows = this.data()?.byYear ?? [];
    if (!rows.length) return null;
    return {
      kind: 'column',
      categories: rows.map((r) => r.label),
      series: [
        { name: this.i18n.t('Activities'), data: rows.map((r) => r.activities) },
        { name: this.i18n.t('Completed activities'), data: rows.map((r) => r.completedActivities) },
      ],
    };
  });

  private seq = 0;
  private facetSeq = 0;
  private qTimer: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    effect(() => {
      const q = this.query();
      untracked(() => void this.load(q));
    });
    effect(() => {
      const l = this.loc();
      const q: AnalyticsQuery = {
        stateId: l.stateId, circleId: l.circleId, divId: l.divId,
        finYear: this.finYear(), heading: this.heading(), subActivity: this.subActivity(), workType: this.workType(),
      };
      untracked(() => void this.loadFacets(q));
    });
  }

  /** Cascading options: each list reflects the other selected filters; stale selections are cleared. */
  private async loadFacets(q: AnalyticsQuery) {
    const id = ++this.facetSeq;
    try {
      const f = (await this.api.activities(q, 'finYear')).facets;
      if (id !== this.facetSeq) return;
      this.finYears.set(f.finYears);
      this.headings.set(f.headings);
      this.subActivities.set(f.subActivities);
      this.workTypes.set(f.workTypes);
      const keep = (sig: { (): string | null; set(v: string | null): void }, list: string[]) => {
        const v = sig();
        if (v && !list.includes(v)) this.set(sig, null);
      };
      keep(this.finYear, f.finYears);
      keep(this.heading, f.headings);
      keep(this.subActivity, f.subActivities);
      keep(this.workType, f.workTypes);
    } catch {
      /* filters stay as they are */
    }
  }

  private async load(q: TrackerQuery) {
    const id = ++this.seq;
    this.loading.set(true);
    this.error.set(null);
    try {
      const r = await this.api.tracker(q);
      if (id === this.seq) this.data.set(r);
    } catch (e) {
      if (id === this.seq) this.error.set(errorMessage(e));
    } finally {
      if (id === this.seq) this.loading.set(false);
    }
  }

  /** Any filter change goes back to page 1. */
  set<T>(sig: { set(v: T): void }, v: T) {
    sig.set(v);
    this.page.set(0);
  }

  onSearch(v: string) {
    this.q.set(v);
    if (this.qTimer) clearTimeout(this.qTimer);
    this.qTimer = setTimeout(() => this.set(this.qDebounced, v.trim()), 350);
  }

  toggle(w: TrackedWork) {
    this.expanded.update((s) => {
      const n = new Set(s);
      if (n.has(w.key)) n.delete(w.key);
      else n.add(w.key);
      return n;
    });
  }

  resetFilters() {
    this.loc.set({ stateId: null, circleId: null, divId: null });
    this.finYear.set(null);
    this.heading.set(null);
    this.subActivity.set(null);
    this.workType.set(null);
    this.status.set(null);
    this.q.set('');
    this.qDebounced.set('');
    this.page.set(0);
  }

  statusLabel(s: TrackerStatus): string {
    return STATUS_META[s]?.label ?? s;
  }

  statusIcon(s: TrackerStatus): string {
    return STATUS_META[s]?.icon ?? 'circle-dot';
  }

  pctClass(v: number): string {
    return v >= 100 ? 'hi' : v >= 50 ? 'mid' : 'lo';
  }

  lakh(v: number): string {
    return '₹' + (v / 1e5).toLocaleString('en-IN', { maximumFractionDigits: 2 }) + ' L';
  }

  async export(kind: 'excel' | 'pdf') {
    try {
      const r = await this.api.tracker({ ...this.query(), page: 0, size: 5000 });
      const rows = r.items.map((w) => ({
        workCode: w.workCodes.join(', '), state: w.stateName, division: w.divisionName, subActivity: w.subActivity,
        years: w.years.join(', '), activities: w.totalActivities, completed: w.completedActivities,
        completionPct: w.completionPct, fundApproved: w.fundApproved, fundUtilised: w.fundUtilised,
        status: STATUS_META[w.status].label, pending: w.pendingActivities.join('; '),
      }));
      const t = {
        title: 'Work Completion Tracker',
        columns: [
          { key: 'workCode', label: 'Work code(s)' }, { key: 'state', label: 'State' }, { key: 'division', label: 'Division' },
          { key: 'subActivity', label: 'Sub-activity' }, { key: 'years', label: 'Years' }, { key: 'activities', label: 'Activities' },
          { key: 'completed', label: 'Completed' }, { key: 'completionPct', label: 'Completion %' },
          { key: 'fundApproved', label: 'Fund approved (₹)' }, { key: 'fundUtilised', label: 'Fund utilised (₹)' },
          { key: 'status', label: 'Status' }, { key: 'pending', label: 'Pending activities' },
        ],
        rows,
        pivot: { rows: ['division'], cols: ['status'], values: [{ key: 'workCode', fn: 'count' as const }] },
      };
      await (kind === 'excel' ? this.exporter.excel(t) : this.exporter.pdf(t));
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  print() {
    window.print();
  }
}
