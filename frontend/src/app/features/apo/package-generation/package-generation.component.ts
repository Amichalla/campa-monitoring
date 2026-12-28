import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApoApi } from '../../../core/services/http/apo.api';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import {
  ApoOption, ApoPackageView, GenerationAuditView, GenerationJobView, PackageActivityRow, PageView, PolicyView, SyncStatusView,
  WORK_CATEGORIES, financialYears,
} from '../../../core/models/apo.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import {
  UiInputComponent, UiModalComponent, UiOption, UiPageBannerComponent, UiPanelComponent, UiSelectComponent, UiStatusPillComponent,
} from '../../../shared/ui';

const POLL_MS = 2500;
const PAGE_SIZE = 100;

/**
 * State + reference financial year → Package 1 / Package 2. Generation runs as a database-backed background job;
 * the page polls the job, and a retried click re-uses the same Idempotency-Key so it never creates a second job.
 */
@Component({
  selector: 'app-apo-package-generation',
  imports: [FormsModule, RouterLink, DatePipe, DecimalPipe, IconComponent, UiPageBannerComponent, UiPanelComponent, UiSelectComponent, UiInputComponent, UiStatusPillComponent, UiModalComponent],
  templateUrl: './package-generation.component.html',
  styleUrl: './package-generation.component.scss',
})
export class PackageGenerationComponent implements OnInit {
  private api = inject(ApoApi);
  private toast = inject(ToastService);
  private auth = inject(AuthService);

  readonly isNational = computed(() => this.auth.has('NATIONAL_ADMIN', 'CEO'));

  readonly states = signal<ApoOption[]>([]);
  readonly stateOptions = computed<UiOption<number>[]>(() => this.states().map((s) => ({ label: s.name, value: s.id })));
  readonly fyOptions: UiOption<string>[] = financialYears().map((f) => ({ label: f, value: f }));

  readonly stateId = signal<number | null>(null);
  readonly fy = signal<string | null>(currentFy());

  readonly sync = signal<SyncStatusView | null>(null);
  readonly policy = signal<PolicyView | null>(null);
  readonly jobs = signal<GenerationJobView[]>([]);
  readonly job = signal<GenerationJobView | null>(null);
  readonly packages = signal<ApoPackageView[]>([]);
  readonly busy = signal(false);
  /** Optional monitoring % for this run; blank uses the State/UT contract percentage. */
  readonly samplePercent = signal<number | null>(null);

  readonly selected = signal<ApoPackageView | null>(null);
  readonly rows = signal<PageView<PackageActivityRow> | null>(null);
  readonly page = signal(0);
  readonly pages = computed(() => {
    const r = this.rows();
    return r ? Math.max(1, Math.ceil(r.totalElements / r.size)) : 1;
  });

  readonly audit = signal<{ job: GenerationJobView; rows: GenerationAuditView[] } | null>(null);

  /** Re-used for retries of the same (state, FY) request until the job reaches a terminal state. */
  private idempotencyKey: string | null = null;
  private timer: ReturnType<typeof setInterval> | null = null;

  readonly policyRows = computed(() => {
    const p = this.policy();
    if (!p) return [];
    return WORK_CATEGORIES.map((c) => ({
      category: c.label,
      p1: describe(p.ranges.filter((r) => r.workCategory === c.value && r.packageType === 'PACKAGE_1')),
      p2: describe(p.ranges.filter((r) => r.workCategory === c.value && r.packageType === 'PACKAGE_2')),
    }));
  });

  readonly running = computed(() => {
    const j = this.job();
    const s = this.sync();
    return (j && !terminal(j.status)) || (s?.status === 'PENDING' || s?.status === 'RUNNING');
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stopPolling());
  }

