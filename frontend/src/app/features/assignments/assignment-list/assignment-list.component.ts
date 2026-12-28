import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AssignmentApi } from '../../../core/services/http/assignment.api';
import { AuthService } from '../../../core/services/auth.service';
import { DialogService } from '../../../core/services/dialog.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { ActionResult, Assignment, AssignmentStatus } from '../../../core/models/assignment.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { UiEmptyStateComponent, UiModalComponent, UiPageBannerComponent, UiPanelComponent, UiStatCardComponent, UiStatusPillComponent } from '../../../shared/ui';
import { AssignmentFormComponent } from '../assignment-form/assignment-form.component';

/** Shows the one-time login details when no email gateway delivered them. */
export async function showCredentials(dialog: DialogService, r: ActionResult) {
  if (!r.temporaryPassword) return;
  await dialog.alert({
    title: 'Portal Facilitator login details',
    message: 'Email delivery is not configured. Share these details securely; the password is shown only once and must be changed at first login.',
    items: [`Login ID: ${r.loginId}`, `Temporary password: ${r.temporaryPassword}`],
    kind: 'info',
  });
}

/** Stage 2-4: State/UT contracts with Monitoring Entities (State creates and manages; National views). */
@Component({
  selector: 'app-assignment-list',
  imports: [
    DatePipe, FormsModule, RouterLink, IconComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent, UiEmptyStateComponent,
    UiModalComponent, UiStatCardComponent, AssignmentFormComponent,
  ],
  templateUrl: './assignment-list.component.html',
  styleUrl: './assignment-list.component.scss',
})
export class AssignmentListComponent implements OnInit {
  private api = inject(AssignmentApi);
  private dialog = inject(DialogService);
  private toast = inject(ToastService);
  private router = inject(Router);
  auth = inject(AuthService);

  rows = signal<Assignment[] | null>(null);
  error = signal('');
  creating = signal(false);
  q = signal('');
  status = signal<AssignmentStatus | ''>('');

  isState = computed(() => this.auth.role() === 'STATE_REVIEWER');
  /** For a State/UT: who holds Package 1 / 2 (one entity per package; one entity may hold both) and how many entities are contracted. */
  holders = computed(() => {
    const open = (this.rows() ?? []).filter((a) => a.status === 'ACTIVE' || a.status === 'DRAFT' || a.status === 'SUSPENDED');
    const pkg = (n: number) => open.filter((a) => a.packageNos.includes(n))
      .map((a) => `${a.entityName}${a.cycle ? ' (' + a.cycle + ')' : ''}${a.facilitator?.fullName ? ' - ' + a.facilitator.fullName : ''}`);
    return { p1: pkg(1), p2: pkg(2), entities: new Set(open.map((a) => a.entityId)).size };
  });
  filtered = computed(() => {
    const q = this.q().trim().toLowerCase();
    return (this.rows() ?? []).filter((a) => (!this.status() || a.status === this.status())
      && (!q || `${a.reference} ${a.entityName} ${a.stateName} ${a.contractNo} ${a.workOrderNo} ${a.facilitator?.fullName}`.toLowerCase().includes(q)));
  });
  counts = computed(() => {
    const c: Record<string, number> = { DRAFT: 0, ACTIVE: 0, SUSPENDED: 0, DISABLED: 0, CLOSED: 0, EXPIRING: 0 };
    for (const a of this.rows() ?? []) {
      c[a.status]++;
      if (a.status === 'ACTIVE' && a.daysToExpiry != null && a.daysToExpiry <= 30) c['EXPIRING']++;
    }
    return c;
  });

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    try {
      this.rows.set(await this.api.list());
    } catch (e) {
      this.error.set(errorMessage(e));
      this.rows.set([]);
    }
  }

  async onSaved(r: ActionResult) {
    this.creating.set(false);
    this.toast.ok(r.message || 'Contract saved as draft');
    await showCredentials(this.dialog, r);
    this.router.navigate(['/assignments', r.assignment.id]);
  }

  expiryClass(a: Assignment): string {
    if (a.status !== 'ACTIVE' || a.daysToExpiry == null) return '';
    return a.daysToExpiry < 0 ? 'exp' : a.daysToExpiry <= 30 ? 'soon' : '';
  }
}
