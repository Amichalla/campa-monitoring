import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AnalyticsApi } from '../../core/services/http/analytics.api';
import {
  ANALYTICS_METRICS, AnalyticsGroupBy, AnalyticsQuery, AnalyticsResult, AnalyticsRow, FormAgg, FormGroupBy, FormResult,
  LogframeFields,
} from '../../core/models/analytics.models';
import { LocationValue } from '../../core/models/master.models';
import { ExportImportService } from '../../core/services/export-import.service';
import { ToastService } from '../../core/services/toast.service';
import { errorMessage } from '../../core/interceptors/auth.interceptor';
import { I18nService, TranslatePipe } from '../../core/i18n/i18n.service';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { LocationPickerComponent } from '../../shared/components/location-picker/location-picker.component';
import { ChartKind, ChartSpec, HcChartComponent } from '../../shared/components/chart/hc-chart.component';
import { UiMultiselectComponent, UiPageBannerComponent, UiSelectComponent } from '../../shared/ui';

export type WidgetView = ChartKind | 'table';

/** Widget on log-frame inspection form data instead of PARIVESH works. */
export interface FormWidgetConfig {
  logframeId: number | null;
  field: string | null;
  agg: FormAgg;
  groupBy: FormGroupBy;
}

export interface Widget {
  id: string;
  title: string;
  /** 'works' = PARIVESH APO works / activities (default), 'form' = answers captured in log-frame inspection forms. */
  source?: 'works' | 'form';
  groupBy: AnalyticsGroupBy;
  /** Optional second dimension: one series per value (stacked / multi-series charts). */
  splitBy?: AnalyticsGroupBy | null;
  metric: keyof AnalyticsRow;
  view: WidgetView;
  top: number;
  wide: boolean;
  form?: FormWidgetConfig;
}

const STORE_KEY = 'analytics.widgets.v2';

export const DEFAULT_WIDGETS: Widget[] = [
  { id: 'w1', title: 'Completion by activity', groupBy: 'activity', metric: 'completionPct', view: 'bar', top: 12, wide: false },
  { id: 'w2', title: 'Fund utilised by division', groupBy: 'division', metric: 'fundUtilised', view: 'column', top: 10, wide: false },
  { id: 'w3', title: 'Works by financial year', groupBy: 'finYear', metric: 'works', view: 'donut', top: 0, wide: false },
  { id: 'w4', title: 'Activities by sub-activity', groupBy: 'subActivity', metric: 'activities', view: 'pie', top: 8, wide: false },
  { id: 'w6', title: 'Fund approved by State/UT and log frame', groupBy: 'state', splitBy: 'logframe', metric: 'fundApproved', view: 'stacked', top: 15, wide: true },
  { id: 'w5', title: 'Activity-wise progress register', groupBy: 'activity', metric: 'completionPct', view: 'table', top: 0, wide: true },
];

export const GROUP_OPTIONS: { value: AnalyticsGroupBy; label: string }[] = [
  { value: 'activity', label: 'Activity' },
  { value: 'logframe', label: 'Log frame' },
  { value: 'state', label: 'State' },
  { value: 'circle', label: 'Circle' },
  { value: 'division', label: 'Division' },
  { value: 'finYear', label: 'Financial year' },
  { value: 'heading', label: 'Heading' },
  { value: 'subActivity', label: 'Sub-activity' },
  { value: 'workType', label: 'Work type' },
];

export const VIEWS: { value: WidgetView; icon: string; label: string }[] = [
  { value: 'pie', icon: 'pie', label: 'Pie' },
  { value: 'donut', icon: 'donut', label: 'Donut' },
  { value: 'bar', icon: 'bar-h', label: 'Bar' },
  { value: 'column', icon: 'bars', label: 'Column' },
  { value: 'stacked', icon: 'layers', label: 'Stacked' },
  { value: 'line', icon: 'line', label: 'Line' },
  { value: 'spline', icon: 'spline', label: 'Spline' },
  { value: 'area', icon: 'area', label: 'Area' },
  { value: 'table', icon: 'table', label: 'Table' },
];

