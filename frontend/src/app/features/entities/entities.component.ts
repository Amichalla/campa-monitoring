import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AssignmentApi } from '../../core/services/http/assignment.api';
import { ApiService } from '../../core/services/api.service';
import { AuthService } from '../../core/services/auth.service';
import { ToastService } from '../../core/services/toast.service';
import { errorMessage } from '../../core/interceptors/auth.interceptor';
import { EntityRequest, EntityStatus, MonitoringEntity } from '../../core/models/assignment.models';
import { IconComponent } from '../../shared/components/icon/icon.component';
import {
  UiEmptyStateComponent, UiFileUploadComponent, UiInputComponent, UiModalComponent, UiPageBannerComponent, UiPanelComponent,
  UiSelectComponent, UiStatusPillComponent, UiTextareaComponent,
} from '../../shared/ui';

export const ENTITY_TYPES = ['Government Institution', 'Autonomous Body', 'University / Academic Institution', 'Research Institution',
  'Private Agency / Firm', 'NGO / Society / Trust', 'Public Sector Undertaking', 'Other'];

const emptyEntity = (): EntityRequest & { id: number | null } => ({
  id: null, name: '', entityType: '', registrationNo: '', panNo: '', gstNo: '', address: '', contactPerson: '', email: '', mobile: '', website: '',
});

export function entityFormError(f: EntityRequest): string | null {
  if (!f.name?.trim()) return 'Enter the Monitoring Entity name';
  if (f.email && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(f.email)) return 'Enter a valid email address';
  if (f.mobile && !/^\d{10}$/.test(f.mobile.replace(/\D/g, '').slice(-10))) return 'Enter a valid 10-digit mobile number';
  if (f.panNo && !/^[A-Z]{5}\d{4}[A-Z]$/i.test(f.panNo)) return 'PAN must look like ABCDE1234F';
  return null;
}

/**
 * Monitoring Entities: the State/UT Authority adds and edits the entities it engages. The National Authority has oversight and can
 * enable or disable an entity with a reason, an approval letter and supporting documents; disabling suspends its active assignments.
 */
@Component({
  selector: 'app-entities',
  imports: [
    DatePipe, FormsModule, IconComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent, UiEmptyStateComponent, UiModalComponent,
    UiInputComponent, UiSelectComponent, UiTextareaComponent, UiFileUploadComponent,
  ],
  templateUrl: './entities.component.html',
  styleUrl: './entities.component.scss',
})
export class EntitiesComponent implements OnInit {
  private api = inject(AssignmentApi);
  private files = inject(ApiService);
  private toast = inject(ToastService);
  auth = inject(AuthService);

  rows = signal<MonitoringEntity[] | null>(null);
  error = signal('');
  busy = signal(false);
  q = signal('');
  editing = signal(false);
  form = emptyEntity();
  typeOptions = ENTITY_TYPES.map((t) => ({ value: t, label: t }));

  /** Enable/disable dialog state. */
  statusFor = signal<MonitoringEntity | null>(null);
  statusReason = '';
  approvalLetter = signal<{ id: number; name: string } | null>(null);
  documents = signal<{ id: number; name: string }[]>([]);

  /** State/UT Authority adds entities; National keeps oversight. */
  canAdd = computed(() => this.auth.has('STATE_REVIEWER', 'NATIONAL_ADMIN'));
  canOversee = computed(() => this.auth.role() === 'NATIONAL_ADMIN');
  canEdit = (e: MonitoringEntity) => this.auth.role() === 'NATIONAL_ADMIN'
    || (this.auth.role() === 'STATE_REVIEWER' && !!e.createdByStateName && e.createdByStateName.toLowerCase() === (this.auth.user()?.stateName ?? '').toLowerCase());
  filtered = computed(() => {
    const q = this.q().trim().toLowerCase();
    const list = this.rows() ?? [];
    return q ? list.filter((e) => `${e.name} ${e.entityType} ${e.contactPerson} ${e.email}`.toLowerCase().includes(q)) : list;
  });
  formError = () => entityFormError(this.form);

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    try {
      this.rows.set(await this.api.entities());
    } catch (e) {
      this.error.set(errorMessage(e));
      this.rows.set([]);
    }
  }

  create() {
    this.form = emptyEntity();
    this.editing.set(true);
  }

  edit(e: MonitoringEntity) {
    this.form = {
      id: e.id, name: e.name, entityType: e.entityType ?? '', registrationNo: e.registrationNo ?? '', panNo: e.panNo ?? '', gstNo: e.gstNo ?? '',
      address: e.address ?? '', contactPerson: e.contactPerson ?? '', email: e.email ?? '', mobile: e.mobile ?? '', website: e.website ?? '',
    };
    this.editing.set(true);
  }

  async save() {
    const err = this.formError();
    if (err) return this.toast.err(err);
    const { id, ...body } = this.form;
    await this.run(async () => {
      if (id) await this.api.updateEntity(id, body);
      else await this.api.createEntity(body);
      this.editing.set(false);
      await this.load();
      this.toast.ok(id ? 'Monitoring Entity updated' : 'Monitoring Entity added');
    });
  }

  openStatus(e: MonitoringEntity) {
    this.statusReason = '';
    this.approvalLetter.set(null);
    this.documents.set([]);
    this.statusFor.set(e);
  }

  target(e: MonitoringEntity): EntityStatus {
    return e.status === 'ENABLED' ? 'DISABLED' : 'ENABLED';
  }

  async uploadLetter(files: File[]) {
    await this.run(async () => {
      const a = await this.files.upload(files[0]);
      this.approvalLetter.set({ id: a.id, name: a.fileName || files[0].name });
    });
  }

  async uploadDocs(files: File[]) {
    await this.run(async () => {
      for (const f of files) {
        const a = await this.files.upload(f);
        this.documents.update((d) => [...d, { id: a.id, name: a.fileName || f.name }]);
      }
    });
  }

  removeDoc(id: number) {
    this.documents.update((d) => d.filter((x) => x.id !== id));
  }

  statusError(): string | null {
    if (this.statusReason.trim().length < 5) return 'Enter the reason (min 5 characters)';
    if (!this.approvalLetter()) return 'Upload the approval letter';
    return null;
  }

  async applyStatus() {
    const e = this.statusFor();
    const err = this.statusError();
    if (!e) return;
    if (err) return this.toast.err(err);
    await this.run(async () => {
      await this.api.entityStatus(e.id, {
        status: this.target(e), reason: this.statusReason.trim(), approvalLetterId: this.approvalLetter()!.id,
        documentIds: this.documents().map((d) => d.id),
      });
      this.statusFor.set(null);
      await this.load();
      this.toast.ok(this.target(e) === 'DISABLED' ? `${e.name} disabled - active assignments suspended` : `${e.name} enabled`);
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
