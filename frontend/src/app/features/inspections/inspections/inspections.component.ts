import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { ApiService } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { Inspection } from '../../../core/models/models';
import { OfflineSyncService } from '../../../core/offline/offline-sync.service';
import { KmlApi } from '../../../core/services/http/kml.api';
import { DataTableComponent, Col } from '../../../shared/components/data-table/data-table.component';
import { IconComponent } from '../../../shared/components/icon/icon.component';

/** Inspection row with its CAMPA hierarchy resolved (APO work path, or the legacy activity). */
export interface InspectionRow extends Inspection {
  head: string;
  sub: string;
  wt: string;
  act: string;
}

export type FilterKey = 'head' | 'sub' | 'wt' | 'act' | 'stateName' | 'divisionName' | 'finYear';

export interface FilterDef {
  key: FilterKey;
  label: string;
  all: string;
}

/** Hierarchy first (Activity head > Sub-activity > Work type > Activity), then location and year. */
export const FILTERS: FilterDef[] = [
  { key: 'head', label: 'Activity head', all: 'All activity heads' },
  { key: 'sub', label: 'Sub-activity', all: 'All sub-activities' },
  { key: 'wt', label: 'Work type', all: 'All work types' },
  { key: 'act', label: 'Activity', all: 'All activities' },
  { key: 'stateName', label: 'State / UT', all: 'All states' },
  { key: 'divisionName', label: 'Division', all: 'All divisions' },
  { key: 'finYear', label: 'Financial year', all: 'All years' },
];

const NONE = '—';

export function toRow(i: Inspection): InspectionRow {
  return {
    ...i,
    head: i.activityHead || (i.workId ? NONE : 'Non-APO inspection'),
    sub: i.majorheadName || i.activityName || NONE,
    wt: i.workTypeName || NONE,
    act: i.workActivityName || (i.workId ? 'Whole work' : i.activityName) || NONE,
  };
}

/**
 * Faceted options: each filter lists only the values present in rows matching every *other* filter, with counts,
 * so the dropdowns always reflect the current data and never lead to an empty result.
 */
export function facetOptions(rows: InspectionRow[], sel: Partial<Record<FilterKey, string>>, key: FilterKey) {
  const counts = new Map<string, number>();
  for (const r of rows) {
    if (FILTERS.some((f) => f.key !== key && sel[f.key] && String(r[f.key] ?? NONE) !== sel[f.key])) continue;
    const v = String(r[key] ?? NONE) || NONE;
    counts.set(v, (counts.get(v) || 0) + 1);
  }
  return [...counts.entries()].sort((a, b) => a[0].localeCompare(b[0], undefined, { numeric: true })).map(([value, count]) => ({ value, count }));
}

export function applyFilters(rows: InspectionRow[], sel: Partial<Record<FilterKey, string>>) {
  return rows.filter((r) => FILTERS.every((f) => !sel[f.key] || String(r[f.key] ?? NONE) === sel[f.key]));
}

@Component({
  selector: 'app-inspections',
  imports: [IconComponent, FormsModule, RouterLink, DataTableComponent],
  templateUrl: './inspections.component.html',
  styleUrl: './inspections.component.scss',
})
export class InspectionsComponent implements OnInit {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private router = inject(Router);
  private route = inject(ActivatedRoute);
  private offline = inject(OfflineSyncService);

  readonly filters = FILTERS;
  readonly statuses = ['', 'ASSIGNED', 'DRAFT', 'SUBMITTED', 'APPROVED', 'RETURNED'];
  readonly all = signal<InspectionRow[]>([]);
  readonly sel = signal<Partial<Record<FilterKey, string>>>({});
  readonly status = signal('');
  readonly loading = signal(true);
  /** "Monitored Activities" tab: only forms approved by the team lead, for National, CEO, State/UT and DFO. */
  readonly approvedOnly = !!this.route.snapshot.data['approved'];

  /** Rows matching the hierarchy/location filters (status tabs count these). */
  readonly filtered = computed(() => applyFilters(this.all(), this.sel()));
  readonly list = computed(() => (this.status() ? this.filtered().filter((i) => i.status === this.status()) : this.filtered()));
  readonly counts = computed(() => {
    const c: Record<string, number> = { ALL: this.filtered().length };
    this.filtered().forEach((i) => (c[i.status] = (c[i.status] || 0) + 1));
    return c;
  });
  readonly options = computed(() => {
    const rows = this.all();
    const sel = this.sel();
    return Object.fromEntries(FILTERS.map((f) => [f.key, facetOptions(rows, sel, f.key)])) as Record<FilterKey, { value: string; count: number }[]>;
  });
  readonly active = computed(() => FILTERS.filter((f) => this.sel()[f.key]).length);

