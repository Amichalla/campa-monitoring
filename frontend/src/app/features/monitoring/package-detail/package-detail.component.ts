import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { ApiService } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { DialogService } from '../../../core/services/dialog.service';
import { ToastService } from '../../../core/services/toast.service';
import { MonitoringApi } from '../../../core/services/http/monitoring.api';
import { AssignmentApi } from '../../../core/services/http/assignment.api';
import { CandidateWork } from '../../../core/models/assignment.models';
import { ExportImportService } from '../../../core/services/export-import.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import {
  APPROVAL_DECLARATION, CompletenessDto, INITIATION_WARNING, OtpSentDto, PackageDetailDto, ReportDto, ReportType, SiteActivityDto, SiteDto,
  UNABLE_TO_VISIT_NOTE,
} from '../../../core/models/monitoring.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import {
  UiEmptyStateComponent, UiFileUploadComponent, UiInputComponent, UiModalComponent, UiPageBannerComponent, UiPanelComponent,
  UiSelectComponent, UiStatusPillComponent, UiTextareaComponent,
} from '../../../shared/ui';
import { fileSize } from '../../../shared/utils/format';

const EVENT_LABELS: Record<string, string> = {
  PACKAGE_SELECTED: 'Random selection executed',
  PACKAGE_VIEWED: 'Package viewed by entity',
  PACKAGE_INITIATED: 'Package initiated',
  FIELD_WORK_STARTED: 'Field monitoring started',
  OTP_SENT: 'OTP sent',
  ONLINE_SUBMITTED: 'Online data submitted',
  REPORT_UPLOADED: 'Formal report uploaded',
  REPORT_APPROVED: 'Report approved',
  REPORT_RETURNED: 'Report returned',
  PACKAGE_CLOSED: 'Package closed',
  SITE_UNABLE_TO_VISIT: 'Site declared Unable to Visit',
  SITE_FORM_OPENED: 'Site form opened',
  SITE_EVIDENCE_VALID: 'Evidence marked valid',
  SITE_EVIDENCE_OUTSIDE_BOUNDARY: 'Evidence outside boundary',
  SITE_EVIDENCE_REJECTED: 'Evidence rejected',
};

/** One State/UT package through the BRD lifecycle: initiation, field work, OTP submission, formal reports and audit trail. */
@Component({
  selector: 'app-package-detail',
  imports: [
    DatePipe, DecimalPipe, FormsModule, RouterLink, IconComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent,
    UiEmptyStateComponent, UiModalComponent, UiTextareaComponent, UiFileUploadComponent, UiInputComponent, UiSelectComponent,
  ],
  templateUrl: './package-detail.component.html',
  styleUrl: './package-detail.component.scss',
})
export class PackageDetailComponent {
  /** Route parameter (component input binding). */
  readonly id = input.required<string>();

  auth = inject(AuthService);
  private api = inject(ApiService);
  private monitoring = inject(MonitoringApi);
  private dialog = inject(DialogService);
  private toast = inject(ToastService);
  private io = inject(ExportImportService);
  private router = inject(Router);

  readonly initiationWarning = INITIATION_WARNING;
  readonly unableNote = UNABLE_TO_VISIT_NOTE;
  readonly fileSize = fileSize;
  readonly reportTypes: { type: ReportType; label: string }[] = [
    { type: 'MID_TERM', label: 'Mid-term / Half-yearly Report' },
    { type: 'FINAL', label: 'Final Report' },
  ];
  readonly siteStatuses = [
    { value: 'NOT_STARTED', label: 'Not started' },
    { value: 'DRAFT', label: 'Draft' },
    { value: 'COMPLETED', label: 'Submitted by Enumerator' },
    { value: 'UNABLE_TO_VISIT', label: 'Unable to Visit' },
    { value: 'TO_APPROVE', label: 'Waiting for my approval' },
  ];

  d = signal<PackageDetailDto | null>(null);
  error = signal('');
  busy = signal(false);
  /** Sites whose APO activity rows are expanded. */
  expanded = signal<Set<number>>(new Set());

  toggleActs(s: SiteDto) {
    const e = new Set(this.expanded());
    if (e.has(s.id)) e.delete(s.id);
    else e.add(s.id);
    this.expanded.set(e);
  }

