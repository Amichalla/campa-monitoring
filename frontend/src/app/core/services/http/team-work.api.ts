import { Injectable, inject } from '@angular/core';
import { ApiService } from '../api.service';

export interface TeamMember {
  id: number;
  username: string;
  fullName: string;
  stateName?: string;
  divisionName?: string;
  teamLeadId?: number;
  teamLeadName?: string;
  facilitatorName?: string;
  organisation?: string;
  active: boolean;
  blockedReason?: string;
  blockedAt?: string;
  blockedByName?: string;
  pendingWorks: number;
  pendingForms: number;
  submittedForms: number;
  approvedForms: number;
  returnedForms: number;
}

export interface PendingWork {
  siteId: number;
  packageId: number;
  packageLabel?: string;
  stateName?: string;
  cycle?: string;
  divisionName?: string;
  workCode?: string;
  activityName?: string;
  status: string;
  pendingForms: number;
  totalForms: number;
}

export interface ReassignResult {
  works: number;
  forms: number;
  to: { toUserId: number; toUserName: string; works: number; forms: number }[];
}

export interface WorkHistory {
  at: string;
  action: string;
  actorName?: string;
  actorRole?: string;
  details?: string;
}

export type ReportGroupBy = 'FACILITATOR' | 'STATE' | 'ACTIVITY' | 'YEAR' | 'DIVISION' | 'ENUMERATOR';

export interface ReportRow {
  key: string;
  label: string;
  subLabel?: string;
  stateName?: string;
  total: number;
  pending: number;
  submitted: number;
  approved: number;
  returned: number;
  overdue: number;
  completionPct: number;
  firstTimeRightPct: number;
  avgScore?: number;
  weightedScore?: number;
  performanceIndex: number;
  grade: string;
  rank?: number;
}

export interface PerformanceReport {
  groupBy: ReportGroupBy;
  scope: string;
  rows: ReportRow[];
  top: ReportRow[];
  bottom: ReportRow[];
  overall?: ReportRow;
  options: {
    states: string[];
    years: string[];
    divisions: string[];
    activities: string[];
    facilitators: { id: number; name: string; stateName: string }[];
  };
}

export interface ReportFilter {
  groupBy?: ReportGroupBy;
  state?: string;
  finYear?: string;
  division?: string;
  activity?: string;
  facilitatorId?: number;
}

/** Field Enumerator blocking / work reassignment and the performance ranking report. */
@Injectable({ providedIn: 'root' })
export class TeamWorkApi {
  private api = inject(ApiService);

  members(): Promise<TeamMember[]> {
    return this.api.get('/api/team-work/members');
  }
  pending(userId: number): Promise<PendingWork[]> {
    return this.api.get(`/api/team-work/members/${userId}/pending`);
  }
  targets(userId: number): Promise<TeamMember[]> {
    return this.api.get(`/api/team-work/members/${userId}/targets`);
  }
  history(userId: number): Promise<WorkHistory[]> {
    return this.api.get(`/api/team-work/members/${userId}/history`);
  }
  block(userId: number, reason: string): Promise<TeamMember> {
    return this.api.post(`/api/team-work/members/${userId}/block`, { reason });
  }
  unblock(userId: number): Promise<{ member: TeamMember; works: number; forms: number }> {
    return this.api.post(`/api/team-work/members/${userId}/unblock`, {});
  }
  reassign(body: { fromUserId: number; siteIds: number[]; toUserIds: number[]; reason?: string }): Promise<ReassignResult> {
    return this.api.post('/api/team-work/reassign', body);
  }

  report(f: ReportFilter): Promise<PerformanceReport> {
    const q: Record<string, string> = {};
    Object.entries(f).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') q[k] = String(v);
    });
    const qs = new URLSearchParams(q).toString();
    return this.api.get('/api/reports/performance' + (qs ? '?' + qs : ''));
  }
}
