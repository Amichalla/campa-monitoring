export type Role =
  | 'NATIONAL_ADMIN' | 'CEO' | 'STATE_REVIEWER'
  | 'DFO' | 'FACILITATOR' | 'TEAM_LEAD' | 'GROUND_WORKER';

export const ROLE_LABELS: Record<Role, string> = {
  NATIONAL_ADMIN: 'National Authority',
  CEO: 'CEO, National CAMPA',
  STATE_REVIEWER: 'State/UT Authority',
  DFO: 'DFO / Implementing Agency',
  FACILITATOR: 'Portal Facilitator',
  TEAM_LEAD: 'Team Lead',
  GROUND_WORKER: 'Field Enumerator',
};

export const NATIONAL: Role[] = ['NATIONAL_ADMIN', 'CEO'];
export const TPME: Role[] = ['FACILITATOR', 'TEAM_LEAD', 'GROUND_WORKER'];

export interface User {
  id: number;
  username: string;
  fullName: string;
  email?: string;
  mobile?: string;
  designation?: string;
  organisation?: string;
  role: Role;
  roleLabel: string;
  source: string;
  stateName?: string;
  divisionName?: string;
  facilitatorId?: number;
  facilitatorName?: string;
  teamLeadId?: number;
  teamLeadName?: string;
  active: boolean;
  createdAt?: string;
  lastLoginAt?: string;
  aadhaarMasked?: string;
  photoId?: number;
  assignmentId?: number;
  accessSuspended?: boolean;
  accessSuspendedReason?: string;
  blockedReason?: string;
  blockedAt?: string;
  blockedByName?: string;
}

export interface Activity {
  id: number;
  code: string;
  name: string;
  category: string;
  groupName?: string;
  workType?: string;
  unit?: string;
  source: string;
  active: boolean;
}

export interface FormField {
  key: string;
  label: string;
  type: string;
  required?: boolean;
  options?: string[];
  columns?: FormField[];
  scoring?: any;
  multiple?: boolean;
  unit?: string;
  min?: number;
  max?: number;
  step?: string;
  help?: string;
  readonly?: boolean;
  /** Show this field only while the condition holds (legacy form: { key, values } = "answer is one of values"). */
  showIf?: FieldCondition;
  /** Make this field mandatory while the condition holds. */
  requiredIf?: FieldCondition;
  /** type 'formula': arithmetic over other fields, e.g. "{alive} / {planted} * 100". */
  formula?: string;
  decimals?: number;
  /** type 'interval_photo': number field giving the total length in metres (else asked in the field itself). */
  lengthKey?: string;
  intervalMode?: 'tiered' | 'fixed';
  /** Fixed metres between photographs (intervalMode 'fixed'). */
  interval?: number;
  /** Length tiers (metres): up to `upTo` take one photo every `every` metres. */
  tiers?: IntervalTier[];
  maxPoints?: number;
}

export interface IntervalTier {
  upTo?: number | null;
  every: number;
}

export type ConditionOp = 'in' | 'nin' | 'eq' | 'neq' | 'gt' | 'gte' | 'lt' | 'lte' | 'filled' | 'empty';

/** Mirror of backend FormLogic condition. */
export interface FieldCondition {
  key: string;
  op?: ConditionOp;
  values?: (string | number)[];
}

export interface FormSection {
  id: string;
  title: string;
  description?: string;
  fields: FormField[];
  /** Form array: answers are kept as answers[key] = [{...row}, ...] and the user adds / removes rows. */
  repeatable?: boolean;
  key?: string;
  minRows?: number;
  maxRows?: number;
  /** Number field whose value sets how many rows are needed (e.g. "No. of types of fencing"). */
  rowsFromKey?: string;
  addLabel?: string;
}

export interface FormSchema {
  title: string;
  source?: string;
  sections: FormSection[];
}

export interface FormTemplate {
  id: number;
  formKey: string;
  version: number;
  activity?: Activity;
  name: string;
  description?: string;
  schemaJson: string;
  current: boolean;
  published: boolean;
  createdByName?: string;
  createdAt?: string;
}

export type InspectionStatus = 'ASSIGNED' | 'DRAFT' | 'SUBMITTED' | 'VERIFIED' | 'APPROVED' | 'RETURNED' | 'IN_PROGRESS';

export interface Inspection {
  id: number;
  code: string;
  activityId: number;
  /** APO activity row this form belongs to (per-activity forms). */
  workActivitySeq?: number | null;
  workActivityName?: string | null;
  campaActivityId?: number | null;
  /** APO work hierarchy: activity head (Act/Rule) and work type (Pre-plantation, ...). */
  activityHead?: string | null;
  workTypeName?: string | null;
  /** Team lead (ground worker's activity) or facilitator (team lead's activity) who approves. */
  approverId?: number | null;
  approverName?: string | null;
  approverRole?: string | null;
  /** UUID of the device the form was last saved / submitted from. */
  deviceUuid?: string | null;
  submitDeviceUuid?: string | null;
  activityName: string;
  activityCategory?: string;
  formId: number;
  formName: string;
  formVersion: number;
  siteName: string;
  stateName?: string;
  divisionName?: string;
  finYear?: string;
  latitude?: number;
  longitude?: number;
  status: InspectionStatus;
  score?: number;
  grade?: string;
  inspectorId?: number;
  inspectorName?: string;
  teamLeadId?: number;
  teamLeadName?: string;
  facilitatorId?: number;
  facilitatorName?: string;
  assignedByName?: string;
  dueDate?: string;
  photoCount: number;
  createdAt: string;
  updatedAt: string;
  submittedAt?: string;
  approvedAt?: string;
  reviewComment?: string;
  aiSummary?: string;
  answers?: any;
  scoreBreakdown?: any;
  workId?: number;
  workCode?: string;
  majorheadName?: string;
  workWeight?: number;
  logframeScore?: number;
  assignmentMode?: string;
  composite?: Composite;
  work?: CampaWork;
}

