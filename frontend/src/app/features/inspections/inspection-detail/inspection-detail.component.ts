import { Component, OnDestroy, OnInit, ViewChild, computed, effect, inject, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ApiService } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { DialogService } from '../../../core/services/dialog.service';
import { OfflineSyncService } from '../../../core/offline/offline-sync.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { FormSchema, Inspection } from '../../../core/models/models';
import { DynamicFormComponent } from '../../../shared/components/dynamic-form/dynamic-form.component';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { WorkActivitiesComponent } from '../../../shared/components/work-activities/work-activities.component';
import { KmlViewerComponent } from '../../../shared/components/kml-viewer/kml-viewer.component';
import { KmlApi } from '../../../core/services/http/kml.api';
import { KmlCheck, KmlDetail, WorkKml } from '../../../core/models/kml.models';

@Component({
  selector: 'app-inspection-detail',
  imports: [IconComponent, FormsModule, DatePipe, DecimalPipe, DynamicFormComponent, WorkActivitiesComponent, KmlViewerComponent],
  templateUrl: './inspection-detail.component.html',
  styleUrl: './inspection-detail.component.scss',
})
export class InspectionDetailComponent implements OnInit, OnDestroy {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private toast = inject(ToastService);
  private dialog = inject(DialogService);
  private route = inject(ActivatedRoute);
  private router = inject(Router);
  readonly offline = inject(OfflineSyncService);
  private kmlApi = inject(KmlApi);
  @ViewChild('df') df?: DynamicFormComponent;

  /** APO KML boundaries of this work (cached on the device for the offline site check). */
  kml = signal<WorkKml | null>(null);
  kmlState = signal<'loading' | 'error' | ''>('');
  kmlSel = signal(0);
  kmlCheck = signal<KmlCheck | null>(null);
  /** This inspection's activity KMLs first, then the rest of the work's KMLs. */
  kmlDocs = computed<KmlDetail[]>(() => {
    const docs = this.kml()?.docs || [];
    const i = this.i();
    const actId = i?.workActivitySeq ? i.work?.activities?.[i.workActivitySeq - 1]?.id : null;
    if (!actId) return docs;
    const mine = (d: KmlDetail) => d.works.some((w) => w.workId === i!.work!.workId && w.activityId === actId);
    return [...docs.filter(mine), ...docs.filter((d) => !mine(d))];
  });

  /** This form has a save/submit waiting in the offline outbox. */
  queued(): 'submit' | 'answers' | null {
    const items = this.offline.items();
    return items.some((q) => q.key === `submit:${this.id}`) ? 'submit' : items.some((q) => q.key === `answers:${this.id}`) ? 'answers' : null;
  }

  constructor() {
    effect(() => {
      const s = this.offline.lastSynced();
      if (s && (s.key === `submit:${this.id}` || s.key === `answers:${this.id}`)) untracked(() => {
        localStorage.removeItem(this.key);
        void this.offline.clearDraft(this.key);
        this.dirty = false;
        void this.load();
      });
    });
  }

  i = signal<Inspection | null>(null);
  schema = signal<FormSchema | null>(null);
  busy = signal(false);
  loadError = signal('');
  printing = signal(false);
  saveState = signal('');
  /** Answers from this device (IndexedDB draft / offline outbox) that were filled into the form on open. */
  patched = signal<{ at: number; queued: boolean } | null>(null);
  answers: any = {};
  comment = '';
  compKeys = [['logframe', 'Log-frame indicators'], ['verification', 'Activity verification (ground vs APO)'], ['physical', 'Physical progress'],
    ['financial', 'Fund utilisation'], ['quality', 'Quality of work']];
  private id = 0;
  private timer: any;
  private dirty = false;

  me = computed(() => this.auth.user()?.id);
  /** TPM&E field users see only activity name, description and physical target of the APO work. */
  fieldView = computed(() => this.auth.isTpme());
  isTl = computed(() => this.i()?.teamLeadId === this.me() && this.i()?.inspectorId !== this.me());
  isFac = computed(() => this.i()?.facilitatorId === this.me());
  canEdit = computed(() => {
    const i = this.i();
    return !!i && i.inspectorId === this.me() && ['ASSIGNED', 'DRAFT', 'RETURNED'].includes(i.status);
  });
  /** Only the designated approver: team lead for a ground worker's activity, facilitator for a team lead's. */
  canReview = computed(() => {
    const i = this.i();
    return !!i && ['SUBMITTED', 'VERIFIED'].includes(i.status) && i.approverId != null && i.approverId === this.me();
  });

  private get key() {
    return `insp.draft.${this.id}`;
  }