  async ngOnInit() {
    try {
      const [states, policy] = await Promise.all([this.api.states(), this.api.policy()]);
      const own = this.auth.user()?.stateName?.trim().toLowerCase();
      const visible = this.isNational() || !own ? states : states.filter((s) => s.name.toLowerCase() === own);
      this.states.set(visible);
      this.policy.set(policy);
      if (visible.length === 1) await this.onState(visible[0].id);
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async onState(id: number | null) {
    this.stateId.set(id);
    this.resetSelection();
    await this.refresh();
  }

  async onFy(fy: string | null) {
    this.fy.set(fy);
    this.resetSelection();
    await this.refresh();
  }

  private resetSelection() {
    this.idempotencyKey = null;
    this.job.set(null);
    this.selected.set(null);
    this.rows.set(null);
    this.stopPolling();
  }

  async refresh() {
    const id = this.stateId();
    if (!id) {
      this.sync.set(null);
      this.jobs.set([]);
      this.packages.set([]);
      return;
    }
    try {
      const [sync, jobs, packages] = await Promise.all([this.api.syncStatus(id), this.api.jobs(id), this.api.packages(id, this.fy())]);
      this.sync.set(sync);
      this.jobs.set(jobs);
      this.packages.set(packages);
      if (!this.job()) {
        const active = jobs.find((j) => j.referenceFinancialYear === this.fy() && !terminal(j.status));
        if (active) this.job.set(active);
      }
      if (this.running()) this.startPolling();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async requestSync() {
    const id = this.stateId();
    if (!id) return;
    this.busy.set(true);
    try {
      const r = await this.api.requestSync(id);
      this.toast.ok(r.message);
      await this.refresh();
      this.startPolling();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async generate() {
    const id = this.stateId();
    const fy = this.fy();
    if (!id || !fy) return;
    this.busy.set(true);
    this.idempotencyKey ??= newKey();
    try {
      const j = await this.api.generate(id, fy, this.idempotencyKey, this.samplePercent());
      this.job.set(j);
      this.toast.ok(j.deduplicated ? `Existing job #${j.id} for ${j.stateName} ${fy} is reused` : `Generation job #${j.id} queued`);
      if (terminal(j.status)) {
        this.idempotencyKey = null;
        await this.refresh();
      } else {
        this.startPolling();
      }
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  private startPolling() {
    if (this.timer) return;
    this.timer = setInterval(() => this.poll(), POLL_MS);
  }

  private stopPolling() {
    if (this.timer) clearInterval(this.timer);
    this.timer = null;
  }

  private async poll() {
    const id = this.stateId();
    if (!id) return this.stopPolling();
    try {
      const j = this.job();
      if (j && !terminal(j.status)) {
        const next = await this.api.job(j.id);
        this.job.set(next);
        if (terminal(next.status)) {
          this.idempotencyKey = null;
          if (next.status === 'COMPLETED') this.toast.ok(`Packages ready: ${next.package1Count} in Package 1, ${next.package2Count} in Package 2`);
          else this.toast.err(`Generation failed: ${next.error ?? 'unknown error'}`);
          const [jobs, packages] = await Promise.all([this.api.jobs(id), this.api.packages(id, this.fy())]);
          this.jobs.set(jobs);
          this.packages.set(packages);
        }
      }
      this.sync.set(await this.api.syncStatus(id));
      if (!this.running()) this.stopPolling();
    } catch (e) {
      this.stopPolling();
      this.toast.err(errorMessage(e));
    }
  }

  async openPackage(p: ApoPackageView, page = 0) {
    this.selected.set(p);
    this.page.set(page);
    try {
      this.rows.set(await this.api.packageActivities(p.id, page, PAGE_SIZE));
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async showAudit(j: GenerationJobView) {
    try {
      this.audit.set({ job: j, rows: await this.api.jobAudit(j.id) });
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async viewJob(j: GenerationJobView) {
    this.job.set(j);
    if (j.referenceFinancialYear !== this.fy()) {
      this.fy.set(j.referenceFinancialYear);
      this.selected.set(null);
      this.rows.set(null);
      const id = this.stateId();
      if (id) this.packages.set(await this.api.packages(id, j.referenceFinancialYear));
    }
    if (!terminal(j.status)) this.startPolling();
  }

  phaseLabel(phase: string | null | undefined) {
    return (phase ?? '').toLowerCase().replace(/_/g, ' ');
  }

  categoryLabel(w: string) {
    return WORK_CATEGORIES.find((c) => c.value === w)?.label ?? w;
  }
}

function terminal(s: string | null | undefined) {
  return s === 'COMPLETED' || s === 'FAILED';
}

function describe(ranges: { ageFrom: number; ageTo?: number | null }[]): string {
  if (!ranges.length) return '-';
  return ranges
    .map((r) => (r.ageTo == null ? `≥ ${r.ageFrom}` : r.ageFrom === r.ageTo ? `${r.ageFrom}` : `${r.ageFrom}–${r.ageTo}`))
    .join(', ');
}

function currentFy(now = new Date()): string {
  const y = now.getMonth() >= 3 ? now.getFullYear() : now.getFullYear() - 1;
  return `${y}-${y + 1}`;
}

function newKey(): string {
  return typeof crypto !== 'undefined' && 'randomUUID' in crypto
    ? crypto.randomUUID()
    : `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`;
}
