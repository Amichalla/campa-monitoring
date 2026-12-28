import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../../../core/services/api.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { Col, DataTableComponent } from '../../../shared/components/data-table/data-table.component';
import { IconComponent } from '../../../shared/components/icon/icon.component';

export interface PersonScore {
  userId: number; name: string; role: string; teamLead?: string; facilitator?: string;
  assigned: number; pending: number; submitted: number; approved: number; returned: number; overdue: number; randomAssigned: number;
  workloadPoints: number; weightagePct: number; avgScore?: number; weightedScore?: number; avgLogframe?: number;
  completionPct: number; performanceIndex?: number; grade?: string;
}

@Component({
  selector: 'app-performance',
  imports: [FormsModule, DataTableComponent, IconComponent],
  templateUrl: './performance.component.html',
  styleUrl: './performance.component.scss',
})
export class PerformanceComponent implements OnInit {
  private api = inject(ApiService);
  private toast = inject(ToastService);
  rows = signal<PersonScore[]>([]);
  top = computed(() => this.rows().filter((r) => r.performanceIndex != null).slice(0, 3));
  fy = '';
  state = '';
  years = ['2025-2026', '2024-2025', '2023-2024', '2022-2023'];
  cols: Col[] = [
    { key: 'name', label: 'Inspector' },
    { key: 'role', label: 'Role', hideMobile: true },
    { key: 'teamLead', label: 'Team lead', hideMobile: true },
    { key: 'assigned', label: 'Assigned', type: 'number' },
    { key: 'pending', label: 'Pending', type: 'number', hideMobile: true },
    { key: 'approved', label: 'Approved', type: 'number' },
    { key: 'returned', label: 'Returned', type: 'number', hideMobile: true },
    { key: 'overdue', label: 'Overdue', type: 'number', hideMobile: true },
    { key: 'randomAssigned', label: 'Random draws', type: 'number', hideMobile: true },
    { key: 'workloadPoints', label: 'Weight pts', type: 'number' },
    { key: 'weightagePct', label: 'Weightage %', type: 'number' },
    { key: 'weightedScore', label: 'Weighted score', type: 'score' },
    { key: 'avgLogframe', label: 'Log-frame avg', type: 'score', hideMobile: true },
    { key: 'completionPct', label: 'Completion %', type: 'number', hideMobile: true },
    { key: 'performanceIndex', label: 'Perf. index', type: 'number' },
    { key: 'grade', label: 'Grade', type: 'badge' },
  ];

  ngOnInit() {
    this.load();
  }

  async load() {
    try {
      this.rows.set(await this.api.get<PersonScore[]>('/api/performance', { finYear: this.fy, state: this.state }));
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }
}
