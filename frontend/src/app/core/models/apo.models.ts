/** APO rule-based activity filtering, PARIVESH progress sync and Package 1 / Package 2 generation (backend: ApoDtos). */

export type WorkCategory = 'PLANTATION' | 'CIVIL_OTHER';
export type PackageType = 'PACKAGE_1' | 'PACKAGE_2';
export type JobStatus = 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED';
export type PreviewStatus = 'VALID' | 'EXCLUDED' | 'ALREADY_IN_GROUP' | 'DUPLICATE_IN_OTHER_GROUP';
export type ResolutionStatus = 'RESOLVED' | 'PARTIAL' | 'UNRESOLVED' | 'NEEDS_CATEGORY' | 'EXCLUDED';

export const WORK_CATEGORIES: { value: WorkCategory; label: string }[] = [
  { value: 'PLANTATION', label: 'Plantation' },
  { value: 'CIVIL_OTHER', label: 'Civil / Other' },
];

export interface ApoOption { id: number; name: string; }
export interface SubActivityOption { id: number; activityId: number; name: string; }
export interface WorkTypeOption { id: number; name: string; subActivityIds: number[]; }
export interface Placement { subActivityId: number; workTypeId: number; }
export interface ActivityTypeOption { id: number; name: string; placements: Placement[]; }

export interface CombinationInput {
  activityId: number;
  subActivityId: number;
  workTypeId: number;
  activityTypeId: number;
  workCategory: WorkCategory;
}

export interface RuleGroupRequest {
  ruleGroupName: string;
  description?: string | null;
  reason?: string | null;
  combinations: CombinationInput[];
}

export interface PreviewRequest {
  activityIds: number[];
  subActivityIds: number[];
  workTypeIds: number[];
  activityTypeIds: number[];
  workCategory: WorkCategory;
  ruleGroupId?: number | null;
}

export interface PreviewRow {
  activityId: number; activityName: string;
  subActivityId: number; subActivityName: string;
  workTypeId: number; workTypeName: string;
  activityTypeId: number; activityTypeName: string;
  workCategory: WorkCategory;
  status: PreviewStatus;
  conflictRuleGroupId?: number | null;
  conflictRuleGroupName?: string | null;
  exclusionId?: number | null;
}

export interface PreviewResponse { rows: PreviewRow[]; selectedProduct: number; structurallyInvalidSkipped: number; }

export interface CombinationView {
  id: number;
  activityId: number; activityName: string;
  subActivityId: number; subActivityName: string;
  workTypeId: number; workTypeName: string;
  activityTypeId: number; activityTypeName: string;
  workCategory: WorkCategory;
  active: boolean;
  ruleVersionId: number;
  retiredInVersionId?: number | null;
  createdAt: string;
  retiredAt?: string | null;
}

export interface RuleGroupSummary {
  id: number; name: string; description?: string; active: boolean; referenceCode?: string | null;
  activeCombinations: number; createdAt: string; updatedAt: string;
}

export interface RuleGroupView {
  id: number; name: string; description?: string; active: boolean; referenceCode?: string | null;
  createdAt: string; updatedAt: string; combinations: CombinationView[];
}

export interface RuleChangeResult {
  group: RuleGroupView | null;
  ruleVersionId: number;
  requiresResync: boolean;
  combinationsAdded: number;
  combinationsRetired: number;
  statesMarkedForResync: number;
  statesQueued: number;
}

export interface RuleVersionView {
  id: number; changeType: string; ruleGroupId?: number | null; reason?: string | null; requiresResync: boolean;
  combinationsAdded: number; combinationsRetired: number; detail?: string | null; createdBy?: number | null; createdAt: string;
}

export interface ReferenceMappingView {
  referenceCode: string; section: string; title: string; workCategory?: string | null; status: ResolutionStatus;
  reason?: string | null; resolvedCombinations?: string | null; ruleGroupId?: number | null; updatedAt: string;
}

export interface ExclusionRequest {
  activityId?: number | null; subActivityId?: number | null; workTypeId?: number | null; activityTypeId?: number | null;
  reason: string; approvalReference: string;
}

