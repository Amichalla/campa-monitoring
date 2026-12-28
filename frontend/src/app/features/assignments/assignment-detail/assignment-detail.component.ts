import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AssignmentApi } from '../../../core/services/http/assignment.api';
import { AuthService } from '../../../core/services/auth.service';
import { DialogService } from '../../../core/services/dialog.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { ActionResult, Assignment, AuditEntry, auditActionLabel } from '../../../core/models/assignment.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { UiInputComponent, UiModalComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent, UiTextareaComponent } from '../../../shared/ui';
import { AssignmentFormComponent } from '../assignment-form/assignment-form.component';
import { showCredentials } from '../assignment-list/assignment-list.component';

type Action = 'allocate' | 'activate' | 'disable' | 'restore' | 'replace' | 'extend' | 'close' | 'edit';

/** One State/UT contract: details, the activation decision, access management, extension, closure and its audit trail. */
@Component({
  selector: 'app-assignment-detail',
  imports: [
    DatePipe, DecimalPipe, FormsModule, RouterLink, IconComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent, UiModalComponent,
    UiInputComponent, UiTextareaComponent, AssignmentFormComponent,
  ],
  templateUrl: './assignment-detail.component.html',
  styleUrl: './assignment-detail.component.scss',
})
export class AssignmentDetailComponent implements OnInit {
  readonly id = input.required<string>();
  private api = inject(AssignmentApi);
  private dialog = inject(DialogService);
  private toast = inject(ToastService);
  auth = inject(AuthService);

  a = signal<Assignment | null>(null);
  history = signal<AuditEntry[]>([]);
  error = signal('');
  busy = signal(false);
  action = signal<Action | null>(null);
  actionLabel = auditActionLabel;

  /** Inputs of the action dialogs. */
  pkg = { p1: false, p2: false, cycle: '' };
  /** Packages already held by another open contract of this State/UT (one package = one Monitoring Entity). */
  taken = signal<Record<number, string>>({});
  activateYes = true;
  remarks = '';
  mode: 'SUSPEND' | 'DISABLE' = 'SUSPEND';
  reason = '';
  effectiveDate = '';
  approvalReference = '';
  endDate = '';
  fac = { fullName: '', username: '', email: '', mobile: '', designation: 'Portal Facilitator' };

  isState = computed(() => this.auth.role() === 'STATE_REVIEWER');
  can = computed(() => {
    const a = this.a();
    const s = a?.status;
    const st = this.isState() && !!a;
    return {
      edit: st && s === 'DRAFT',
      allocate: st && (s === 'DRAFT' || s === 'ACTIVE'),
      submit: st && s === 'DRAFT' && !a!.submittedAt && a!.packageNos.length > 0,
      activate: st && s === 'DRAFT',
      disable: st && (s === 'ACTIVE' || s === 'SUSPENDED'),
      restore: st && (s === 'SUSPENDED' || s === 'DISABLED') && !a!.statusReason?.startsWith('[National Authority]'),
      replace: st && s !== 'CLOSED',
      extend: st && s !== 'CLOSED',
      close: st && s !== 'CLOSED' && s !== 'DRAFT',
    };
  });

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    try {
      const id = +this.id();
      const [a, h] = await Promise.all([this.api.get(id), this.api.history(id).catch(() => [] as AuditEntry[])]);
      this.a.set(a);
      this.history.set(h);
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  open(kind: Action) {
    const a = this.a()!;
    this.remarks = '';
    this.reason = '';
    this.effectiveDate = new Date().toISOString().slice(0, 10);
    this.approvalReference = '';
    this.activateYes = true;
    this.mode = a.status === 'SUSPENDED' ? 'DISABLE' : 'SUSPEND';
    this.pkg = { p1: a.packageNos.includes(1), p2: a.packageNos.includes(2), cycle: a.cycle ?? '' };
    this.endDate = '';
    this.fac = { fullName: '', username: '', email: '', mobile: '', designation: 'Portal Facilitator' };
    this.action.set(kind);
    if (kind === 'allocate') this.loadTaken(a);
  }

  private async loadTaken(a: Assignment) {
    this.taken.set({});
    try {
      const open = ['DRAFT', 'ACTIVE', 'SUSPENDED'];
      const out: Record<number, string> = {};
      for (const o of await this.api.list()) {
        if (o.id === a.id || o.stateName !== a.stateName || !open.includes(o.status)) continue;
        if (o.cycle && a.cycle && o.cycle !== a.cycle) continue;
        for (const p of o.packageNos) out[p] = `${o.entityName} - facilitator ${o.facilitator?.fullName || o.reference}`;
      }
      this.taken.set(out);
    } catch {
      // Best effort hint only; the server still rejects a package held by another entity.
    }
  }

  reasonOk = () => this.reason.trim().length >= 5;

  async submit() {
    await this.run(async () => {
      this.a.set(await this.api.submit(this.a()!.id));
      this.toast.ok('Package allocation submitted for activation');
    });
  }

  async apply() {
    const a = this.a()!;
    const kind = this.action();
    await this.run(async () => {
      let r: ActionResult | null = null;
      switch (kind) {
        case 'allocate': {
          const nos = [this.pkg.p1 ? 1 : 0, this.pkg.p2 ? 2 : 0].filter(Boolean);
          if (!nos.length) throw new Error('Select Package 1 and/or Package 2');
          this.a.set(await this.api.allocate(a.id, nos, this.pkg.cycle || null));
          this.toast.ok('Packages allocated');
          break;
        }
        case 'activate':
          r = await this.api.activation(a.id, this.activateYes, this.remarks);
          break;
        case 'disable':
          this.a.set(await this.api.disable(a.id, this.mode, this.reason.trim(), this.effectiveDate));
          this.toast.ok(this.mode === 'SUSPEND' ? 'Access suspended' : 'Access disabled');
          break;
        case 'restore':
          this.a.set(await this.api.restore(a.id, this.reason.trim(), this.approvalReference));
          this.toast.ok('Access restored');
          break;
        case 'replace':
          r = await this.api.replaceFacilitator(a.id, this.fac, this.reason.trim());
          break;
        case 'extend':
          this.a.set(await this.api.extend(a.id, this.endDate, this.reason.trim()));
          this.toast.ok('Contract extended');
          break;
        case 'close':
          this.a.set(await this.api.close(a.id, this.remarks));
          this.toast.ok('Assignment closed');
          break;
      }
      this.action.set(null);
      if (r) {
        this.a.set(r.assignment);
        this.toast.ok(r.message || 'Done');
        await showCredentials(this.dialog, r);
      }
      this.history.set(await this.api.history(a.id).catch(() => this.history()));
    });
  }

  onEdited(r: ActionResult) {
    this.a.set(r.assignment);
    this.action.set(null);
    this.toast.ok('Contract updated');
    this.api.history(r.assignment.id).then((h) => this.history.set(h)).catch(() => undefined);
  }

  private async run(fn: () => Promise<void>) {
    this.busy.set(true);
    try {
      await fn();
    } catch (e) {
      this.toast.err(e instanceof Error && !(e as any).status ? e.message : errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