export const FORM_GROUPS: { value: FormGroupBy; label: string }[] = [
  { value: 'state', label: 'State' },
  { value: 'circle', label: 'Circle' },
  { value: 'division', label: 'Division' },
  { value: 'finYear', label: 'Financial year' },
  { value: 'activity', label: 'Activity' },
  { value: 'inspector', label: 'Inspector' },
  { value: 'month', label: 'Month' },
  { value: 'status', label: 'Status' },
  { value: 'answer', label: 'Answer (choice fields)' },
];

export const FORM_AGGS: { value: FormAgg; label: string }[] = [
  { value: 'avg', label: 'Average' },
  { value: 'sum', label: 'Sum' },
  { value: 'min', label: 'Minimum' },
  { value: 'max', label: 'Maximum' },
  { value: 'count', label: 'Count' },
];

export function resultKey(groupBy: AnalyticsGroupBy, splitBy?: AnalyticsGroupBy | null): string {
  return splitBy && splitBy !== groupBy ? `${groupBy}|${splitBy}` : groupBy;
}

export function formKey(f: FormWidgetConfig | undefined): string | null {
  return f?.logframeId && f.field ? `${f.logframeId}|${f.field}|${f.agg}|${f.groupBy}` : null;
}

/** Picks and orders the rows a widget plots: years chronologically, everything else by the metric (top N). */
export function widgetRows(rows: AnalyticsRow[], w: Pick<Widget, 'groupBy' | 'metric' | 'top'>): AnalyticsRow[] {
  const list = [...rows];
  if (w.groupBy === 'finYear') list.sort((a, b) => a.label.localeCompare(b.label));
  else list.sort((a, b) => Number(b[w.metric] ?? 0) - Number(a[w.metric] ?? 0));
  return w.top > 0 ? list.slice(0, w.top) : list;
}

/** Rupees → lakh for readable chart axes. */
export function metricValue(row: AnalyticsRow, metric: keyof AnalyticsRow): number | null {
  const v = row[metric] as number | null;
  if (v == null) return null;
  const m = ANALYTICS_METRICS.find((x) => x.key === metric);
  return m?.money ? Math.round((v / 1e5) * 100) / 100 : v;
}

/**
 * Self-service analytics dashboard (National / State / DFO - scoped by the backend):
 * global filters, configurable widgets (pie/donut/bar/column/line/area/table), activity comparison, exports.
 */
@Component({
  selector: 'app-analytics',
  imports: [
    FormsModule, DecimalPipe, RouterLink, IconComponent, LocationPickerComponent, HcChartComponent, TranslatePipe,
    UiSelectComponent, UiMultiselectComponent, UiPageBannerComponent,
  ],
  templateUrl: './analytics.component.html',
  styleUrl: './analytics.component.scss',
})
export class AnalyticsComponent {
  private api = inject(AnalyticsApi);
  private exporter = inject(ExportImportService);
  private toast = inject(ToastService);
  private i18n = inject(I18nService);

  readonly metrics = ANALYTICS_METRICS;
  readonly groups = GROUP_OPTIONS;
  readonly views = VIEWS;
  readonly compareDims = GROUP_OPTIONS.filter((g) => g.value !== 'activity');
  readonly formGroups = FORM_GROUPS;
  readonly formAggs = FORM_AGGS;
  readonly catalog = signal<LogframeFields[]>([]);
  readonly formResults = signal<Record<string, FormResult>>({});

  // filters
  readonly loc = signal<LocationValue>({ stateId: null, circleId: null, divId: null });
  readonly finYear = signal<string | null>(null);
  readonly heading = signal<string | null>(null);
  readonly subActivity = signal<string | null>(null);
  readonly workType = signal<string | null>(null);
  readonly activities = signal<string[]>([]);
  readonly filtersOpen = signal(true);