  async ngOnInit() {
    this.id = +this.route.snapshot.paramMap.get('id')!;
    try {
      await this.load();
    } catch (e) {
      this.loadError.set(errorMessage(e));
      return;
    }
    this.timer = setInterval(() => this.autosave(), 30000);
    window.addEventListener('online', this.onOnline);
  }

  ngOnDestroy() {
    clearInterval(this.timer);
    window.removeEventListener('online', this.onOnline);
    if (this.dirty) this.saveLocal();
  }

  private onOnline = () => {
    if (this.dirty && this.canEdit()) this.save(true);
  };

  async load() {
    const i = await this.offline.cachedGet<Inspection>(`/api/inspections/${this.id}`);
    if (!this.schema()) this.schema.set(await this.offline.cachedGet<FormSchema>(`/api/inspections/${this.id}/schema`));
    let answers = { ...(i.answers || {}) };
    let patched: { at: number; queued: boolean } | null = null;
    if (i.inspectorId === this.me() && ['ASSIGNED', 'DRAFT', 'RETURNED'].includes(i.status)) {
      const serverAt = new Date(i.updatedAt).getTime() || 0;
      const queued = (await this.offline.queuedItem(`submit:${this.id}`)) ?? (await this.offline.queuedItem(`answers:${this.id}`));
      const local = [await this.offline.draft(this.key), this.readLocal()]
        .filter((d): d is { at: number; answers: any } => !!d?.answers && d.at > serverAt)
        .sort((a, b) => b.at - a.at)[0];
      // A write still waiting in the outbox is not on the server yet, so it always wins over the server copy.
      const best = queued && (!local || queued.createdAt >= local.at) ? { at: queued.createdAt, answers: queued.body as any, queued: true }
        : local ? { ...local, queued: false } : null;
      if (best) {
        answers = { ...answers, ...best.answers };
        patched = { at: best.at, queued: best.queued };
        this.dirty = !best.queued;
      }
    }
    this.answers = answers;
    this.kmlCheck.set(answers._kml_check ?? null);
    this.patched.set(patched);
    this.i.set(i);
    const workId = i.work?.workId ?? i.workId;
    // DEMO-OFF KML: uncomment to load the KML boundary for the site location check
    // if (workId && !this.kml() && this.kmlState() !== 'loading' && (i.work?.kmlCount ?? 1) > 0) void this.loadKml(workId);
    if (patched) this.saveState.set(patched.queued ? 'Filled from data waiting to sync on this device' : 'Filled from data saved on this device');
  }

  private async loadKml(workId: number) {
    this.kmlState.set('loading');
    try {
      const k = await this.kmlApi.work(workId);
      this.kml.set(k);
      const c = this.kmlCheck();
      const at = c ? this.kmlDocs().findIndex((d) => d.uuid === c.kmlUuid) : -1;
      this.kmlSel.set(Math.max(0, at));
      this.kmlState.set('');
    } catch {
      this.kmlState.set('error');
    }
  }

  retryKml() {
    const i = this.i();
    const workId = i?.work?.workId ?? i?.workId;
    if (workId) void this.loadKml(workId);
  }

  /** Inspector's GPS vs KML result is kept in the answers, so it syncs with the draft (also from the offline outbox). */
  onKmlChecked(c: KmlCheck) {
    if (!this.canEdit()) return;
    this.answers._kml_check = c;
    this.kmlCheck.set(c);
    this.changed();
    if (c.inside) this.toast.ok('You are inside the APO KML boundary. Location saved with the inspection.');
    else this.toast.show(`You are ${c.distanceM} m outside the APO KML boundary. Location saved with the inspection.`, 'info', 7000);
  }

  private readLocal(): { at: number; answers: any } | null {
    try {
      return JSON.parse(localStorage.getItem(this.key) || 'null');
    } catch {
      return null;
    }
  }

  private saveLocal() {
    localStorage.setItem(this.key, JSON.stringify({ at: Date.now(), answers: this.answers }));
    void this.offline.saveDraft(this.key, this.answers);
  }

  /** Copy of the server state after a successful write (local drafts are no longer needed). */
  private synced(i: Inspection) {
    localStorage.removeItem(this.key);
    void this.offline.clearDraft(this.key);
    this.offline.cacheSet(`/api/inspections/${this.id}`, i);
  }

  /** Drops the device copy and shows the form as saved on the server. */
  async discard() {
    if (!(await this.dialog.confirm({ title: 'Discard data saved on this device?', message: 'The form will show the last version saved on the server.', kind: 'danger', okText: 'Discard' }))) return;
    localStorage.removeItem(this.key);
    await this.offline.clearDraft(this.key);
    await this.offline.discard(`answers:${this.id}`);
    await this.offline.discard(`submit:${this.id}`);
    this.dirty = false;
    this.saveState.set('');
    await this.load();
  }