  actsDone(s: SiteDto): number {
    return (s.activities ?? []).filter((a) => a.status === 'COMPLETED').length;
  }

  /** Submitted activity forms of this site waiting for my approval (team lead of the ground worker). */
  toApprove(s: SiteDto): SiteActivityDto[] {
    const me = this.auth.user()?.id;
    return (s.activities ?? []).filter((a) => !!a.inspectionId && me != null && a.approverId === me
      && (a.inspectionStatus === 'SUBMITTED' || a.inspectionStatus === 'VERIFIED'));
  }

  approvedCount(s: SiteDto): number {
    return (s.activities ?? []).filter((a) => a.inspectionStatus === 'APPROVED').length;
  }

  pendingApprovals = computed(() => (this.d()?.sites ?? []).reduce((n, s) => n + this.toApprove(s).length, 0));

  /** One click: approves the given submitted forms; they then show for National, CEO, State/UT and DFO. */
  async approveForms(forms: SiteActivityDto[]) {
    if (!forms.length) return;
    await this.run(async () => {
      for (const a of forms) await this.monitoring.reviewForm(a.inspectionId!, 'APPROVE');
      await this.load();
      this.toast.ok(`${forms.length} activity form${forms.length > 1 ? 's' : ''} approved - now visible to National, CEO, State/UT and DFO`);
    });
  }
  q = signal('');
  siteStatus = signal<string | null>(null);

  check = signal<CompletenessDto | null>(null);
  otpSent = signal<OtpSentDto | null>(null);
  otp = '';

  unableSite = signal<SiteDto | null>(null);
  unableReason = '';
  unableFiles = signal<{ id: number; name: string }[]>([]);
  uploading = signal(false);

  reportFile = signal<Partial<Record<ReportType, File | null>>>({});

  pkg = computed(() => this.d()?.pkg ?? null);
  actions = computed(() => new Set<string>(this.pkg()?.actions ?? []));
  pct = computed(() => {
    const p = this.pkg();
    return p && p.siteCount ? Math.round(((p.completed + p.unableToVisit) * 100) / p.siteCount) : 0;
  });
  sites = computed(() => {
    const q = this.q().trim().toLowerCase();
    return (this.d()?.sites ?? []).filter(
      (s) =>
        (!this.siteStatus() || (this.siteStatus() === 'TO_APPROVE' ? this.toApprove(s).length > 0 : s.status === this.siteStatus())) &&
        (!q || `${s.divisionName} ${s.activityName} ${s.logframeCode} ${s.workCode} ${s.workTypeName}`.toLowerCase().includes(q)),
    );
  });
  showReports = computed(() => {
    const p = this.pkg();
    if (!p) return false;
    return (this.d()?.reports.length ?? 0) > 0 || !['ASSIGNED', 'NOT_INITIATED', 'INITIATED', 'IN_PROGRESS'].includes(p.status);
  });
  reportsByType = computed(() => {
    const all = this.d()?.reports ?? [];
    return this.reportTypes.map((t) => ({ ...t, versions: all.filter((r) => r.type === t.type).sort((a, b) => b.version - a.version) }));
  });

  constructor() {
    effect(() => {
      const id = Number(this.id());
      if (id) this.load(id);
    });
  }