  // compare
  readonly compareDim = signal<AnalyticsGroupBy>('finYear');
  readonly compareMetric = signal<keyof AnalyticsRow>('completionPct');
  readonly compareView = signal<WidgetView>('column');
  readonly compareResult = signal<AnalyticsResult | null>(null);

  readonly widgets = signal<Widget[]>(loadWidgets());
  readonly results = signal<Record<string, AnalyticsResult>>({});
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly editing = signal<string | null>(null);

  readonly query = computed<AnalyticsQuery>(() => {
    const l = this.loc();
    return {
      stateId: l.stateId, circleId: l.circleId, divId: l.divId,
      finYear: this.finYear(), heading: this.heading(), subActivity: this.subActivity(), workType: this.workType(),
      activities: this.activities(),
    };
  });

  readonly base = computed(() => this.results()['activity'] ?? Object.values(this.results())[0] ?? null);
  readonly summary = computed(() => this.base()?.summary ?? null);
  readonly facets = computed(() => this.base()?.facets ?? { finYears: [], headings: [], subActivities: [], workTypes: [], activities: [] });
  readonly activeFilters = computed(() => {
    const q = this.query();
    return [q.stateId, q.circleId, q.divId, q.finYear, q.heading, q.subActivity, q.workType].filter((x) => x != null && x !== '').length
      + (q.activities?.length ? 1 : 0);
  });
  readonly canCompare = computed(() => this.activities().length >= 2);

  readonly compareSpec = computed<ChartSpec | null>(() => {
    const c = this.compareResult()?.compare;
    if (!c) return null;
    const m = this.compareMetric();
    const meta = ANALYTICS_METRICS.find((x) => x.key === m);
    const view = this.compareView();
    return {
      kind: view === 'table' || view === 'pie' || view === 'donut' ? 'column' : view,
      categories: c.categories,
      series: c.series.map((s) => ({ name: s.name, data: s.rows.map((r) => metricValue(r, m)) })),
      pct: meta?.pct,
      unit: meta?.money ? '₹ lakh' : undefined,
    };
  });

  /** Rows and chart spec per widget; specs are reused while unchanged so charts don't redraw needlessly. */
  readonly cards = computed(() => {
    const prev = this.prevSpecs;
    const next = new Map<string, { sig: string; spec: ChartSpec }>();
    const out = this.widgets().map((w) => {
      const rows = this.rowsFor(w);
      const matrix = this.matrixFor(w, rows);
      const spec = this.specFor(w, rows);
      const sig = JSON.stringify(spec);
      const old = prev.get(w.id);
      const keep = old && old.sig === sig ? old.spec : spec;
      next.set(w.id, { sig, spec: keep });
      const n = matrix ? matrix.categories.length : rows.length;
      const has = w.source === 'form' ? n > 0 : rows.length > 0;
      return { w, rows, matrix, has, spec: keep, height: w.view === 'bar' ? Math.max(280, n * 28) : w.splitBy || w.source === 'form' ? 360 : 300 };
    });
    this.prevSpecs = next;
    return out;
  });
  private prevSpecs = new Map<string, { sig: string; spec: ChartSpec }>();

  private seq = 0;

  constructor() {
    effect(() => {
      const q = this.query();
      const keys = [...new Set<string>(['activity', ...this.widgets().filter((w) => w.source !== 'form').map((w) => resultKey(w.groupBy, w.splitBy))])];
      untracked(() => void this.load(q, keys));
    });
    effect(() => {
      const q = this.query();
      const configs = this.widgets().filter((w) => w.source === 'form' && formKey(w.form)).map((w) => w.form!);
      untracked(() => void this.loadForms(q, configs));
    });
    this.api.formFields().then((c) => this.catalog.set(c)).catch(() => this.catalog.set([]));
    effect(() => {
      const q = this.query();
      const dim = this.compareDim();
      const can = this.canCompare();
      untracked(() => void this.loadCompare(q, dim, can));
    });
    effect(() => localStorage.setItem(STORE_KEY, JSON.stringify(this.widgets())));
    // Cascading filters: drop a selection that no longer exists under the parent filters.
    effect(() => {
      const f = this.facets();
      if (!this.base()) return;
      untracked(() => {
        const keep = (sig: { (): string | null; set(v: string | null): void }, list: string[]) => {
          const v = sig();
          if (v && !list.includes(v)) sig.set(null);
        };
        keep(this.finYear, f.finYears);
        keep(this.heading, f.headings);
        keep(this.subActivity, f.subActivities);
        keep(this.workType, f.workTypes);
        const acts = this.activities().filter((a) => f.activities.includes(a));
        if (acts.length !== this.activities().length) this.activities.set(acts);
      });
    });
  }

