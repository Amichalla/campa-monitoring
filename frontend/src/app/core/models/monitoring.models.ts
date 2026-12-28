/** Contracts of /api/monitoring/** and /api/dashboard/{national|state|entity} (BRD post-login workflow). */

export type PackageStatus =
  | 'ASSIGNED' | 'NOT_INITIATED' | 'INITIATED' | 'IN_PROGRESS' | 'ONLINE_SUBMITTED'
  | 'MID_TERM_UPLOADED' | 'MID_TERM_RETURNED' | 'MID_TERM_APPROVED'
  | 'FINAL_UPLOADED' | 'FINAL_RETURNED' | 'FINAL_APPROVED' | 'CLOSED';

export type PackageAction = 'INITIATE' | 'FIELD_WORK' | 'SUBMIT' | 'UPLOAD_MID_TERM' | 'UPLOAD_FINAL' | 'REVIEW';
export type SiteStatus = 'NOT_STARTED' | 'DRAFT' | 'COMPLETED' | 'UNABLE_TO_VISIT';
export type EvidenceStatus = 'VALID' | 'OUTSIDE_BOUNDARY' | 'REJECTED';
export type ReportType = 'MID_TERM' | 'FINAL';

export interface ReportDto {
  id: number;
  packageId: number;
  type: ReportType;
  typeLabel: string;
  version: number;
  attachmentId: number;
  fileName: string;
  sizeBytes: number;
  status: 'UPLOADED' | 'RETURNED' | 'APPROVED';
  uploadedByName: string;
  uploadedAt: string;
  reviewedByName?: string;
  reviewedAt?: string;
  remarks?: string;
  stateName?: string;
  packageNo?: number;
  cycle?: string;
}

export interface PackageDto {
  id: number;
  stateId: number;
  stateName: string;
  packageNo: number;
  packageLabel: string;
  cycle: string;
  status: PackageStatus;
  statusLabel: string;
  entityUserId: number;
  entityName: string;
  siteCount: number;
  divisionCount: number;
  completed: number;
  unableToVisit: number;
  pending: number;
  locationsRevealed: boolean;
  readOnly: boolean;
  selectionDate?: string;
  selectedAt?: string;
  initiatedAt?: string;
  initiatedByName?: string;
  submittedAt?: string;
  closedAt?: string;
  midTerm?: ReportDto | null;
  finalReport?: ReportDto | null;
  actions: PackageAction[];
}

export interface SiteDto {
  id: number;
  workId: number;
  workCode?: string;
  divisionName?: string;
  logframeCode?: string;
  activityName?: string;
  workTypeName?: string;
  latitude?: number;
  longitude?: number;
  stratum?: 'ICME' | 'NON_ICME' | 'POOL';
  status: SiteStatus;
  syncStatus?: string;
  evidenceStatus?: EvidenceStatus | null;
  evidenceReason?: string;
  unableReason?: string;
  inspectionId?: number;
  completedAt?: string;
  updatedByName?: string;
  /** APO activity rows of the work; each opens its own log-frame form. */
  activities?: SiteActivityDto[];
  /** Ground worker the work/site was distributed to on initiation. */
  assignedToId?: number | null;
  assignedToName?: string | null;
}

export interface SiteActivityDto {
  id: number;
  seq: number;
  activityName: string;
  description?: string;
  campaActivityId?: number | null;
  campaPath?: string | null;
  logframeId?: number | null;
  logframeCode?: string | null;
  logframeName?: string | null;
  inspectionId?: number | null;
  status: string;
  score?: number | null;
  completedAt?: string | null;
  /** Status of the activity's form: SUBMITTED waits for the team lead, APPROVED is shared with National/State/DFO. */
  inspectionStatus?: string | null;
  approverId?: number | null;
}

export interface EventDto {
  id: number;
  action: string;
  detail?: string;
  actorName: string;
  actorRole: string;
  at: string;
}

export interface PackageDetailDto {
  pkg: PackageDto;
  sites: SiteDto[];
  reports: ReportDto[];
  events: EventDto[];
}

export interface CompletenessDto {
  total: number;
  completed: number;
  unableToVisit: number;
  pending: number;
  ready: boolean;
  pendingSites: SiteDto[];
}

export interface OtpSentDto {
  sentTo: string;
  expiresInSeconds: number;
  devCode?: string | null;
}

export interface RevisionDto {
  id: number;
  previousDate: string;
  revisedDate: string;
  reason: string;
  changedByName: string;
  changedAt: string;
}

export interface ScheduleDto {
  id: number;
  stateId: number;
  stateName: string;
  packageNo: number;
  cycle: string;
  selectionDate: string;
  originalDate: string;
  entityUserId?: number;
  entityName?: string;
  logframeCodes: string[];
  samplePercent: number;
  status: 'SCHEDULED' | 'EXECUTED' | 'FAILED';
  packageId?: number;
  executedAt?: string;
  lastMessage?: string;
  revisionCount: number;
  revisions: RevisionDto[];
  /** Generated APO package (Package 1 / 2) the works are taken from. */
  apoPackageId?: number | null;
  apoPackageName?: string | null;
}

export interface ScheduleRequest {
  stateId: number;
  stateName?: string;
  /** Package number and financial year are taken from the APO package. */
  apoPackageId: number;
  selectionDate: string;
  entityUserId?: number | null;
  logframeCodes?: string[];
  reason?: string;
}

export interface ScheduleOptions {
  states: { id: number; name: string; works: number }[];
  cycles: string[];
  entities: { id: number; name: string; organisation: string }[];
  logframes: { code: string; name: string }[];
}

export type StatFormat = 'number' | 'inr-lakh' | 'area' | 'percent';

export interface StatCardDto {
  key: string;
  label: string;
  value: number;
  format: StatFormat;
  icon: string;
}

export interface StateMonitoringDto {
  stateId: number;
  stateName: string;
  works: number;
  selectedSites: number;
  completedSites: number;
  percent: number;
  band: number;
  packages: number;
}

export interface NationalDashboardDto {
  stats: StatCardDto[];
  states: StateMonitoringDto[];
  approvedReports: ReportDto[];
  packages: PackageDto[];
}

export interface StateDashboardDto {
  stateName: string;
  stats: StatCardDto[];
  packages: PackageDto[];
  pendingReviews: number;
}

export interface EntitySiteDto {
  packageId: number;
  packageLabel: string;
  stateName: string;
  cycle: string;
  site: SiteDto;
}

export interface EntityDashboardDto {
  stats: StatCardDto[];
  packages: PackageDto[];
  sites: EntitySiteDto[];
}

/** Exact confirmation text required by BRD UC-PL-03 before the irreversible package initiation. */
export const INITIATION_WARNING =
  'Once initiated, all assigned work and location details under this package will be disclosed to the TPM&E entity ' +
  'and the concerned State/UT Authority, and the monitoring process will formally begin. This action cannot be reversed.';

/** Exact approval warning required by BRD UC-PL-10 before a State/UT approves a formal report. */
export const APPROVAL_DECLARATION =
  'Once approved, the progress report will be automatically shared with the National Authority. ' +
  'Please confirm that the report has been reviewed and is ready for approval.';

/** BRD UC-PL-07: the Unable to Visit declaration is final and gets no online confirmation/review. */
export const UNABLE_TO_VISIT_NOTE =
  'This declaration is final. No replacement site will be generated and the work/site will remain in the assignment ' +
  'with the final status Unable to Visit.';