export interface ExclusionView {
  id: number;
  activityId?: number | null; activityName?: string | null;
  subActivityId?: number | null; subActivityName?: string | null;
  workTypeId?: number | null; workTypeName?: string | null;
  activityTypeId?: number | null; activityTypeName?: string | null;
  reason: string; approvalReference: string; protectedRule: boolean; active: boolean;
  createdInVersionId: number; retiredInVersionId?: number | null;
  retiredApprovalReference?: string | null; retiredReason?: string | null;
  createdBy?: number | null; createdAt: string; retiredBy?: number | null; retiredAt?: string | null;
}

export interface PolicyRange { workCategory: WorkCategory; packageType: PackageType; ageFrom: number; ageTo?: number | null; }
export interface PolicyView { policyVersionId: number; description?: string; createdBy?: number; createdAt: string; ranges: PolicyRange[]; }

export interface SyncRunView {
  id: number; stateId: number; ruleVersionId: number; status: string; triggerType?: string;
  worksRead: number; recordsRead: number; excludedByMarker: number; excludedByRule: number; notMatched: number;
  matched: number; inserted: number; updated: number; unchanged: number; skippedMissingId: number; skippedInvalid: number;
  markedStale: number; batches: number; error?: string | null; startedAt?: string; finishedAt?: string | null;
}

export interface SyncStatusView {
  stateId: number; stateName: string; status?: JobStatus | null; triggerType?: string | null; resyncRequired: boolean;
  fresh: boolean; attempts: number; nextAttemptAt?: string | null; lastSuccessAt?: string | null;
  lastSuccessRuleVersionId?: number | null; currentRuleVersionId: number; lastError?: string | null;
  localRecordCount: number; lastRun?: SyncRunView | null;
}

export interface SyncRequestResult { stateId: number; status: JobStatus; queued: boolean; alreadyQueued: boolean; message: string; }

export interface ApoPackageView {
  id: number; packageName: string; packageType: PackageType; stateId: number; stateName: string;
  referenceFinancialYear: string; ruleVersionId: number; policyVersionId: number; generationJobId: number;
  status: 'GENERATING' | 'COMPLETED' | 'FAILED';
  activityCount: number; plantationCount: number; civilOtherCount: number;
  /** Records eligible by rule + year policy before the per-activity-type sample; activityCount is the sample. */
  eligibleCount: number; samplePercent: number;
  createdAt: string; completedAt?: string | null;
}

export interface GenerationJobView {
  id: number; stateId: number; stateName: string; referenceFinancialYear: string; status: JobStatus; phase?: string | null;
  attempts: number; ruleVersionId: number; policyVersionId: number; dataWatermarkRunId?: number | null; staleData: boolean;
  package1Count: number; package2Count: number; checkpointProgressId?: number | null; maxProgressId?: number | null;
  error?: string | null; createdAt: string; startedAt?: string | null; finishedAt?: string | null;
  deduplicated: boolean; packages: ApoPackageView[];
}

export interface PackageActivityRow {
  progressActivityId: number; externalProgressId: number; workId: number; workCode?: string; divisionName?: string;
  activityId: number; activityName: string; subActivityId: number; subActivityName: string;
  workTypeId: number; workTypeName: string; activityTypeId: number; activityTypeName: string;
  originalFinancialYear: string; activityAge: number; workCategory: WorkCategory; progressRowVersion?: number;
  quantity?: number | null; costing?: number | null; utilisedFund?: number | null;
}

export interface GenerationAuditView { id: number; jobId?: number; packageId?: number; event: string; detail?: string; actorUserId?: number; createdAt: string; }

export interface PageView<T> { content: T[]; page: number; size: number; totalElements: number; }

/** Stable key of a four-field classification combination. */
export function comboKey(c: { activityId: number; subActivityId: number; workTypeId: number; activityTypeId: number }): string {
  return `${c.activityId}|${c.subActivityId}|${c.workTypeId}|${c.activityTypeId}`;
}

/** Financial years "YYYY-YYYY" from 2018-2019 up to `ahead` years after the current one (April-March). */
export function financialYears(ahead = 10, now = new Date()): string[] {
  const current = now.getMonth() >= 3 ? now.getFullYear() : now.getFullYear() - 1;
  const out: string[] = [];
  for (let y = current + ahead; y >= 2018; y--) out.push(`${y}-${y + 1}`);
  return out;
}
