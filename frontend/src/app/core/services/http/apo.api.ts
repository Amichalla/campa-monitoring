import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../api.service';
import {
  ActivityTypeOption, ApoOption, ApoPackageView, ExclusionRequest, ExclusionView, GenerationAuditView,
  GenerationJobView, PackageActivityRow, PageView, PolicyRange, PolicyView, PreviewRequest, PreviewResponse, ReferenceMappingView,
  RuleChangeResult, RuleGroupRequest, RuleGroupSummary, RuleGroupView, RuleVersionView, SubActivityOption, SyncRequestResult,
  SyncRunView, SyncStatusView, WorkTypeOption,
} from '../../models/apo.models';

/** APO rule builder, protected exclusions, year policies, state sync and package generation. */
@Injectable({ providedIn: 'root' })
export class ApoApi {
  private api = inject(ApiService);
  private http = inject(HttpClient);

  // ---- classification (cascading options)
  states(): Promise<ApoOption[]> {
    return this.api.get('/api/classification/states');
  }
  activities(): Promise<ApoOption[]> {
    return this.api.get('/api/classification/activities');
  }
  subActivities(activityIds: number[]): Promise<SubActivityOption[]> {
    return this.api.get('/api/classification/sub-activities', { activityIds });
  }
  workTypes(subActivityIds: number[]): Promise<WorkTypeOption[]> {
    return this.api.get('/api/classification/work-types', { subActivityIds });
  }
  activityTypes(subActivityIds: number[], workTypeIds: number[]): Promise<ActivityTypeOption[]> {
    return this.api.get('/api/classification/activity-types', { subActivityIds, workTypeIds });
  }

  // ---- rules
  groups(): Promise<RuleGroupSummary[]> {
    return this.api.get('/api/rules/groups');
  }
  group(id: number): Promise<RuleGroupView> {
    return this.api.get(`/api/rules/groups/${id}`);
  }
  createGroup(r: RuleGroupRequest): Promise<RuleChangeResult> {
    return this.api.post('/api/rules/groups', r);
  }
  updateGroup(id: number, r: RuleGroupRequest): Promise<RuleChangeResult> {
    return this.api.put(`/api/rules/groups/${id}`, r);
  }
  activate(id: number, reason?: string): Promise<RuleChangeResult> {
    return this.api.post(`/api/rules/groups/${id}/activate`, { reason });
  }
  deactivate(id: number, reason?: string): Promise<RuleChangeResult> {
    return this.api.post(`/api/rules/groups/${id}/deactivate`, { reason });
  }
  groupVersions(id: number, page = 0, size = 50): Promise<PageView<RuleVersionView>> {
    return this.api.get(`/api/rules/groups/${id}/versions`, { page, size });
  }
  versions(page = 0, size = 50): Promise<PageView<RuleVersionView>> {
    return this.api.get('/api/rules/versions', { page, size });
  }
  preview(r: PreviewRequest): Promise<PreviewResponse> {
    return this.api.post('/api/rules/preview', r);
  }
  exclusions(includeRetired = false): Promise<ExclusionView[]> {
    return this.api.get('/api/rules/exclusions', { includeRetired });
  }
  addExclusion(r: ExclusionRequest): Promise<ExclusionView> {
    return this.api.post('/api/rules/exclusions', r);
  }
  retireExclusion(id: number, reason: string, approvalReference: string): Promise<ExclusionView> {
    return this.api.post(`/api/rules/exclusions/${id}/retire`, { reason, approvalReference });
  }
  referenceMappings(): Promise<ReferenceMappingView[]> {
    return this.api.get('/api/rules/reference-mappings');
  }
  applyReference(code: string): Promise<RuleChangeResult> {
    return this.api.post(`/api/rules/reference-mappings/${encodeURIComponent(code)}/apply`);
  }

  // ---- policies
  policy(): Promise<PolicyView> {
    return this.api.get('/api/package-policies/current');
  }
  createPolicy(description: string, ranges: PolicyRange[]): Promise<PolicyView> {
    return this.api.post('/api/package-policies', { description, ranges });
  }

  // ---- synchronisation
  requestSync(stateId: number): Promise<SyncRequestResult> {
    return this.api.post(`/api/progress/sync/${stateId}`);
  }
  syncStatus(stateId: number): Promise<SyncStatusView> {
    return this.api.get(`/api/progress/sync-status/${stateId}`);
  }
  syncRuns(stateId: number): Promise<SyncRunView[]> {
    return this.api.get(`/api/progress/sync-runs/${stateId}`);
  }

  // ---- package generation
  /** The idempotency key makes a retried click (timeout, double submit) return the same job. */
  /** samplePercent: optional monitoring % (min 50); defaults to the State/UT contract or the national policy. */
  generate(stateId: number, referenceFinancialYear: string, idempotencyKey: string, samplePercent?: number | null): Promise<GenerationJobView> {
    const headers = new HttpHeaders({ 'Idempotency-Key': idempotencyKey });
    return firstValueFrom(this.http.post<GenerationJobView>('/api/packages/generate', { stateId, referenceFinancialYear, samplePercent: samplePercent || null }, { headers }));
  }
  job(id: number): Promise<GenerationJobView> {
    return this.api.get(`/api/packages/jobs/${id}`);
  }
  jobs(stateId: number): Promise<GenerationJobView[]> {
    return this.api.get('/api/packages/jobs', { stateId });
  }
  jobAudit(id: number): Promise<GenerationAuditView[]> {
    return this.api.get(`/api/packages/jobs/${id}/audit`);
  }
  packages(stateId: number, referenceFinancialYear?: string | null): Promise<ApoPackageView[]> {
    return this.api.get('/api/packages', { stateId, referenceFinancialYear });
  }
  packageActivities(id: number, page = 0, size = 100): Promise<PageView<PackageActivityRow>> {
    return this.api.get(`/api/packages/${id}/activities`, { page, size });
  }
}
