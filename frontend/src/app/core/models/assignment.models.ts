/** Monitoring Entity master, State/UT contracts (assignments), audit trail and field sessions (process flow 21.12.26). */

export type EntityStatus = 'ENABLED' | 'DISABLED';
export type AssignmentStatus = 'DRAFT' | 'ACTIVE' | 'SUSPENDED' | 'DISABLED' | 'CLOSED';

export interface MonitoringEntity {
  id: number;
  name: string;
  entityType?: string;
  registrationNo?: string;
  panNo?: string;
  gstNo?: string;
  address?: string;
  contactPerson?: string;
  email?: string;
  mobile?: string;
  website?: string;
  status: EntityStatus;
  statusReason?: string;
  approvalLetterId?: number;
  documentIds: number[];
  statusChangedAt?: string;
  statusChangedByName?: string;
  activeAssignments: number;
  totalAssignments: number;
  createdByName?: string;
  createdAt?: string;
  createdByStateName?: string;
}

export interface EntityRequest {
  name: string;
  entityType?: string;
  registrationNo?: string;
  panNo?: string;
  gstNo?: string;
  address?: string;
  contactPerson?: string;
  email?: string;
  mobile?: string;
  website?: string;
}

export interface EntityStatusRequest {
  status: EntityStatus;
  reason: string;
  approvalLetterId?: number | null;
  documentIds?: number[];
}

export interface FacilitatorRequest {
  fullName: string;
  username: string;
  email: string;
  mobile: string;
  designation?: string;
}

export interface FacilitatorView extends FacilitatorRequest {
  id: number;
  active: boolean;
  accessSuspended: boolean;
  lastLoginAt?: string;
}

export interface AssignmentRequest {
  entityId: number;
  stateId?: number | null;
  stateName?: string | null;
  contactPerson?: string;
  contactEmail?: string;
  contactMobile?: string;
  contactAddress?: string;
  workOrderNo: string;
  workOrderDate: string;
  workOrderFileId?: number | null;
  contractNo: string;
  contractDate: string;
  contractFileId?: number | null;
  contractValue?: number | null;
  startDate: string;
  endDate?: string | null;
  monitoringPercent?: number | null;
  cycle?: string | null;
  facilitator?: FacilitatorRequest | null;
  remarks?: string;
}

export interface Assignment {
  id: number;
  reference: string;
  stateId?: number;
  stateName: string;
  entityId: number;
  entityName: string;
  contactPerson?: string;
  contactEmail?: string;
  contactMobile?: string;
  contactAddress?: string;
  workOrderNo: string;
  workOrderDate: string;
  workOrderFileId?: number;
  contractNo: string;
  contractDate: string;
  contractFileId?: number;
  contractValue?: number;
  startDate: string;
  endDate: string;
  daysToExpiry?: number;
  monitoringPercent: number;
  packageNos: number[];
  cycle?: string;
  status: AssignmentStatus;
  statusLabel: string;
  statusReason?: string;
  effectiveDate?: string;
  remarks?: string;
  facilitator?: FacilitatorView;
  teamLeads: number;
  fieldEnumerators: number;
  createdByName?: string;
  createdAt?: string;
  submittedAt?: string;
  activatedAt?: string;
  closedAt?: string;
  updatedAt?: string;
}

export interface ActionResult {
  assignment: Assignment;
  loginId?: string;
  temporaryPassword?: string;
  emailDelivered: boolean;
  message?: string;
}

export interface AssignmentOptions {
  entities: { id: number; name: string; entityType?: string; contactPerson?: string; email?: string; mobile?: string; address?: string }[];
  states: { id: number; name: string }[];
  minMonitoringPercent: number;
  tenureYears: number;
  emailEnabled: boolean;
  whatsappEnabled: boolean;
}

export interface AuditEntry {
  id: number;
  at: string;
  actorId?: number;
  actorName: string;
  actorRole?: string;
  action: string;
  objectType?: string;
  objectId?: number;
  stateName?: string;
  entityName?: string;
  details?: string;
}

export interface OutboundMessage {
  id: number;
  channel: 'EMAIL' | 'WHATSAPP';
  template: string;
  recipientUserId?: number;
  recipient?: string;
  subject?: string;
  body: string;
  status: 'SENT' | 'LOGGED' | 'FAILED';
  error?: string;
  createdAt: string;
}

export interface FieldSession {
  id: number;
  userId: number;
  userName?: string;
  stateName?: string;
  packageId?: number;
  startedAt: string;
  startLatitude?: number;
  startLongitude?: number;
  startAccuracy?: number;
  endedAt?: string;
  endLatitude?: number;
  endLongitude?: number;
  endAccuracy?: number;
  formsSubmitted: number;
  notes?: string;
}

export interface GeoPoint {
  latitude?: number | null;
  longitude?: number | null;
  accuracy?: number | null;
  packageId?: number | null;
  notes?: string | null;
}

export interface CandidateWork {
  workId: number;
  workCode?: string;
  divisionName?: string;
  activityName?: string;
  logframeCode?: string;
  workTypeName?: string;
}

/** Human readable action names for the audit trail. */
export function auditActionLabel(action: string): string {
  const named: Record<string, string> = {
    FE_BLOCKED: 'Field Enumerator blocked',
    FE_UNBLOCKED: 'Field Enumerator re-enabled',
  };
  if (named[action]) return named[action];
  return action.toLowerCase().split('_').map((w, i) => (i === 0 ? w[0].toUpperCase() + w.slice(1) : w)).join(' ');
}

/** Contract end date = start + tenure years - 1 day (default tenure: 3 years). */
export function defaultEndDate(start: string, years = 3): string {
  if (!start) return '';
  const d = new Date(start + 'T00:00:00');
  if (isNaN(d.getTime())) return '';
  d.setFullYear(d.getFullYear() + years);
  d.setDate(d.getDate() - 1);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}
