import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../../../core/services/api.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { Activity } from '../../../core/models/models';
import { IconComponent } from '../icon/icon.component';

/** National: add a custom CAMPA activity or edit an existing one (name, category, group, unit). */
@Component({
  selector: 'app-activity-editor',
  imports: [FormsModule, IconComponent],
  templateUrl: './activity-editor.component.html',
  styleUrl: './activity-editor.component.scss',
})
export class ActivityEditorComponent implements OnInit {
  private api = inject(ApiService);
  private toast = inject(ToastService);
  activity = input<Activity | null>(null);
  groups = input<string[]>([]);
  saved = output<Activity>();
  cancel = output<void>();
  busy = signal(false);
  m = { code: '', name: '', category: 'OTHER', groupName: '', unit: '', workType: '' };

  ngOnInit() {
    const a = this.activity();
    if (a) this.m = { code: a.code, name: a.name, category: a.category || 'OTHER', groupName: a.groupName || '', unit: a.unit || '', workType: a.workType || '' };
  }

  async save() {
    this.busy.set(true);
    try {
      const a = this.activity();
      const r = a ? await this.api.put<Activity>(`/api/activities/${a.id}`, this.m) : await this.api.post<Activity>('/api/activities', this.m);
      this.toast.ok(a ? 'Activity updated' : 'Activity added');
      this.saved.emit(r);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
