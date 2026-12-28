import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { ApiService } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { Activity, FIN_YEARS, FormTemplate, INDIAN_STATES, Inspection, User } from '../../../core/models/models';
import { DataTableComponent, Col } from '../../../shared/components/data-table/data-table.component';
import { IconComponent } from '../../../shared/components/icon/icon.component';

@Component({
  selector: 'app-inspection-new',
  imports: [FormsModule],
  templateUrl: './inspection-new.component.html',
  styleUrl: './inspection-new.component.scss',
})
export class InspectionNewComponent implements OnInit {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private toast = inject(ToastService);
  private router = inject(Router);
  private route = inject(ActivatedRoute);
  activities = signal<Activity[]>([]);
  forms = signal<FormTemplate[]>([]);
  team = signal<User[]>([]);
  busy = signal(false);
  states = INDIAN_STATES;
  years = FIN_YEARS;
  r: any = { activityId: null, formId: null, siteName: '', stateName: null, divisionName: '', finYear: '2025-2026', assigneeId: null, dueDate: null };

  async ngOnInit() {
    const me = this.auth.user()!;
    this.r.stateName = me.stateName ?? null;
    const a = this.route.snapshot.queryParamMap.get('activityId');
    this.activities.set(await this.api.get<Activity[]>('/api/activities'));
    if (a) {
      this.r.activityId = +a;
      this.loadForms();
    }
    if (this.auth.has('FACILITATOR', 'TEAM_LEAD')) {
      const pool = await this.api.get<User[]>('/api/campa-works/pool');
      this.team.set(pool.filter((u) => u.id !== me.id));
      // A facilitator assigns, never inspects personally.
      if (this.auth.has('FACILITATOR') && pool.length) this.r.assigneeId = pool[0].id;
    }
  }

  canSelf() {
    return this.auth.has('TEAM_LEAD');
  }

  async loadForms() {
    this.r.formId = null;
    this.forms.set(this.r.activityId ? await this.api.get<FormTemplate[]>('/api/forms', { activityId: this.r.activityId }) : []);
  }

  async create() {
    this.busy.set(true);
    try {
      const i = await this.api.post<Inspection>('/api/inspections', this.r);
      this.toast.ok(this.r.assigneeId ? `Assigned ${i.code} — the inspector has been notified` : `Inspection ${i.code} created`);
      this.router.navigate(this.r.assigneeId ? ['/inspections'] : ['/inspections', i.id]);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  cancel() {
    this.router.navigate(['/inspections']);
  }
}
