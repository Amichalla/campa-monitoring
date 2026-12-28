import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { DecimalPipe, DatePipe } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { ApiService } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { DialogService } from '../../../core/services/dialog.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { CampaWork, Inspection, User, WorkActivityForm } from '../../../core/models/models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { WorkActivitiesComponent } from '../../../shared/components/work-activities/work-activities.component';

interface FacetOpt { value: string; count: number }
interface Facets {
  states: { id: number; name: string; works: number }[];
  divisions: { id: number; name: string; works?: number }[];
  finYears: FacetOpt[];
  mainNames: FacetOpt[];
  majorheads: FacetOpt[];
  workTypes: FacetOpt[];
  weights: Record<string, number>;
}
interface SyncStatus {
  running: boolean; stateId?: number; stateName?: string; finYear?: string; processed: number; created: number; updated: number;
  source?: string; message?: string; startedAt?: string; finishedAt?: string;
}
interface PageResult { items: CampaWork[]; total: number; page: number; size: number; totals: { works: number; fundNational: number; utilisedFund: number; inspected: number } }
interface RandomResult {
  seed: number; candidates: number; poolSize: number;
  assignments: { inspectionId: number; code: string; workCode: string; majorhead: string; division: string; inspectorName: string; weight: number }[];
  perPerson: { userId: number; name: string; role: string; works: number; weight: number; weightagePct: number; openLoad: number }[];
}

@Component({
  selector: 'app-works',
  imports: [FormsModule, DecimalPipe, DatePipe, RouterLink, IconComponent, WorkActivitiesComponent],
  templateUrl: './works.component.html',
  styleUrl: './works.component.scss',
})
export class WorksComponent implements OnInit, OnDestroy {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private toast = inject(ToastService);
  private dialog = inject(DialogService);
  private router = inject(Router);
  private route = inject(ActivatedRoute);

  facets = signal<Facets | null>(null);
  page = signal<PageResult | null>(null);
  sync$ = signal<SyncStatus | null>(null);
  pool = signal<User[]>([]);
  picked = signal<Set<number>>(new Set());
  open = signal<number | null>(null);
  busy = signal(false);
  showRandom = signal(false);
  result = signal<RandomResult | null>(null);
  size = 25;
  syncState = 34;
  syncFy = '2025-2026';
  fyOptions = ['2025-2026', '2024-2025', '2023-2024', '2022-2023', '2021-2022', '2020-2021', '2019-2020', '2018-2019'];
  f: any = { stateId: null, divId: null, finYear: '', mainName: '', majorheadName: '', workType: '', inspected: '', q: '' };
  rnd: any = { count: 5, stratify: true, dueDate: this.inDays(14), seed: null };
  assignTo: number | null = null;
  assignDue = this.inDays(14);
  private timer: any;

  canSync = computed(() => this.auth.has('NATIONAL_ADMIN', 'FACILITATOR'));
  // Workflow: National builds forms; the facilitator assigns (incl. random draw) to team leads / ground workers;
  // a team lead assigns to own ground workers or takes an activity; State/UT and DFO only see reports.
  canAssign = computed(() => this.auth.has('FACILITATOR', 'TEAM_LEAD'));
  canRandom = computed(() => this.auth.has('FACILITATOR'));
  canSelf = computed(() => this.auth.has('TEAM_LEAD'));
  canInspect = computed(() => this.canAssign());
  activityForms = signal<WorkActivityForm[] | null>(null);
  opening = signal<number | null>(null);
  syncedStates = computed(() => (this.facets()?.states || []).filter((s) => s.works > 0));
  pages = computed(() => Math.max(1, Math.ceil((this.page()?.total || 0) / (this.page()?.size || 25))));
  filterLabel = computed(() => {
    this.page();
    const st = this.syncedStates().find((s) => s.id === this.f.stateId)?.name;
    const dv = this.facets()?.divisions.find((d) => d.id === this.f.divId)?.name;
    return [st, dv, this.f.finYear, this.f.majorheadName, this.f.workType].filter(Boolean).join(' · ') || 'all works';
  });