  private async load(q: AnalyticsQuery, keys: string[]) {
    const id = ++this.seq;
    this.loading.set(true);
    this.error.set(null);
    try {
      const res = await Promise.all(keys.map((k) => {
        const [g, s] = k.split('|') as [AnalyticsGroupBy, AnalyticsGroupBy | undefined];
        return this.api.activities(q, g, s);
      }));
      if (id !== this.seq) return;
      const map: Record<string, AnalyticsResult> = {};
      keys.forEach((k, i) => (map[k] = res[i]));
      this.results.set(map);
    } catch (e) {
      if (id === this.seq) this.error.set(errorMessage(e));
    } finally {
      if (id === this.seq) this.loading.set(false);
    }
  }

  private formSeq = 0;

  private async loadForms(q: AnalyticsQuery, configs: FormWidgetConfig[]) {
    const id = ++this.formSeq;
    const uniq = new Map<string, FormWidgetConfig>();
    configs.forEach((f) => uniq.set(formKey(f)!, f));
    const out: Record<string, FormResult> = {};
    await Promise.all([...uniq].map(async ([k, f]) => {
      try {
        out[k] = await this.api.formData({ ...q, logframeId: f.logframeId!, field: f.field!, agg: f.agg, groupBy: f.groupBy });
      } catch {
        /* the widget shows "no data" */
      }
    }));
    if (id === this.formSeq) this.formResults.set(out);
  }

  private async loadCompare(q: AnalyticsQuery, dim: AnalyticsGroupBy, can: boolean) {
    if (!can) return this.compareResult.set(null);
    try {
      this.compareResult.set(await this.api.activities(q, dim));
    } catch {
      this.compareResult.set(null);
    }
  }

  // ---------- widgets ----------
  rowsFor(w: Widget): AnalyticsRow[] {
    if (w.source === 'form') return [];
    return widgetRows(this.results()[resultKey(w.groupBy, w.splitBy)]?.rows ?? [], w);
  }

  formFor(w: Widget): FormResult | null {
    const k = formKey(w.form);
    return k ? this.formResults()[k] ?? null : null;
  }

  /** Multi-series data: split widgets (top N categories x one series per split value) and form-data widgets. */
  matrixFor(w: Widget, rows = this.rowsFor(w)): { categories: string[]; series: { name: string; data: (number | null)[] }[] } | null {
    if (w.source === 'form') {
      const f = this.formFor(w);
      if (!f) return null;
      const n = w.top > 0 && f.groupBy !== 'finYear' && f.groupBy !== 'month' ? w.top : f.categories.length;
      return { categories: f.categories.slice(0, n), series: f.series.map((s) => ({ name: s.name, data: s.data.slice(0, n) })) };
    }
    const split = w.splitBy ? this.results()[resultKey(w.groupBy, w.splitBy)]?.split : null;
    if (!split) return null;
    const idx = rows.map((r) => split.categories.indexOf(r.label)).filter((i) => i >= 0);
    return {
      categories: idx.map((i) => split.categories[i]),
      series: split.series.map((s) => ({ name: s.name, data: idx.map((i) => (s.rows[i] ? metricValue(s.rows[i], w.metric) : null)) })),
    };
  }

