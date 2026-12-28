import { Component, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { KmlActivityOverlap, KmlOverlapQuery, KmlOverlapRow, KmlOverlapRows, KmlOverlapSummary, OverlapKind } from '../../core/models/kml.models';
import { KmlApi } from '../../core/services/http/kml.api';
import { ExportImportService } from '../../core/services/export-import.service';
import { ToastService } from '../../core/services/toast.service';
import { errorMessage } from '../../core/interceptors/auth.interceptor';
import { TranslatePipe } from '../../core/i18n/i18n.service';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { UiPageBannerComponent, UiSelectComponent } from '../../shared/ui';

export const KIND_LABEL: Record<OverlapKind, string> = {
  SAME_BOUNDARY: 'Same boundary',
  PARTIAL: 'Partly overlapping',
  CONTAINS: 'Contains other',
  WITHIN: 'Inside other',
};

/**
 * /kml-overlaps — activity-wise count of APO KML boundaries that overlap another work's boundary
 * (National / CEO / State / DFO, scoped by role). Activity → list of KMLs → KML page (map, overlaps, land use).
 */
@Component({
  selector: 'app-kml-overlaps',
  imports: [FormsModule, DecimalPipe, DatePipe, RouterLink, IconComponent, TranslatePipe, UiPageBannerComponent, UiSelectComponent],
  templateUrl: './kml-overlaps.component.html',
  styleUrl: './kml-overlaps.component.scss',
})
export class KmlOverlapsComponent {
  private api = inject(KmlApi);
  private exporter = inject(ExportImportService);
  private toast = inject(ToastService);
  private route = inject(ActivatedRoute);
  private router = inject(Router);

  readonly kinds = Object.entries(KIND_LABEL).map(([k, v]) => ({ key: k as OverlapKind, label: v }));

  readonly stateId = signal<string | null>(null);
  readonly divId = signal<string | null>(null);
  readonly finYear = signal<string | null>(null);
  readonly otherWorks = signal(true);
  /** Selected activity ('' = all activities). null = none selected yet. */
  readonly activity = signal<string | null>(null);
  readonly kind = signal<OverlapKind | null>(null);
  readonly q = signal('');

  readonly summary = signal<KmlOverlapSummary | null>(null);
  readonly rows = signal<KmlOverlapRows | null>(null);
  readonly loading = signal(true);
  readonly listLoading = signal(false);
  readonly error = signal<string | null>(null);
  readonly expanded = signal<Set<string>>(new Set());

  private listEl = viewChild<ElementRef<HTMLElement>>('list');

  readonly stateOpts = computed(() => (this.summary()?.states || []).map((s) => ({ label: `${s.name} (${s.kmls})`, value: s.id })));
  readonly divOpts = computed(() => (this.summary()?.divisions || []).map((s) => ({ label: `${s.name} (${s.kmls})`, value: s.id })));
  readonly yearOpts = computed(() => this.summary()?.finYears || []);
  readonly maxOverlapping = computed(() => Math.max(1, ...(this.summary()?.activities || []).map((a) => a.overlapping)));
  readonly filtered = computed(() => {
    const q = this.q().trim().toLowerCase();
    const items = this.rows()?.items || [];
    if (!q) return items;
    return items.filter((r) => [r.workCode, r.name, r.divisionName, r.finYear, ...r.with.map((w) => w.workCode)].some((s) => (s || '').toLowerCase().includes(q)));
  });

  constructor() {
    const p = this.route.snapshot.queryParamMap;
    this.stateId.set(p.get('stateId'));
    this.divId.set(p.get('divId'));
    this.finYear.set(p.get('finYear'));
    this.otherWorks.set(p.get('otherWorks') !== 'false');
    this.kind.set((p.get('kind') as OverlapKind) || null);
    this.activity.set(p.has('activity') ? p.get('activity') : null);
    this.load();
  }

  private query(): KmlOverlapQuery {
    return { stateId: this.stateId(), divId: this.divId(), finYear: this.finYear(), otherWorks: this.otherWorks() };
  }

  async load() {
    this.loading.set(true);
    this.error.set(null);
    try {
      this.summary.set(await this.api.overlapSummary(this.query()));
      if (this.activity() !== null) await this.loadList(false);
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.loading.set(false);
    }
    this.syncUrl();
  }

  async loadList(scroll = true) {
    this.listLoading.set(true);
    try {
      this.rows.set(await this.api.overlapList({ ...this.query(), activity: this.activity() || null, kind: this.kind() }));
      this.expanded.set(new Set());
      if (scroll) setTimeout(() => this.listEl()?.nativeElement.scrollIntoView({ behavior: 'smooth', block: 'start' }), 50);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.listLoading.set(false);
    }
  }

  setState(v: string | null) {
    this.stateId.set(v);
    this.divId.set(null);
    this.load();
  }

  setFilter(sig: { set: (v: any) => void }, v: unknown) {
    sig.set(v);
    this.load();
  }

  pick(a: KmlActivityOverlap | null) {
    this.activity.set(a ? a.activity : '');
    this.loadList();
    this.syncUrl();
  }

  setKind(k: OverlapKind | null) {
    this.kind.set(k);
    this.loadList(false);
    this.syncUrl();
  }

  reset() {
    this.stateId.set(null);
    this.divId.set(null);
    this.finYear.set(null);
    this.otherWorks.set(true);
    this.kind.set(null);
    this.activity.set(null);
    this.rows.set(null);
    this.q.set('');
    this.load();
  }

  toggle(r: KmlOverlapRow) {
    const s = new Set(this.expanded());
    if (s.has(r.uuid)) s.delete(r.uuid);
    else s.add(r.uuid);
    this.expanded.set(s);
  }

  label(k: string) {
    return KIND_LABEL[k as OverlapKind] || k;
  }

  /** Same land claimed by another work in the same financial year is the strongest double-claim signal. */
  sameYearClash(r: KmlOverlapRow) {
    return r.with.some((w) => !w.sameWork && w.sameYear);
  }

  private syncUrl() {
    const qp: Record<string, string | null> = {
      stateId: this.stateId(), divId: this.divId(), finYear: this.finYear(), otherWorks: this.otherWorks() ? null : 'false',
      activity: this.activity(), kind: this.kind(),
    };
    this.router.navigate([], { relativeTo: this.route, queryParams: qp, replaceUrl: true });
  }

  async export(kind: 'excel' | 'pdf') {
    const r = this.rows();
    const s = this.summary();
    try {
      if (r && this.activity() !== null) {
        const rows = this.filtered().flatMap((x) => x.with.map((w) => ({
          kml: x.name, workCode: x.workCode, finYear: x.finYear, state: x.stateName, division: x.divisionName, activity: x.activityName,
          areaHa: x.areaHa, otherKml: w.name, otherWork: w.workCode, otherFy: w.finYear, otherActivity: w.activityName,
          kind: this.label(w.kind), overlapHa: w.overlapHa, pctThis: w.pctOfThis, pctOther: w.pctOfOther,
          sameYear: w.sameYear ? 'Yes' : 'No',
        })));
        await this.doExport(kind, {
          title: 'KML overlaps' + (this.activity() ? ' - ' + this.activity() : ''),
          columns: [
            { key: 'kml', label: 'KML' }, { key: 'workCode', label: 'Work code' }, { key: 'finYear', label: 'FY' }, { key: 'state', label: 'State' },
            { key: 'division', label: 'Division' }, { key: 'activity', label: 'Activity' }, { key: 'areaHa', label: 'KML area (ha)' },
            { key: 'otherKml', label: 'Overlapping KML' }, { key: 'otherWork', label: 'Other work' }, { key: 'otherFy', label: 'Other FY' },
            { key: 'otherActivity', label: 'Other activity' }, { key: 'kind', label: 'Overlap' }, { key: 'overlapHa', label: 'Common area (ha)' },
            { key: 'pctThis', label: '% of this KML' }, { key: 'pctOther', label: '% of other KML' }, { key: 'sameYear', label: 'Same FY' },
          ],
          rows,
          pivot: { rows: ['division'], cols: ['kind'], values: [{ key: 'workCode', fn: 'count' as const }] },
        });
      } else if (s) {
        await this.doExport(kind, {
          title: 'KML overlaps by activity',
          columns: [
            { key: 'activity', label: 'Activity' }, { key: 'kmls', label: 'KMLs' }, { key: 'overlapping', label: 'Overlapping' },
            { key: 'overlappingPct', label: '% overlapping' }, { key: 'sameBoundary', label: 'Same boundary' }, { key: 'partial', label: 'Partial' },
            { key: 'containsOrWithin', label: 'Contains / within' }, { key: 'pairs', label: 'Overlap pairs' }, { key: 'overlapHa', label: 'Common area (ha)' },
          ],
          rows: s.activities.map((a) => ({ ...a })),
        });
      }
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  private doExport(kind: 'excel' | 'pdf', t: Parameters<ExportImportService['excel']>[0]) {
    return kind === 'excel' ? this.exporter.excel(t) : this.exporter.pdf(t);
  }

  print() {
    window.print();
  }
}