  cols: Col[] = [
    { key: 'code', label: 'Code' },
    { key: 'workCode', label: 'APO work', hideMobile: true },
    { key: 'head', label: 'Activity head', hideMobile: true },
    { key: 'sub', label: 'Sub-activity', hideMobile: true },
    { key: 'wt', label: 'Work type', hideMobile: true },
    { key: 'act', label: 'Activity' },
    { key: 'stateName', label: 'State', hideMobile: true },
    { key: 'divisionName', label: 'Division', hideMobile: true },
    { key: 'finYear', label: 'FY', hideMobile: true },
    { key: 'inspectorName', label: this.approvedOnly ? 'Ground worker' : 'Inspector', hideMobile: true },
    { key: 'teamLeadName', label: this.approvedOnly ? 'Approved by (TL)' : 'Team Lead', hideMobile: true },
    { key: 'status', label: 'Status', type: 'badge' },
    { key: 'score', label: 'Score', type: 'score' },
    { key: 'grade', label: 'Grade', hideMobile: true },
    this.approvedOnly ? { key: 'approvedAt', label: 'Approved on', type: 'date' } : { key: 'dueDate', label: 'Due', type: 'date', hideMobile: true },
    { key: 'updatedAt', label: 'Updated', type: 'date', hideMobile: true },
  ];

  async ngOnInit() {
    const q = this.route.snapshot.queryParamMap;
    this.status.set(this.approvedOnly ? 'APPROVED' : q.get('status') || '');
    const sel: Partial<Record<FilterKey, string>> = {};
    for (const f of FILTERS) if (q.get(f.key)) sel[f.key] = q.get(f.key)!;
    this.sel.set(sel);
    try {
      const list = await this.api.get<Inspection[]>('/api/inspections');
      this.all.set(list.map(toRow));
      void this.prefetch(list);
    } finally {
      this.loading.set(false);
    }
    this.prune();
  }

  /** Saves my open field inspections, their forms and APO KML boundaries on the device so they open offline at the site. */
  private async prefetch(list: Inspection[]) {
    const me = this.auth.user()?.id;
    if (!navigator.onLine || me == null) return;
    const open = list.filter((i) => i.inspectorId === me && ['ASSIGNED', 'DRAFT', 'RETURNED'].includes(i.status)).slice(0, 25);
    const works = new Set<number>();
    for (const i of open) {
      if (!navigator.onLine) return;
      try {
        await this.offline.cachedGet(`/api/inspections/${i.id}`);
        await this.offline.cachedGet(`/api/inspections/${i.id}/schema`);
        // DEMO-OFF KML: uncomment to save the KML on the device for the offline site location check
        // if (i.workId && !works.has(i.workId)) {
        //   works.add(i.workId);
        //   await this.offline.cachedGet(KmlApi.workUrl(i.workId));
        // }
      } catch {
        /* best effort */
      }
    }
  }

  set(key: FilterKey, value: string) {
    this.sel.update((s) => ({ ...s, [key]: value || undefined }));
    this.prune();
    this.sync();
  }

  setStatus(s: string) {
    this.status.set(s);
    this.sync();
  }

  reset() {
    this.sel.set({});
    this.sync();
  }

  /** Drops selections that have no rows left under the other filters. */
  private prune() {
    let changed = true;
    while (changed) {
      changed = false;
      const s = { ...this.sel() };
      for (const f of FILTERS) {
        if (s[f.key] && !facetOptions(this.all(), s, f.key).some((o) => o.value === s[f.key])) {
          delete s[f.key];
          changed = true;
        }
      }
      if (changed) this.sel.set(s);
    }
  }

  private sync() {
    const queryParams: Record<string, string | null> = { status: this.approvedOnly ? null : this.status() || null };
    for (const f of FILTERS) queryParams[f.key] = this.sel()[f.key] || null;
    this.router.navigate([], { relativeTo: this.route, queryParams, replaceUrl: true });
  }

  open(i: Inspection) {
    this.router.navigate(['/inspections', i.id]);
  }

  xlsx() {
    this.api.download('/api/export/inspections.xlsx?' + new URLSearchParams({ status: this.status(), activityId: '', state: this.sel().stateName || '' }).toString(), 'inspections.xlsx');
  }
}