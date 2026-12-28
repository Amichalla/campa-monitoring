import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { AssignmentApi } from '../../../core/services/http/assignment.api';
import { ApiService } from '../../../core/services/api.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { ActionResult, Assignment, AssignmentOptions, AssignmentRequest, defaultEndDate } from '../../../core/models/assignment.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { UiFileUploadComponent, UiInputComponent, UiSelectComponent, UiTextareaComponent } from '../../../shared/ui';

export interface ContractForm {
  entityId: number | null;
  stateId: number | null;
  contactPerson: string;
  contactEmail: string;
  contactMobile: string;
  contactAddress: string;
  workOrderNo: string;
  workOrderDate: string;
  workOrderFileId: number | null;
  contractNo: string;
  contractDate: string;
  contractFileId: number | null;
  contractValue: number | null;
  startDate: string;
  endDate: string;
  monitoringPercent: number;
  cycle: string;
  remarks: string;
  fullName: string;
  username: string;
  email: string;
  mobile: string;
  designation: string;
}

export const emptyContract = (minPercent = 50): ContractForm => ({
  entityId: null, stateId: null, contactPerson: '', contactEmail: '', contactMobile: '', contactAddress: '', workOrderNo: '', workOrderDate: '',
  workOrderFileId: null, contractNo: '', contractDate: '', contractFileId: null, contractValue: null, startDate: '', endDate: '',
  monitoringPercent: minPercent, cycle: '', remarks: '', fullName: '', username: '', email: '', mobile: '', designation: 'Portal Facilitator',
});

const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

/** Validation of the State/UT contract form (Stage 2). The facilitator login is only required for new contracts. */
export function contractFormError(f: ContractForm, minPercent: number, isNew: boolean): string | null {
  if (!f.entityId) return 'Select the Monitoring Entity';
  if (!f.workOrderNo.trim() || !f.workOrderDate) return 'Enter the work order number and date';
  if (!f.contractNo.trim() || !f.contractDate) return 'Enter the contract number and date';
  if (!f.startDate) return 'Enter the contract start date';
  if (f.endDate && f.endDate < f.startDate) return 'End date cannot be before the start date';
  if (!f.monitoringPercent || f.monitoringPercent < minPercent || f.monitoringPercent > 100)
    return `Monitoring percentage must be between ${minPercent}% and 100%`;
  if (f.contactEmail && !EMAIL.test(f.contactEmail)) return 'Enter a valid contact email';
  if (isNew) {
    if (!f.fullName.trim()) return 'Enter the Portal Facilitator name';
    if (!/^[a-zA-Z0-9._-]{4,40}$/.test(f.username)) return 'Login ID: 4-40 letters, digits, dot, dash or underscore';
    if (!EMAIL.test(f.email)) return 'Enter the Portal Facilitator email (login details are sent there)';
    if (f.mobile.replace(/\D/g, '').length < 10) return 'Enter the Portal Facilitator 10-digit mobile number';
  }
  return null;
}

export function toRequest(f: ContractForm, stateName: string | null, isNew: boolean): AssignmentRequest {
  return {
    entityId: f.entityId!, stateId: f.stateId, stateName, contactPerson: f.contactPerson, contactEmail: f.contactEmail,
    contactMobile: f.contactMobile, contactAddress: f.contactAddress, workOrderNo: f.workOrderNo.trim(), workOrderDate: f.workOrderDate,
    workOrderFileId: f.workOrderFileId, contractNo: f.contractNo.trim(), contractDate: f.contractDate, contractFileId: f.contractFileId,
    contractValue: f.contractValue, startDate: f.startDate, endDate: f.endDate || null, monitoringPercent: f.monitoringPercent,
    cycle: f.cycle || null, remarks: f.remarks,
    facilitator: isNew ? { fullName: f.fullName.trim(), username: f.username.trim(), email: f.email.trim(), mobile: f.mobile.trim(), designation: f.designation } : null,
  };
}