  async ngOnInit() {
    const qm = this.route.snapshot.queryParamMap;
    const q = qm.get('q');
    if (q) this.f.q = q;
    if (qm.get('stateId')) this.f.stateId = Number(qm.get('stateId'));
    if (qm.get('divId')) this.f.divId = Number(qm.get('divId'));
    if (qm.get('finYear')) this.f.finYear = qm.get('finYear');
    if (qm.get('mainName')) this.f.mainName = qm.get('mainName');
    const facets = await this.api.get<Facets>('/api/campa-works/facets');
    const synced = facets.states.filter((s) => s.works > 0);
    if (synced.length === 1 && !this.f.stateId) this.f.stateId = synced[0].id;
    const narrowed = this.f.stateId || this.f.divId || this.f.finYear || this.f.mainName;
    this.facets.set(narrowed ? await this.api.get<Facets>('/api/campa-works/facets', this.facetParams()) : facets);
    if (this.canAssign()) {
      const pool = await this.api.get<User[]>('/api/campa-works/pool');
      this.pool.set(pool);
      this.picked.set(new Set(pool.map((u) => u.id)));
      if (!this.canSelf() && pool.length) this.assignTo = pool[0].id;
    }
    await this.reload();
    const only = this.page()?.items;
    if (q && only?.length === 1) this.toggle(only[0].workId);
    const s = await this.api.get<SyncStatus>('/api/campa-works/sync');
    this.sync$.set(s);
    if (s.running) this.poll();
  }

  ngOnDestroy() {
    clearTimeout(this.timer);
  }

  private inDays(n: number) {
    return new Date(Date.now() + n * 864e5).toISOString().slice(0, 10);
  }

  private params(extra: Record<string, any> = {}) {
    return { ...this.f, onlyAvailable: false, ...extra };
  }

  async stateChanged() {
    this.f.divId = null;
    await this.refine();
  }

  private facetParams() {
    const { stateId, divId, finYear, mainName, majorheadName, workType, inspected } = this.f;
    return { stateId, divId, finYear, mainName, majorheadName, workType, inspected };
  }

