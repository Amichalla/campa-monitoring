import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { ApiService } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { Activity, FIN_YEARS } from '../../../core/models/models';
import { DataTableComponent, Col } from '../../../shared/components/data-table/data-table.component';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { ActivityEditorComponent } from '../../../shared/components/activity-editor/activity-editor.component';

@Component({
  styleUrl: './activities.component.scss',
  selector: 'app-activities',
  imports: [IconComponent, FormsModule, DataTableComponent, ActivityEditorComponent],
  templateUrl: './activities.component.html',
})
export class ActivitiesComponent implements OnInit {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private toast = inject(ToastService);
  private router = inject(Router);
  list = signal<Activity[]>([]);
  busy = signal(false);
  msg = signal('');
  reachable = signal(true);
  editing = signal<Activity | 'new' | null>(null);
  groups = () => [...new Set(this.list().map((a) => a.groupName).filter((g): g is string => !!g))].sort();
  years = FIN_YEARS;
  fy = '2024-2025';

  cols: Col[] = [
    { key: 'code', label: 'Code', hideMobile: true },
    { key: 'name', label: 'Activity' },
    { key: 'category', label: 'Category' },
    { key: 'groupName', label: 'Group', hideMobile: true },
    { key: 'unit', label: 'Unit', hideMobile: true },
    { key: 'source', label: 'Source', hideMobile: true },
  ];

  async ngOnInit() {
    this.list.set(await this.api.get<Activity[]>('/api/activities'));
  }

  async sync() {
    this.busy.set(true);
    try {
      const r = await this.api.post<any>('/api/activities/sync', {}, { finYear: this.fy });
      this.reachable.set(r.apiReachable);
      this.msg.set(r.message + ` (created ${r.created}, total ${r.total})`);
      await this.ngOnInit();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  inspect(a: Activity) {
    this.router.navigate(['/inspections/new'], { queryParams: { activityId: a.id } });
  }

  openForms(a: Activity) {
    if (this.auth.has('NATIONAL_ADMIN', 'CEO')) this.router.navigate(['/activity-master']);
    else this.inspect(a);
  }
}