/** Stage 2 (State/UT Authority): contract with a Monitoring Entity and the Portal Facilitator login. */
@Component({
  selector: 'app-assignment-form',
  imports: [FormsModule, IconComponent, UiInputComponent, UiSelectComponent, UiTextareaComponent, UiFileUploadComponent],
  templateUrl: './assignment-form.component.html',
  styleUrl: './assignment-form.component.scss',
})
export class AssignmentFormComponent implements OnInit {
  private api = inject(AssignmentApi);
  private files = inject(ApiService);
  private toast = inject(ToastService);

  readonly existing = input<Assignment | null>(null);
  readonly saved = output<ActionResult>();
  readonly cancelled = output<void>();

  opts = signal<AssignmentOptions | null>(null);
  busy = signal(false);
  fileNames = signal<Record<string, string>>({});
  form: ContractForm = emptyContract();

  minPercent = computed(() => this.opts()?.minMonitoringPercent ?? 50);
  tenure = computed(() => this.opts()?.tenureYears ?? 3);
  entityOptions = computed(() => (this.opts()?.entities ?? []).map((e) => ({ value: e.id, label: e.name, hint: e.entityType })));
  stateOptions = computed(() => (this.opts()?.states ?? []).map((s) => ({ value: s.id, label: s.name })));
  isNew = () => !this.existing();
  formError = () => contractFormError(this.form, this.minPercent(), this.isNew());

  async ngOnInit() {
    const a = this.existing();
    if (a) {
      this.form = {
        ...emptyContract(), entityId: a.entityId, stateId: a.stateId ?? null, contactPerson: a.contactPerson ?? '', contactEmail: a.contactEmail ?? '',
        contactMobile: a.contactMobile ?? '', contactAddress: a.contactAddress ?? '', workOrderNo: a.workOrderNo, workOrderDate: a.workOrderDate,
        workOrderFileId: a.workOrderFileId ?? null, contractNo: a.contractNo, contractDate: a.contractDate, contractFileId: a.contractFileId ?? null,
        contractValue: a.contractValue ?? null, startDate: a.startDate, endDate: a.endDate, monitoringPercent: a.monitoringPercent, cycle: a.cycle ?? '',
        remarks: a.remarks ?? '',
      };
    }
    try {
      const o = await this.api.options();
      this.opts.set(o);
      if (!a) {
        this.form.monitoringPercent = o.minMonitoringPercent;
        if (o.states.length === 1) this.form.stateId = o.states[0].id;
      }
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  /** Pre-fills the contact details from the Monitoring Entity master. */
  onEntity(id: number | null) {
    this.form.entityId = id;
    const e = this.opts()?.entities.find((x) => x.id === id);
    if (!e) return;
    this.form.contactPerson ||= e.contactPerson ?? '';
    this.form.contactEmail ||= e.email ?? '';
    this.form.contactMobile ||= e.mobile ?? '';
    this.form.contactAddress ||= e.address ?? '';
  }

  /** The contract tenure defaults to 3 years from the start date. */
  onStart(v: string) {
    const prevDefault = defaultEndDate(this.form.startDate, this.tenure());
    this.form.startDate = v;
    if (!this.form.endDate || this.form.endDate === prevDefault) this.form.endDate = defaultEndDate(v, this.tenure());
  }

  async upload(kind: 'workOrderFileId' | 'contractFileId', list: File[]) {
    this.busy.set(true);
    try {
      const a = await this.files.upload(list[0]);
      this.form[kind] = a.id;
      this.fileNames.update((m) => ({ ...m, [kind]: a.fileName || list[0].name }));
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async save() {
    const err = this.formError();
    if (err) return this.toast.err(err);
    const stateName = this.stateOptions().find((s) => s.value === this.form.stateId)?.label ?? null;
    const body = toRequest(this.form, stateName, this.isNew());
    this.busy.set(true);
    try {
      const a = this.existing();
      const r: ActionResult = a ? { assignment: await this.api.update(a.id, body), emailDelivered: false } : await this.api.create(body);
      this.saved.emit(r);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