  specFor(w: Widget, rows = this.rowsFor(w)): ChartSpec {
    const matrix = this.matrixFor(w, rows);
    const multi = (matrix?.series.length ?? 0) > 1;
    const kind: ChartKind = w.view === 'table' ? 'column' : multi && (w.view === 'pie' || w.view === 'donut') ? 'stacked' : w.view;
    if (w.source === 'form') {
      return { kind, categories: matrix?.categories ?? [], series: matrix?.series ?? [] };
    }
    const meta = ANALYTICS_METRICS.find((x) => x.key === w.metric);
    return {
      kind: matrix ? kind : w.view === 'table' || w.view === 'stacked' ? 'column' : w.view,
      categories: matrix?.categories ?? rows.map((r) => r.label),
      series: matrix?.series ?? [{ name: this.i18n.t(meta?.label ?? String(w.metric)), data: rows.map((r) => metricValue(r, w.metric)) }],
      pct: meta?.pct,
      unit: meta?.money ? '₹ lakh' : undefined,
    };
  }

  fieldsOf(id: number | null | undefined) {
    return this.catalog().find((l) => l.id === id)?.fields ?? [];
  }

  isChoice(w: Widget): boolean {
    const f = this.fieldsOf(w.form?.logframeId).find((x) => x.key === w.form?.field);
    return !!f && !f.numeric;
  }

  setSource(w: Widget, source: 'works' | 'form') {
    if (source === 'form' && !w.form) {
      const lf = this.catalog()[0];
      this.update(w, { source, form: { logframeId: lf?.id ?? null, field: lf?.fields[0]?.key ?? null, agg: 'avg', groupBy: 'state' } });
    } else {
      this.update(w, { source });
    }
  }

  updateForm(w: Widget, patch: Partial<FormWidgetConfig>) {
    const cur: FormWidgetConfig = w.form ?? { logframeId: null, field: null, agg: 'avg', groupBy: 'state' };
    const next = { ...cur, ...patch };
    if (patch.logframeId !== undefined && patch.logframeId !== cur.logframeId) next.field = this.fieldsOf(patch.logframeId)[0]?.key ?? null;
    const field = this.fieldsOf(next.logframeId).find((x) => x.key === next.field);
    if (field && !field.numeric) next.agg = 'count';
    else if (field?.numeric && next.agg === 'count' && patch.agg === undefined) next.agg = 'avg';
    if (field?.numeric && next.groupBy === 'answer') next.groupBy = 'state';
    this.update(w, { form: next });
  }

  caption(w: Widget): string {
    if (w.source === 'form') {
      const f = this.formFor(w);
      if (!f) return '';
      const agg = FORM_AGGS.find((a) => a.value === f.agg)?.label ?? f.agg;
      const by = FORM_GROUPS.find((g) => g.value === f.groupBy)?.label ?? f.groupBy;
      return `${f.logframe} · ${f.fieldLabel} · ${agg} · by ${by} · ${f.inspections} inspections`;
    }
    let s = `${this.i18n.t(this.metricLabel(w.metric))} · by ${this.i18n.t(this.dimLabel(w.groupBy))}`;
    if (w.splitBy) s += ` × ${this.i18n.t(this.dimLabel(w.splitBy))}`;
    if (w.top) s += ` · top ${w.top}`;
    return s;
  }

  metricLabel(key: keyof AnalyticsRow): string {
    return ANALYTICS_METRICS.find((m) => m.key === key)?.label ?? String(key);
  }

  update(w: Widget, patch: Partial<Widget>) {
    this.widgets.update((list) => list.map((x) => (x.id === w.id ? { ...x, ...patch } : x)));
  }

  remove(w: Widget) {
    this.widgets.update((list) => list.filter((x) => x.id !== w.id));
  }

  move(w: Widget, dir: -1 | 1) {
    this.widgets.update((list) => {
      const i = list.findIndex((x) => x.id === w.id);
      const j = i + dir;
      if (i < 0 || j < 0 || j >= list.length) return list;
      const copy = [...list];
      [copy[i], copy[j]] = [copy[j], copy[i]];
      return copy;
    });
  }

