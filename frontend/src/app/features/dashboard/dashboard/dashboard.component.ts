import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { DecimalPipe } from '@angular/common';
import { ApiService } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { BarChartComponent, BarDatum } from '../../../shared/components/bar-chart/bar-chart.component';
import { DonutComponent } from '../../../shared/components/donut/donut.component';
import { DataTableComponent, Col } from '../../../shared/components/data-table/data-table.component';
import { Inspection, ROLE_LABELS, Role } from '../../../core/models/models';
import { IconComponent } from '../../../shared/components/icon/icon.component';

const STATUS_COLORS: Record<string, string> = {
  // ASSIGNED: '#90a4ae', DRAFT: '#f9a825', SUBMITTED: '#0277bd', VERIFIED: '#6a1b9a', APPROVED: '#2e7d32', RETURNED: '#c62828',
  REJECTED: '#4e342e', PENDING_APPROVAL: '#0277bd', PUBLISHED: '#2e7d32', ARCHIVED: '#78909c',
};

@Component({
  selector: 'app-dashboard',
  imports: [IconComponent, RouterLink, DecimalPipe, BarChartComponent, DonutComponent, DataTableComponent],
  templateUrl: './dashboard.component.html',
  styleUrl: './dashboard.component.scss',
})
export class DashboardComponent implements OnInit {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private router = inject(Router);
  s = signal<any>(null);
  recent = signal<Inspection[]>([]);

  actCols: Col[] = [
    { key: 'name', label: 'Activity' },
    { key: 'count', label: 'Inspections', type: 'number' },
    { key: 'approved', label: 'Approved', type: 'number' },
    { key: 'averageScore', label: 'Avg score', type: 'score' },
  ];

  insCols: Col[] = [
    { key: 'code', label: 'Code' },
    { key: 'siteName', label: 'Site' },
    { key: 'activityName', label: 'Activity', hideMobile: true },
    { key: 'stateName', label: 'State', hideMobile: true },
    { key: 'inspectorName', label: 'Inspector', hideMobile: true },
    { key: 'status', label: 'Status', type: 'badge' },
    { key: 'score', label: 'Score', type: 'score' },
    { key: 'updatedAt', label: 'Updated', type: 'date', hideMobile: true },
  ];

  pending = computed(() => {
    const i = this.s()?.inspections || {};
    return (i.ASSIGNED || 0) + (i.DRAFT || 0) + (i.RETURNED || 0);
  });
  statusData = computed<BarDatum[]>(() => Object.entries<number>(this.s()?.inspections || {}).filter(([, v]) => v > 0).map(([k, v]) => ({ label: k.replace('_', ' '), value: v, color: STATUS_COLORS[k] })));
  gradeData = computed<BarDatum[]>(() => {
    const c: Record<string, string> = { Excellent: '#1b5e20', 'Very Good': '#43a047', Good: '#9ccc65', Average: '#f9a825', Poor: '#c62828' };
    return Object.entries<number>(this.s()?.grades || {}).map(([k, v]) => ({ label: k, value: v, color: c[k] }));
  });
  activityData = computed<BarDatum[]>(() => (this.s()?.byActivity || []).slice(0, 8).map((a: any) => ({ label: a.name, value: a.count })));
  stateData = computed<BarDatum[]>(() => (this.s()?.byState || []).filter((a: any) => a.averageScore != null).slice(0, 8).map((a: any) => ({ label: a.name, value: a.averageScore })));
  userData = computed<BarDatum[]>(() => Object.entries<number>(this.s()?.users || {}).filter(([, v]) => v > 0).map(([k, v]) => ({ label: ROLE_LABELS[k as Role] || k, value: v })));

  async ngOnInit() {
    try {
      this.s.set(await this.api.get('/api/dashboard'));
    } catch {
      /* ignore */
    }
    try {
      this.recent.set((await this.api.get<Inspection[]>('/api/inspections')).slice(0, 20));
    } catch {
      this.recent.set([]);
    }
  }

  open(i: Inspection) {
    this.router.navigate(['/inspections', i.id]);
  }
}
