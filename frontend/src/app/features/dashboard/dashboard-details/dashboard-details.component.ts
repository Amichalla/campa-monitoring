import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import {
  Breakdown, BreakdownFilter, BreakdownGroup, BreakdownRow, DashboardApi,
} from '../../../core/services/http/dashboard.api';
import { LocationValue } from '../../../core/models/master.models';
import { ExportImportService } from '../../../core/services/export-import.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { LocationPickerComponent } from '../../../shared/components/location-picker/location-picker.component';
import { ChartKind, ChartSpec, HcChartComponent } from '../../../shared/components/chart/hc-chart.component';
import { UiPageBannerComponent, UiSelectComponent } from '../../../shared/ui';

export type MetricKey = 'works' | 'fundApproved' | 'fundUtilised' | 'utilisedPct' | 'area' | 'inspections' | 'divisions' | 'totalCost';

interface MetricDef {
  key: MetricKey;
  label: string;
  money?: boolean;
  pct?: boolean;
  unit?: string;
}

export const DETAIL_METRICS: MetricDef[] = [
  { key: 'fundApproved', label: 'Fund approved (National CAMPA)', money: true },
  { key: 'fundUtilised', label: 'Fund utilised', money: true },
  { key: 'utilisedPct', label: 'Utilisation %', pct: true },
  { key: 'totalCost', label: 'Total costing', money: true },
  { key: 'works', label: 'APO works' },
  { key: 'area', label: 'Area achieved (ha)', unit: 'ha' },
  { key: 'divisions', label: 'Divisions' },
  { key: 'inspections', label: 'Inspections' },
];

/** National dashboard KPI card key -> page heading and default metric. */
export const CARD_VIEWS: Record<string, { title: string; metric: MetricKey; icon: string }> = {
  projects: { title: 'APO works', metric: 'works', icon: 'clipboard' },
  funds: { title: 'Fund approved', metric: 'fundApproved', icon: 'rupee' },
  utilised: { title: 'Fund utilised', metric: 'fundUtilised', icon: 'coins' },
  area: { title: 'Area covered', metric: 'area', icon: 'trees' },
  states: { title: 'States / UTs', metric: 'works', icon: 'map' },
  inspections: { title: 'Inspections', metric: 'inspections', icon: 'clipboard-check' },
};

export const GROUPS: { value: BreakdownGroup; label: string; icon: string }[] = [
  { value: 'state', label: 'State / UT', icon: 'map' },
  { value: 'circle', label: 'Circle', icon: 'landmark' },
  { value: 'division', label: 'Division', icon: 'office' },
  { value: 'finYear', label: 'Financial year', icon: 'calendar' },
  { value: 'heading', label: 'Activity head', icon: 'layers' },
];

/** What a click on a row opens next: State -> circles -> divisions -> years -> activity heads. */
export function drill(group: BreakdownGroup, row: BreakdownRow): { filter: BreakdownFilter; group: BreakdownGroup } | null {
  switch (group) {
    case 'state':
      return row.stateId != null ? { filter: { stateId: row.stateId }, group: 'circle' } : null;
    case 'circle':
      return row.circleId != null ? { filter: { stateId: row.stateId, circleId: row.circleId }, group: 'division' } : null;
    case 'division':
      return row.divId != null ? { filter: { stateId: row.stateId, circleId: row.circleId, divId: row.divId }, group: 'finYear' } : null;
    case 'finYear':
      return row.finYear ? { filter: { finYear: row.finYear }, group: 'heading' } : null;
    default:
      return null;
  }
}

/**
 * Drill-down behind the National dashboard KPI cards: every State/UT's PARIVESH APO works, funds and area
 * (sums of PARIVESH figures) by State, circle, division, financial year (2018-2019 onwards) or activity head.
 */
@Component({
  selector: 'app-dashboard-details',
  imports: [FormsModule, DecimalPipe, RouterLink, IconComponent, LocationPickerComponent, HcChartComponent, UiPageBannerComponent, UiSelectComponent],
  templateUrl: './dashboard-details.component.html',
  styleUrl: './dashboard-details.component.scss',
})
export class DashboardDetailsComponent {
  private api = inject(DashboardApi);
  private exporter = inject(ExportImportService);
  private toast = inject(ToastService);
  private router = inject(Router);