  /**
   * Cascading filters: after any filter change the option lists are re-fetched so each one only offers values that
   * exist under the other selections; a selection that no longer exists is cleared.
   */
  async refine() {
    try {
      let fc = await this.api.get<Facets>('/api/campa-works/facets', this.facetParams());
      const has = (list: FacetOpt[], v: string) => list.some((o) => o.value === v);
      let pruned = false;
      if (this.f.divId != null && !fc.divisions.some((d) => d.id === this.f.divId)) { this.f.divId = null; pruned = true; }
      if (this.f.finYear && !has(fc.finYears, this.f.finYear)) { this.f.finYear = ''; pruned = true; }
      if (this.f.mainName && !has(fc.mainNames, this.f.mainName)) { this.f.mainName = ''; pruned = true; }
      if (this.f.majorheadName && !has(fc.majorheads, this.f.majorheadName)) { this.f.majorheadName = ''; pruned = true; }
      if (this.f.workType && !has(fc.workTypes, this.f.workType)) { this.f.workType = ''; pruned = true; }
      if (pruned) fc = await this.api.get<Facets>('/api/campa-works/facets', this.facetParams());
      this.facets.set(fc);
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
    await this.reload();
  }

  activeFilters() {
    const f = this.f;
    return [f.divId, f.finYear, f.mainName, f.majorheadName, f.workType, f.inspected, f.q].filter((v) => v != null && v !== '').length;
  }

  clearFilters() {
    this.f = { ...this.f, divId: null, finYear: '', mainName: '', majorheadName: '', workType: '', inspected: '', q: '' };
    void this.refine();
  }

  reload() {
    return this.go(0);
  }

  async go(page: number) {
    try {
      this.page.set(await this.api.get<PageResult>('/api/campa-works', this.params({ page, size: this.size })));
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async sync() {
    try {
      this.sync$.set(await this.api.post<SyncStatus>('/api/campa-works/sync', {}, { stateId: this.syncState, finYear: this.syncFy }));
      this.poll();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  private poll() {
    clearTimeout(this.timer);
    this.timer = setTimeout(async () => {
      const s = await this.api.get<SyncStatus>('/api/campa-works/sync');
      this.sync$.set(s);
      if (s.running) return this.poll();
      if (s.source === 'LIVE') this.toast.ok(s.message || 'Sync complete');
      else this.toast.show(s.message || 'Sync finished');
      this.f.stateId = s.stateId ?? this.f.stateId;
      await this.stateChanged();
    }, 2500);
  }

  async toggle(workId: number) {
    const next = this.open() === workId ? null : workId;
    this.open.set(next);
    this.activityForms.set(null);
    if (next == null) return;
    try {
      const list = await this.api.get<WorkActivityForm[]>(`/api/campa-works/${next}/activity-forms`);
      if (this.open() === next) this.activityForms.set(list);
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  /**
   * Starts (or assigns) the inspection of one APO activity, e.g. "Watch and Ward". The form is the one built for that
   * activity - never chosen by the user - and each activity is inspected only once.
   */
  async openActivity(workId: number, seq: number) {
    this.opening.set(seq);
    try {
      const assigneeId = this.canAssign() ? this.assignTo : null;
      const r = await this.api.post<{ inspectionId: number; inspector: string }>(`/api/campa-works/${workId}/activities/${seq}/form`,
        { assigneeId, dueDate: assigneeId ? this.assignDue || null : null });
      if (assigneeId) {
        this.toast.ok(`Activity #${seq} assigned to ${r.inspector}`);
        await this.reloadForms(workId);
      } else this.router.navigate(['/inspections', r.inspectionId]);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.opening.set(null);
    }
  }

  /** Activities of the open work that nobody is inspecting yet (a work without APO activities counts as one). */
  pendingCount(w: CampaWork) {
    if (!w.activities.length) return w.inspectionCount ? 0 : 1;
    const forms = this.open() === w.workId ? this.activityForms() : null;
    return forms ? forms.filter((f) => !f.inspectionId && f.hasForm).length : 0;
  }

  /** Activities of the open work that cannot be inspected yet because National has not built their form. */
  missingForms() {
    return (this.activityForms() || []).filter((f) => !f.inspectionId && !f.hasForm).length;
  }

  private async reloadForms(workId: number) {
    const list = await this.api.get<WorkActivityForm[]>(`/api/campa-works/${workId}/activity-forms`);
    if (this.open() === workId) this.activityForms.set(list);
  }
  togglePool(id: number) {
    const s = new Set(this.picked());
    s.has(id) ? s.delete(id) : s.add(id);
    this.picked.set(s);
  }

  async runRandom() {
    if (!(await this.dialog.confirm({ title: 'Random assignment', message: `Randomly draw ${this.rnd.count} work(s) from "${this.filterLabel()}" and assign them to ${this.picked().size} people?`, okText: 'Assign' }))) return;
    this.busy.set(true);
    try {
      const filter = { ...this.f, onlyAvailable: true, inspected: null };
      const r = await this.api.post<RandomResult>('/api/campa-works/random-assign', {
        filter, count: this.rnd.count, stratify: this.rnd.stratify, dueDate: this.rnd.dueDate || null,
        seed: this.rnd.seed || null, assigneeIds: [...this.picked()], includeInspected: false,
      });
      this.result.set(r);
      this.toast.ok(`${r.assignments.length} inspections assigned · inspectors notified`);
      await this.go(this.page()?.page || 0);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  /** Creates one inspection per not-yet-inspected activity of the work, all for the chosen inspector. */
  async assignAll(w: CampaWork, assigneeId: number | null = this.assignTo) {
    const n = this.pendingCount(w);
    const who = assigneeId ? this.pool().find((u) => u.id === assigneeId)?.fullName ?? 'the inspector' : 'yourself';
    if (!(await this.dialog.confirm({ title: 'Assign activities', message: `Create ${n} activity inspection(s) on ${w.workCode} for ${who}? Each activity gets the form built for it.`, okText: 'Assign' }))) return;
    this.busy.set(true);
    try {
      const r = await this.api.post<{ created: number; inspectionIds: number[] }>(`/api/campa-works/${w.workId}/activities/assign`,
        { assigneeId, dueDate: this.assignDue || null });
      this.toast.ok(`${r.created} activity inspection(s) created for ${who}`);
      await Promise.all([this.reloadForms(w.workId), this.go(this.page()?.page || 0)]);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async assignRandom(w: CampaWork) {
    const p = this.pool().filter((u) => this.picked().has(u.id));
    const list = p.length ? p : this.pool();
    const u = list[Math.floor(Math.random() * list.length)];
    if (u) await this.assignAll(w, u.id);
  }
  private rows() {
    const out: Record<string, any>[] = [];
    for (const w of this.page()?.items || []) {
      const acts = w.activities.length ? w.activities : [null];
      acts.forEach((a, i) => out.push({
        workCode: w.workCode, finYear: w.finYear, division: w.divisionName, head: w.mainName, majorhead: w.majorheadName, workType: w.workTypeName,
        unit: w.unitHeading, sno: i + 1, activity: a?.name ?? '', description: a?.description ?? '', proposed: a?.quantity ?? null,
        approved: a?.approvedPhysical ?? null, carriedOut: a?.carriedOut ?? (w.activities.length === 1 ? w.carriedOut : null) ?? null,
        proposedAmount: a?.costing ?? null, nationalApproved: a?.fundNational ?? null, utilised: a?.utilisedFund ?? null,
        inspection: w.inspectionStatus ?? 'Not inspected',
      }));
    }
    return out;
  }

  private exportBody() {
    if (this.auth.isTpme()) {
      const cols = [['workCode', 'Work ID'], ['finYear', 'FY'], ['division', 'Division'], ['majorhead', 'Major head'], ['workType', 'Work type'], ['sno', 'S.No'],
        ['activity', 'Activity Name'], ['description', 'Description'], ['approved', 'Physical Target'], ['unit', 'Unit'], ['inspection', 'Inspection']]
        .map(([key, label]) => ({ key, label }));
      return {
        title: 'CAMPA APO works - ' + this.filterLabel(), columns: cols, rows: this.rows().map((r) => ({ ...r, approved: r['approved'] ?? r['proposed'] })), landscape: true,
        pivot: { rows: ['division'], cols: ['majorhead'], values: [{ key: 'approved', fn: 'sum' as const }] },
      };
    }
    const cols = [['workCode', 'Work ID'], ['finYear', 'FY'], ['division', 'Division'], ['majorhead', 'Major head'], ['workType', 'Work type'], ['sno', 'S.No'],
      ['activity', 'Activity Name'], ['description', 'Description'], ['proposed', 'Proposed Physical'], ['approved', 'National Approved Physical'],
      ['carriedOut', 'Activity Carried out Physical'], ['unit', 'Unit'], ['proposedAmount', 'Proposed Amount'], ['nationalApproved', 'Approved By National CAMPA'],
      ['utilised', 'Fund Utilised By State'], ['inspection', 'Inspection']].map(([key, label]) => ({ key, label }));
    return {
      title: 'CAMPA APO works - ' + this.filterLabel(), columns: cols, rows: this.rows(), landscape: true,
      pivot: { rows: ['division'], cols: ['majorhead'], values: [{ key: 'nationalApproved', fn: 'sum' }, { key: 'utilised', fn: 'sum' }] },
    };
  }

  xlsx() {
    this.api.download('/api/export/xlsx', 'campa-apo-works.xlsx', this.exportBody()).catch((e) => this.toast.err(errorMessage(e)));
  }

  pdf() {
    const b = this.exportBody();
    b.columns = b.columns.filter((c) => !['description', 'workType', 'unit'].includes(c.key));
    this.api.download('/api/export/pdf', 'campa-apo-works.pdf', b).catch((e) => this.toast.err(errorMessage(e)));
  }
}
