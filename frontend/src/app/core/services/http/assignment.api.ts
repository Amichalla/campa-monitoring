import { Injectable, inject } from '@angular/core';
import { ApiService } from '../api.service';
import {
  ActionResult, Assignment, AssignmentOptions, AssignmentRequest, AuditEntry, CandidateWork, EntityRequest, EntityStatusRequest,
  FacilitatorRequest, FieldSession, GeoPoint, MonitoringEntity, OutboundMessage,
} from '../../models/assignment.models';

/** Typed client for the Monitoring Entity master, State/UT contracts, audit trail, message log and field sessions. */
@Injectable({ providedIn: 'root' })
export class AssignmentApi {
  private api = inject(ApiService);

  // Monitoring Entity master (National Authority)
  entities(): Promise<MonitoringEntity[]> {
    return this.api.get('/api/entities');
  }
  createEntity(body: EntityRequest): Promise<MonitoringEntity> {
    return this.api.post('/api/entities', body);
  }
  updateEntity(id: number, body: EntityRequest): Promise<MonitoringEntity> {
    return this.api.put(`/api/entities/${id}`, body);
  }
  entityStatus(id: number, body: EntityStatusRequest): Promise<MonitoringEntity> {
    return this.api.post(`/api/entities/${id}/status`, body);
  }

  // State/UT contracts
  list(): Promise<Assignment[]> {
    return this.api.get('/api/assignments');
  }
  options(): Promise<AssignmentOptions> {
    return this.api.get('/api/assignments/options');
  }
  get(id: number): Promise<Assignment> {
    return this.api.get(`/api/assignments/${id}`);
  }
  create(body: AssignmentRequest): Promise<ActionResult> {
    return this.api.post('/api/assignments', body);
  }
  update(id: number, body: AssignmentRequest): Promise<Assignment> {
    return this.api.put(`/api/assignments/${id}`, body);
  }
  allocate(id: number, packageNos: number[], cycle?: string | null): Promise<Assignment> {
    return this.api.post(`/api/assignments/${id}/packages`, { packageNos, cycle });
  }
  submit(id: number): Promise<Assignment> {
    return this.api.post(`/api/assignments/${id}/submit`);
  }
  activation(id: number, activate: boolean, remarks?: string): Promise<ActionResult> {
    return this.api.post(`/api/assignments/${id}/activation`, { activate, remarks });
  }
  disable(id: number, mode: 'SUSPEND' | 'DISABLE', reason: string, effectiveDate?: string): Promise<Assignment> {
    return this.api.post(`/api/assignments/${id}/disable`, { mode, reason, effectiveDate: effectiveDate || null });
  }
  restore(id: number, reason: string, approvalReference?: string): Promise<Assignment> {
    return this.api.post(`/api/assignments/${id}/restore`, { reason, approvalReference });
  }
  replaceFacilitator(id: number, facilitator: FacilitatorRequest, reason: string): Promise<ActionResult> {
    return this.api.post(`/api/assignments/${id}/facilitator`, { facilitator, reason });
  }
  extend(id: number, endDate: string, reason: string): Promise<Assignment> {
    return this.api.post(`/api/assignments/${id}/extend`, { endDate, reason });
  }
  close(id: number, remarks?: string): Promise<Assignment> {
    return this.api.post(`/api/assignments/${id}/close`, { remarks });
  }
  history(id: number): Promise<AuditEntry[]> {
    return this.api.get(`/api/assignments/${id}/audit`);
  }

  // Audit trail and message log
  audit(params: { state?: string; objectType?: string; q?: string; limit?: number } = {}): Promise<AuditEntry[]> {
    return this.api.get('/api/audit', params);
  }
  messages(limit = 200): Promise<OutboundMessage[]> {
    return this.api.get('/api/messages', { limit });
  }

  // Stage 3: additional monitoring sites chosen by the State/UT
  candidateWorks(packageId: number, q?: string): Promise<CandidateWork[]> {
    return this.api.get(`/api/monitoring/packages/${packageId}/candidate-works`, { q });
  }
  addSites(packageId: number, workIds: number[]): Promise<{ added: number }> {
    return this.api.post(`/api/monitoring/packages/${packageId}/sites`, { workIds });
  }

  // Field-day sessions (Team Lead / Field Enumerator)
  currentSession(): Promise<{ active: boolean; session?: FieldSession }> {
    return this.api.get('/api/field-sessions/current');
  }
  startSession(p: GeoPoint): Promise<FieldSession> {
    return this.api.post('/api/field-sessions/start', p);
  }
  endSession(p: GeoPoint): Promise<FieldSession> {
    return this.api.post('/api/field-sessions/end', p);
  }
  sessions(limit = 100): Promise<FieldSession[]> {
    return this.api.get('/api/field-sessions', { limit });
  }
}