  /** Route param: key of the KPI card that was clicked. */
  readonly metric = input<string>('funds');

  readonly groups = GROUPS;
  readonly metrics = DETAIL_METRICS;
  readonly views: { value: ChartKind; icon: string; label: string }[] = [
    { value: 'column', icon: 'bars', label: 'Column' },
    { value: 'bar', icon: 'bar-h', label: 'Bar' },
    { value: 'pie', icon: 'pie', label: 'Pie' },
    { value: 'donut', icon: 'donut', label: 'Donut' },
    { value: 'line', icon: 'line', label: 'Line' },
  ];
  readonly tops = [10, 20, 36, 0];

  readonly card = computed(() => CARD_VIEWS[this.metric()] ?? CARD_VIEWS['funds']);
  readonly metricMeta = computed(() => DETAIL_METRICS.find((m) => m.key === this.chartMetric()) ?? DETAIL_METRICS[0]);
  readonly loc = signal<LocationValue>({ stateId: null, circleId: null, divId: null });
  readonly finYear = signal<string | null>(null);
  readonly group = signal<BreakdownGroup>('state');
  readonly chartMetric = signal<MetricKey>('fundApproved');
  readonly view = signal<ChartKind>('column');
  readonly top = signal(20);
  readonly sortKey = signal<MetricKey | 'label'>('fundApproved');
  readonly sortDesc = signal(true);
  readonly q = signal('');

  readonly data = signal<Breakdown | null>(null);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly finYears = signal<string[]>(fallbackYears());

  readonly filter = computed<BreakdownFilter>(() => ({ ...this.loc(), finYear: this.finYear() }));
  readonly activeFilters = computed(() => Object.values(this.filter()).filter((v) => v != null && v !== '').length);

  readonly rows = computed(() => {
    const d = this.data();
    if (!d) return [];
    const q = this.q().trim().toLowerCase();
    const k = this.sortKey();
    const dir = this.sortDesc() ? -1 : 1;
    return d.rows
      .filter((r) => !q || r.label.toLowerCase().includes(q))
      .sort((a, b) => dir * (k === 'label' ? cmp(a.label, b.label) : Number(a[k] ?? 0) - Number(b[k] ?? 0)));
  });

  readonly spec = computed<ChartSpec | null>(() => {
    const d = this.data();
    if (!d?.rows.length) return null;
    const m = this.chartMetric();
    const meta = DETAIL_METRICS.find((x) => x.key === m)!;
    let list = [...d.rows];
    if (d.groupBy === 'finYear') list.sort((a, b) => cmp(a.label, b.label));
    else {
      list.sort((a, b) => Number(b[m]) - Number(a[m]));
      if (this.top() > 0) list = list.slice(0, this.top());
    }
    return {
      kind: this.view(),
      categories: list.map((r) => r.label),
      series: [{ name: meta.label, data: list.map((r) => (meta.money ? round2(r[m] / 1e7) : r[m])) }],
      pct: meta.pct,
      unit: meta.money ? '₹ Cr' : meta.unit,
    };
  });

  readonly chartHeight = computed(() => {
    const n = this.spec()?.categories.length ?? 0;
    return this.view() === 'bar' ? Math.max(320, n * 26) : 360;
  });

  private seq = 0;

  constructor() {
    effect(() => {
      const c = this.card();
      untracked(() => {
        this.chartMetric.set(c.metric);
        this.sortKey.set(c.metric);
        this.sortDesc.set(true);
      });
    });
    effect(() => {
      const f = this.filter();
      const g = this.group();
      untracked(() => void this.load(g, f));
    });
  }

  private async load(g: BreakdownGroup, f: BreakdownFilter) {
    const id = ++this.seq;
    this.loading.set(true);
    this.error.set(null);
    try {
      const d = await this.api.breakdown(g, f);
      if (id !== this.seq) return;
      this.data.set(d);
      if (d.finYears?.length) this.finYears.set(d.finYears);
    } catch (e) {
      if (id === this.seq) this.error.set(errorMessage(e));
    } finally {
      if (id === this.seq) this.loading.set(false);
    }
  }

  reload() {
    void this.load(this.group(), this.filter());
  }

  setGroup(g: BreakdownGroup) {
    this.group.set(g);
    this.q.set('');
    if (g === 'finYear') {
      this.sortKey.set('label');
      this.sortDesc.set(true);
    } else if (this.sortKey() === 'label') {
      this.sortKey.set(this.chartMetric());
      this.sortDesc.set(true);
    }
  }