export interface Composite {
  composite?: number;
  grade?: string;
  components: Record<string, number | null>;
  weights: Record<string, number>;
  physicalPct?: number;
  financialPct?: number;
  workWeight?: number;
  flags: string[];
}

export interface WorkActivity {
  id: number;
  name: string;
  description?: string;
  quantity?: number;
  approvedPhysical?: number;
  carriedOut?: number;
  costing?: number;
  fundNational?: number;
  utilisedFund?: number;
  kml: { uuid?: string; name?: string; version?: string }[];
}

/** One APO activity of a work with its log-frame form and latest inspection (GET /api/campa-works/{id}/activity-forms). */
export interface WorkActivityForm {
  seq: number;
  name: string;
  description: string;
  campaActivityId: number | null;
  logframeCode: string | null;
  logframeName: string | null;
  hasForm: boolean;
  inspectionId: number | null;
  status: Inspection['status'] | null;
  score: number | null;
  inspector: string | null;
  inspectorId: number | null;
}

export interface CampaWork {
  workId: number;
  workCode: string;
  stateId: number;
  stateName: string;
  divId: number;
  divisionName: string;
  mainName: string;
  majorheadName: string;
  finYear: string;
  workType?: number;
  workTypeName?: string;
  unitHeading?: string;
  quantity?: number;
  approvedPhysical?: number;
  carriedOut?: number;
  fundNational?: number;
  totalCosting?: number;
  utilisedFund?: number;
  latitude?: number;
  longitude?: number;
  dataAvailable: boolean;
  activityCount: number;
  kmlCount: number;
  logframeCode?: string;
  source?: string;
  syncedAt?: string;
  physicalPct?: number;
  financialPct?: number;
  weight: number;
  inspectionId?: number;
  inspectionStatus?: string;
  inspectionScore?: number;
  inspectorName?: string;
  inspectionCount: number;
  activities: WorkActivity[];
}

export interface MediaRef {
  fileId: number;
  caption?: string;
  credit?: string;
  fileName?: string;
  contentType?: string;
  sizeBytes?: number | null;
}

export interface DataTable {
  columns: string[];
  rows: any[][];
}

export interface Attachment {
  id: number;
  fileName: string;
  contentType?: string;
  sizeBytes: number;
  latitude?: number;
  longitude?: number;
  capturedAt?: string;
  caption?: string;
  credit?: string;
  publicFile: boolean;
}

export interface AppNotification {
  id: number;
  title: string;
  body?: string;
  url?: string;
  read: boolean;
  createdAt: string;
  /** Reference shown to users, e.g. NTF-000123. */
  notificationId?: string;
  status?: 'Read' | 'Unread';
  eventType?: string;
  recipientName?: string;
  stateName?: string;
  entityName?: string;
}

export const NEWS_COMPONENTS: { value: string; label: string }[] = [
  { value: 'SNAPSHOTS', label: 'Snapshots / CAMPA at a Glance' },
  { value: 'GIS_CORNER', label: 'GIS Corner' },
  { value: 'SUCCESS_STORY', label: 'Success Story' },
  { value: 'SCHEME_SPOTLIGHT', label: 'Scheme Spotlight' },
  { value: 'FLORA_FAUNA', label: 'Flora & Fauna Corner' },
  { value: 'COMMUNITY_LIVELIHOOD', label: 'Community & Livelihood' },
  { value: 'SCIENCE_INNOVATION', label: 'Science & Innovation' },
  { value: 'POLICY_GOVERNANCE', label: 'Policy & Governance' },
  { value: 'EVENTS_OPPORTUNITIES', label: 'Upcoming Events & Opportunities' },
];

export const QUARTERS = [
  { value: 'Q1', label: 'Q1 (Apr-Jun)', theme: 'Preparing the Ground for Restoration' },
  { value: 'Q2', label: 'Q2 (Jul-Sep)', theme: 'Season of Restoration' },
  { value: 'Q3', label: 'Q3 (Oct-Dec)', theme: 'Nurturing Forest Recovery' },
  { value: 'Q4', label: 'Q4 (Jan-Mar)', theme: 'Measuring Impact, Inspiring Change' },
];

export const FIN_YEARS = ['2023-2024', '2024-2025', '2025-2026', '2026-2027'];

export const INDIAN_STATES = [
  'Andaman and Nicobar Islands', 'Andhra Pradesh', 'Arunachal Pradesh', 'Assam', 'Bihar', 'Chandigarh',
  'Chhattisgarh', 'Dadra and Nagar Haveli and Daman and Diu', 'Delhi', 'Goa', 'Gujarat', 'Haryana',
  'Himachal Pradesh', 'Jammu and Kashmir', 'Jharkhand', 'Karnataka', 'Kerala', 'Ladakh', 'Lakshadweep',
  'Madhya Pradesh', 'Maharashtra', 'Manipur', 'Meghalaya', 'Mizoram', 'Nagaland', 'Odisha', 'Puducherry',
  'Punjab', 'Rajasthan', 'Sikkim', 'Tamil Nadu', 'Telangana', 'Tripura', 'Uttar Pradesh', 'Uttarakhand',
  'West Bengal',
];