  addWidget() {
    const id = 'w' + Date.now().toString(36);
    this.widgets.update((list) => [...list, { id, title: 'New widget', groupBy: 'division', metric: 'completionPct', view: 'column', top: 10, wide: false }]);
    this.editing.set(id);
  }

  resetLayout() {
    this.widgets.set(DEFAULT_WIDGETS.map((w) => ({ ...w })));
    this.editing.set(null);
  }

  resetFilters() {
    this.loc.set({ stateId: null, circleId: null, divId: null });
    this.finYear.set(null);
    this.heading.set(null);
    this.subActivity.set(null);
    this.workType.set(null);
    this.activities.set([]);
  }

  // ---------- exports ----------
  private table(title: string, rows: AnalyticsRow[], firstCol: string) {
    return {
      title,
      columns: [{ key: 'label', label: firstCol }, ...ANALYTICS_METRICS.map((m) => ({ key: m.key as string, label: m.label }))],
      rows: rows as unknown as Record<string, unknown>[],
      pivot: { rows: ['label'], cols: [], values: [{ key: 'works', fn: 'sum' as const }, { key: 'fundUtilised', fn: 'sum' as const }] },
    };
  }

  async exportWidget(w: Widget, kind: 'excel' | 'pdf') {
    const matrix = this.matrixFor(w);
    const group = w.source === 'form'
      ? FORM_GROUPS.find((g) => g.value === w.form?.groupBy)?.label ?? 'Group'
      : GROUP_OPTIONS.find((g) => g.value === w.groupBy)?.label ?? 'Group';
    const t = matrix
      ? {
          title: w.title,
          columns: [{ key: 'label', label: group }, ...matrix.series.map((s, i) => ({ key: 's' + i, label: s.name }))],
          rows: matrix.categories.map((c, ci) => {
            const r: Record<string, unknown> = { label: c };
            matrix.series.forEach((s, i) => (r['s' + i] = s.data[ci]));
            return r;
          }),
        }
      : this.table(w.title, this.rowsFor(w), group);
    try {
      await (kind === 'excel' ? this.exporter.excel(t) : this.exporter.pdf(t));
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async exportCompare(kind: 'excel' | 'pdf') {
    const c = this.compareResult()?.compare;
    if (!c) return;
    const m = this.compareMetric();
    const rows = c.categories.map((cat, i) => {
      const r: Record<string, unknown> = { label: cat };
      c.series.forEach((s) => (r[s.name] = s.rows[i]?.[m] ?? null));
      return r;
    });
    const t = {
      title: `Comparison - ${this.metricLabel(m)}`,
      columns: [{ key: 'label', label: this.dimLabel(c.dimension) }, ...c.series.map((s) => ({ key: s.name, label: s.name }))],
      rows,
    };
    try {
      await (kind === 'excel' ? this.exporter.excel(t) : this.exporter.pdf(t));
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  dimLabel(d: string): string {
    return GROUP_OPTIONS.find((g) => g.value === d)?.label ?? d;
  }

  print() {
    window.print();
  }

  crore(v: number | null | undefined): string {
    return v == null ? '-' : '₹' + (v / 1e7).toLocaleString('en-IN', { maximumFractionDigits: 2 }) + ' Cr';
  }

  pctClass(v: number | null | undefined): string {
    const n = v ?? 0;
    return n >= 90 ? 'hi' : n >= 50 ? 'mid' : 'lo';
  }
}

function loadWidgets(): Widget[] {
  try {
    const raw = localStorage.getItem(STORE_KEY);
    const list = raw ? (JSON.parse(raw) as Widget[]) : null;
    if (Array.isArray(list) && list.length && list.every((w) => w.id && w.groupBy && w.metric && w.view)) return list;
  } catch {
    /* fall through */
  }
  return DEFAULT_WIDGETS.map((w) => ({ ...w }));
}