  changed() {
    this.dirty = true;
    this.saveLocal();
    this.saveState.set('Saved on this device');
  }

  private autosave() {
    if (this.dirty && navigator.onLine && this.canEdit()) this.save(true);
  }

  private title(): string {
    const i = this.i();
    return `Inspection #${this.id}${i?.workActivityName ? ' · ' + i.workActivityName : i?.activityName ? ' · ' + i.activityName : ''}`;
  }

  /** Puts the draft in the IndexedDB outbox; it is sent automatically once the device is online. */
  private async queueAnswers() {
    this.saveLocal();
    await this.offline.enqueue({ key: `answers:${this.id}`, method: 'PUT', url: `/api/inspections/${this.id}/answers`, body: this.answers, title: this.title() });
    this.saveState.set('Offline — saved on device, will sync when online');
  }

  async save(silent = false) {
    if (!navigator.onLine) {
      await this.queueAnswers();
      if (!silent) this.toast.show('You are offline. Draft saved on this device.');
      return;
    }
    this.busy.set(true);
    try {
      const i = await this.api.put<Inspection>(`/api/inspections/${this.id}/answers`, this.answers);
      this.dirty = false;
      this.synced(i);
      this.patched.set(null);
      void this.offline.discard(`answers:${this.id}`);
      this.i.set({ ...this.i()!, status: i.status, updatedAt: i.updatedAt });
      this.saveState.set('Synced ' + new Date().toLocaleTimeString());
      if (!silent) this.toast.ok('Draft saved');
    } catch (e) {
      if (e instanceof HttpErrorResponse && e.status === 0) await this.queueAnswers();
      else this.saveLocal();
      if (!silent) this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async submit() {
    const miss = this.df?.validate() || [];
    if (miss.length) {
      this.toast.err(`Please fill ${miss.length} required field(s): ${miss.slice(0, 3).join('; ')}${miss.length > 3 ? '…' : ''}`);
      return;
    }
    if (!(await this.dialog.confirm({ title: 'Submit inspection?', message: 'It will go for review. You cannot edit it afterwards unless it is returned.', kind: 'success', okText: 'Submit' }))) return;
    if (!navigator.onLine) {
      await this.queueSubmit();
      return;
    }
    this.busy.set(true);
    try {
      const i = await this.api.post<Inspection>(`/api/inspections/${this.id}/submit`, this.answers);
      this.synced(i);
      this.dirty = false;
      void this.offline.discard(`answers:${this.id}`);
      this.toast.ok(`Submitted · Score ${i.score ?? '-'} (${i.grade ?? 'n/a'})`);
      await this.load();
      window.scrollTo({ top: 0, behavior: 'smooth' });
    } catch (e) {
      if (e instanceof HttpErrorResponse && e.status === 0) await this.queueSubmit();
      else this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  /** Offline submission: answers travel with the submit call, so any queued draft save is superseded. */
  private async queueSubmit() {
    this.saveLocal();
    await this.offline.discard(`answers:${this.id}`);
    await this.offline.enqueue({ key: `submit:${this.id}`, method: 'POST', url: `/api/inspections/${this.id}/submit`, body: this.answers, title: this.title(), order: 1 });
    this.saveState.set('Queued for submission when online');
    this.toast.show('You are offline. The form is saved on this device and will be submitted automatically when you are back online.', 'info', 7000);
  }

  async review(action: 'APPROVE' | 'RETURN') {
    if (action === 'RETURN' && !this.comment.trim()) return this.toast.err('Please add a comment for the inspector');
    try {
      await this.api.post(`/api/inspections/${this.id}/review`, { action, comment: this.comment });
      this.toast.ok(action === 'APPROVE' ? 'Approved - now visible to National, CEO, State/UT and DFO' : 'Returned to inspector');
      this.comment = '';
      await this.load();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async regen() {
    this.busy.set(true);
    try {
      const i = await this.api.post<Inspection>(`/api/inspections/${this.id}/ai-summary`);
      this.i.set({ ...this.i()!, aiSummary: i.aiSummary });
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  pdf() {
    const i = this.i()!;
    this.api.download(`/api/export/inspections/${i.id}.pdf`, `${i.code}.pdf`).catch((e) => this.toast.err(errorMessage(e)));
  }

  print() {
    this.printing.set(true);
    setTimeout(() => {
      window.print();
      this.printing.set(false);
    }, 300);
  }
}