  async load(id = Number(this.id())) {
    this.error.set('');
    try {
      this.d.set(await this.monitoring.package(id));
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  eventLabel(action: string) {
    return EVENT_LABELS[action] ?? action.replace(/_/g, ' ').toLowerCase().replace(/^\w/, (c) => c.toUpperCase());
  }

  siteStatusText(status: string) {
    return status === 'COMPLETED' ? 'Submitted by Enumerator' : null;
  }

  mapUrl(s: SiteDto) {
    return `https://www.google.com/maps?q=${s.latitude},${s.longitude}`;
  }

  // ---- Initiation (BRD UC-PL-03)
  async initiate() {
    const ok = await this.dialog.confirm({
      title: 'Initiate monitoring package',
      message: INITIATION_WARNING,
      kind: 'warn',
      okText: 'I understand, initiate',
      cancelText: 'Cancel',
    });
    if (!ok) return;
    await this.run(async () => {
      const r = await this.monitoring.initiate(this.pkg()!.id);
      await this.load(r.id);
      this.toast.ok('Package initiated - works are distributed to your field enumerators.');
    });
  }

  unassigned = computed(() => (this.d()?.sites ?? []).filter((s) => !s.assignedToId && s.status !== 'UNABLE_TO_VISIT').length);

  async distribute() {
    await this.run(async () => {
      const r = await this.monitoring.distribute(this.pkg()!.id);
      await this.load(r.id);
      this.toast.ok('Unassigned works distributed to field enumerators.');
    });
  }

  // ---- Field work (BRD UC-PL-04 to 07)
  async openForm(s: SiteDto, siteActivityId?: number) {
    await this.run(async () => {
      const r = await this.monitoring.openForm(s.id, siteActivityId);
      this.router.navigate(['/inspections', r.inspectionId]);
    });
  }

  async flagEvidence(s: SiteDto) {
    const reason = await this.dialog.prompt(
      {
        title: 'Evidence outside boundary',
        message: 'Photos were captured outside the assigned work/site boundary. Record the reason - it is shown to the State/UT Authority.',
        kind: 'warn',
        okText: 'Save reason',
      },
      {
        label: 'Reason',
        multiline: true,
        required: true,
        value: s.evidenceReason ?? '',
        validate: (v) => (v.trim().length < 5 ? 'Enter at least 5 characters' : null),
      },
    );
    if (reason == null) return;
    await this.run(async () => {
      await this.monitoring.evidence(s.id, 'OUTSIDE_BOUNDARY', reason.trim());
      await this.load();
      this.toast.ok('Reason recorded');
    });
  }

  startUnable(s: SiteDto) {
    this.unableReason = '';
    this.unableFiles.set([]);
    this.unableSite.set(s);
  }

  async addEvidence(files: File[]) {
    this.uploading.set(true);
    try {
      for (const f of files) {
        const a = await this.api.upload(f);
        this.unableFiles.update((l) => [...l, { id: a.id, name: a.fileName ?? f.name }]);
      }
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.uploading.set(false);
    }
  }

  removeEvidence(id: number) {
    this.unableFiles.update((l) => l.filter((x) => x.id !== id));
  }

  unableValid() {
    return this.unableReason.trim().length >= 10 && this.unableFiles().length > 0;
  }

  async submitUnable() {
    const s = this.unableSite();
    if (!s || !this.unableValid()) return;
    await this.run(async () => {
      await this.monitoring.unableToVisit(s.id, this.unableReason.trim(), this.unableFiles().map((f) => f.id));
      this.unableSite.set(null);
      await this.load();
      this.toast.ok('Unable to Visit declared');
    });
  }

  // ---- Final online submission (BRD UC-PL-08)
  async checkCompleteness() {
    await this.run(async () => {
      this.otpSent.set(null);
      this.check.set(await this.monitoring.completeness(this.pkg()!.id));
    });
  }

  async sendOtp() {
    await this.run(async () => {
      const r = await this.monitoring.requestOtp(this.pkg()!.id);
      this.otpSent.set(r);
      this.otp = '';
      this.toast.ok(`OTP sent to ${r.sentTo}`);
    });
  }

  async submitOnline() {
    if (!/^\d{6}$/.test(this.otp.trim())) {
      this.toast.err('Enter the 6 digit OTP');
      return;
    }
    await this.run(async () => {
      this.d.set(await this.monitoring.submit(this.pkg()!.id, this.otp.trim()));
      this.check.set(null);
      this.otpSent.set(null);
      this.toast.ok('Online monitoring data submitted and locked.');
    });
  }

  // ---- Formal reports (BRD UC-PL-09 / 10)
  canUpload(t: ReportType) {
    return this.actions().has(t === 'MID_TERM' ? 'UPLOAD_MID_TERM' : 'UPLOAD_FINAL');
  }

  canReview(r: ReportDto, latest: boolean) {
    return latest && r.status === 'UPLOADED' && this.actions().has('REVIEW');
  }

  pickReport(t: ReportType, files: File[]) {
    this.reportFile.update((m) => ({ ...m, [t]: files[0] ?? null }));
  }

  async uploadReport(t: ReportType) {
    const f = this.reportFile()[t];
    if (!f) return;
    const ok = await this.dialog.confirm({
      title: 'Submit report to State/UT',
      message: 'The uploaded report is locked after submission and cannot be withdrawn or replaced unless the State/UT Authority returns it.',
      okText: 'Submit report',
    });
    if (!ok) return;
    await this.run(async () => {
      const a = await this.api.upload(f);
      await this.monitoring.uploadReport(this.pkg()!.id, t, a.id);
      this.reportFile.update((m) => ({ ...m, [t]: null }));
      await this.load();
      this.toast.ok('Report submitted to the State/UT Authority');
    });
  }

  async approve(r: ReportDto) {
    const ok = await this.dialog.confirm({
      title: `Approve ${r.typeLabel} v${r.version}`,
      message: APPROVAL_DECLARATION,
      kind: 'warn',
      okText: 'Confirm & approve',
    });
    if (!ok) return;
    await this.run(async () => {
      await this.monitoring.approveReport(r.id);
      await this.load();
      this.toast.ok('Report approved and shared with the National Authority');
    });
  }

  async returnReport(r: ReportDto) {
    const remarks = await this.dialog.prompt(
      {
        title: `Return ${r.typeLabel} v${r.version}`,
        message: 'The TPM&E entity will be notified to upload a revised report.',
        kind: 'danger',
        okText: 'Return report',
      },
      {
        label: 'Remarks (mandatory)',
        multiline: true,
        required: true,
        validate: (v) => (v.trim().length < 5 ? 'Enter at least 5 characters' : null),
      },
    );
    if (remarks == null) return;
    await this.run(async () => {
      await this.monitoring.returnReport(r.id, remarks.trim());
      await this.load();
      this.toast.ok('Report returned with remarks');
    });
  }

  download(r: ReportDto) {
    this.monitoring.downloadReport(r).catch((e) => this.toast.err(errorMessage(e)));
  }

  exportSites(kind: 'excel' | 'pdf') {
    const p = this.pkg()!;
    const t = {
      title: `${p.stateName} Package ${p.packageNo} ${p.cycle} sites`,
      columns: [
        { key: 'divisionName', label: 'Division' }, { key: 'logframeCode', label: 'Log frame' }, { key: 'activityName', label: 'Activity' },
        { key: 'workCode', label: 'Work' }, { key: 'stratum', label: 'Stratum' }, { key: 'latitude', label: 'Latitude' },
        { key: 'longitude', label: 'Longitude' }, { key: 'status', label: 'Status' }, { key: 'evidenceStatus', label: 'Evidence' },
        { key: 'unableReason', label: 'Unable to visit reason' },
      ],
      rows: this.sites() as unknown as Record<string, unknown>[],
      pivot: { rows: ['divisionName'], cols: ['status'], values: [{ key: 'workCode', fn: 'count' as const }] },
    };
    (kind === 'excel' ? this.io.excel(t) : this.io.pdf(t)).catch((e) => this.toast.err(errorMessage(e)));
  }

  print() {
    this.io.print();
  }

  // Stage 3: the State/UT may add monitoring sites beyond the random sample before field work starts.
  private assignments = inject(AssignmentApi);
  readonly addOpen = signal(false);
  readonly candidates = signal<CandidateWork[] | null>(null);
  readonly picked = signal<Set<number>>(new Set());
  candidateQ = '';
  readonly canAddSites = computed(() => {
    const p = this.pkg();
    return !!p && this.auth.has('STATE_REVIEWER') && (p.status === 'ASSIGNED' || p.status === 'NOT_INITIATED');
  });

  async openAddSites() {
    this.addOpen.set(true);
    this.picked.set(new Set());
    this.candidateQ = '';
    await this.searchCandidates();
  }

  async searchCandidates() {
    this.candidates.set(null);
    try {
      this.candidates.set(await this.assignments.candidateWorks(Number(this.id()), this.candidateQ.trim() || undefined));
    } catch (e) {
      this.toast.err(errorMessage(e));
      this.candidates.set([]);
    }
  }

  togglePick(workId: number) {
    const s = new Set(this.picked());
    if (s.has(workId)) s.delete(workId);
    else s.add(workId);
    this.picked.set(s);
  }

  async addSites() {
    await this.run(async () => {
      const r = await this.assignments.addSites(Number(this.id()), [...this.picked()]);
      this.toast.ok(`${r.added} site(s) added to the package`);
      this.addOpen.set(false);
      await this.load();
    });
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