  setMetric(m: MetricKey) {
    this.chartMetric.set(m);
    if (this.group() !== 'finYear') {
      this.sortKey.set(m);
      this.sortDesc.set(true);
    }
  }

  sort(k: MetricKey | 'label') {
    if (this.sortKey() === k) this.sortDesc.set(!this.sortDesc());
    else {
      this.sortKey.set(k);
      this.sortDesc.set(k !== 'label');
    }
  }

  sortIcon(k: MetricKey | 'label'): string {
    return this.sortKey() === k ? (this.sortDesc() ? 'arrow-down' : 'arrow-up') : '';
  }

  canDrill(r: BreakdownRow): boolean {
    return drill(this.group(), r) != null;
  }

  open(r: BreakdownRow) {
    const next = drill(this.group(), r);
    if (!next) return;
    const f = next.filter;
    if (f.stateId != null) this.loc.set({ stateId: f.stateId, circleId: f.circleId ?? null, divId: f.divId ?? null });
    if (f.finYear) this.finYear.set(f.finYear);
    this.setGroup(next.group);
  }

  /** Opens the APO works register filtered to one row. */
  works(r: BreakdownRow) {
    const f = this.filter();
    const qp: Record<string, string | number> = {};
    const stateId = r.stateId ?? f.stateId;
    const divId = r.divId ?? f.divId;
    const fy = r.finYear ?? f.finYear;
    if (stateId != null) qp['stateId'] = stateId;
    if (divId != null) qp['divId'] = divId;
    if (fy) qp['finYear'] = fy;
    if (this.group() === 'heading') qp['mainName'] = r.label;
    void this.router.navigate(['/works'], { queryParams: qp });
  }

  resetFilters() {
    this.loc.set({ stateId: null, circleId: null, divId: null });
    this.finYear.set(null);
    this.setGroup('state');
  }

  groupLabel(g = this.group()): string {
    return GROUPS.find((x) => x.value === g)?.label ?? g;
  }

  crore(v: number | null | undefined): string {
    return v == null ? '-' : '₹' + (v / 1e7).toLocaleString('en-IN', { maximumFractionDigits: 2 }) + ' Cr';
  }

  async export(kind: 'excel' | 'pdf') {
    const d = this.data();
    if (!d) return;
    const t = {
      title: `${this.card().title} by ${this.groupLabel()}`,
      columns: [
        { key: 'label', label: this.groupLabel() },
        { key: 'works', label: 'APO works' },
        { key: 'fundCr', label: 'Fund approved (Rs Cr)' },
        { key: 'costCr', label: 'Total costing (Rs Cr)' },
        { key: 'utilisedCr', label: 'Fund utilised (Rs Cr)' },
        { key: 'utilisedPct', label: 'Utilisation %' },
        { key: 'area', label: 'Area achieved (ha)' },
        { key: 'approvedArea', label: 'Approved area (ha)' },
        { key: 'divisions', label: 'Divisions' },
        { key: 'inspections', label: 'Inspections' },
      ],
      rows: this.rows().map((r) => ({
        ...r, fundCr: round2(r.fundApproved / 1e7), costCr: round2(r.totalCost / 1e7), utilisedCr: round2(r.fundUtilised / 1e7),
      })) as unknown as Record<string, unknown>[],
      pivot: {
        rows: ['label'], cols: [],
        values: [{ key: 'works', fn: 'sum' as const }, { key: 'fundCr', fn: 'sum' as const }, { key: 'utilisedCr', fn: 'sum' as const }],
      },
    };
    try {
      await (kind === 'excel' ? this.exporter.excel(t) : this.exporter.pdf(t));
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  print() {
    window.print();
  }
}

function cmp(a: string, b: string): number {
  return a.localeCompare(b, 'en', { numeric: true });
}

function round2(v: number): number {
  return Math.round(v * 100) / 100;
}

function fallbackYears(): string[] {
  const now = new Date();
  const cur = now.getMonth() >= 3 ? now.getFullYear() : now.getFullYear() - 1;
  const out: string[] = [];
  for (let y = cur; y >= 2018; y--) out.push(`${y}-${y + 1}`);
  return out;
}
