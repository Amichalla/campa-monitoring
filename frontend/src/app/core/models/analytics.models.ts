/** Contracts of /api/analytics (see backend AnalyticsDtos). */

export type AnalyticsGroupBy =
  'activity' | 'logframe' | 'state' | 'circle' | 'division' | 'finYear' | 'heading' | 'subActivity' | 'workType';

export interface AnalyticsQuery {
  stateId?: number | null;
  circleId?: number | null;
  divId?: number | null;
  finYear?: string | null;
  heading?: string | null;
  subActivity?: string | null;
  workType?: string | null;
  activities?: string[];
}

export interface AnalyticsRow {
  key: string;
  label: string;
  works: number;
  activities: number;
  completedActivities: number;
  approvedPhysical: number;
  carriedOut: number;
  physicalPct: number;
  fundApproved: number;
  fundUtilised: number;
  financialPct: number;
  completionPct: number;
  inspections: number;
  avgScore: number | null;
}

export interface AnalyticsSummary {
  works: number;
  activities: number;
  completedActivities: number;
  completedWorks: number;
  fundApproved: number;
  fundUtilised: number;
  financialPct: number;
  physicalPct: number;
  completionPct: number;
  inspections: number;
  avgScore: number | null;
}

export interface AnalyticsSeries {
  name: string;
  rows: AnalyticsRow[];
}

export interface AnalyticsCompare {
  dimension: string;
  categories: string[];
  series: AnalyticsSeries[];
}

export interface AnalyticsResult {
  groupBy: AnalyticsGroupBy;
  summary: AnalyticsSummary;
  rows: AnalyticsRow[];
  compare: AnalyticsCompare | null;
  /** Rows of the group-by dimension broken down by a second dimension (splitBy), as series. */
  split?: AnalyticsCompare | null;
  facets: Record<'finYears' | 'headings' | 'subActivities' | 'workTypes' | 'activities', string[]>;
}

// ---------- log-frame form data (/api/analytics/form-fields, /form-data) ----------

export type FormAgg = 'sum' | 'avg' | 'min' | 'max' | 'count';
export type FormGroupBy = 'state' | 'circle' | 'division' | 'finYear' | 'activity' | 'inspector' | 'month' | 'status' | 'answer';

export interface FormFieldMeta {
  key: string;
  label: string;
  type: string;
  section: string;
  options: string[];
  numeric: boolean;
}

export interface LogframeFields {
  id: number;
  code: string;
  name: string;
  inspections: number;
  fields: FormFieldMeta[];
}

export interface FormRow {
  key: string;
  label: string;
  value: number | null;
  count: number;
}

export interface FormResult {
  logframeId: number;
  logframe: string;
  field: string;
  fieldLabel: string;
  fieldType: string;
  agg: FormAgg;
  groupBy: FormGroupBy;
  inspections: number;
  rows: FormRow[];
  categories: string[];
  series: { name: string; data: (number | null)[] }[];
}

export interface FormQuery extends AnalyticsQuery {
  logframeId: number;
  field: string;
  agg?: FormAgg;
  groupBy?: FormGroupBy;
}

export type TrackerStatus = 'COMPLETE' | 'IN_PROGRESS' | 'NOT_STARTED';

export interface YearPart {
  finYear: string;
  workId: number | null;
  workCode: string;
  workType: string | null;
  activities: number;
  completed: number;
}

export interface TrackedWork {
  key: string;
  workCode: string;
  workCodes: string[];
  stateName: string | null;
  divisionName: string | null;
  heading: string | null;
  subActivity: string | null;
  years: string[];
  totalActivities: number;
  completedActivities: number;
  completionPct: number;
  physicalPct: number;
  fundApproved: number;
  fundUtilised: number;
  status: TrackerStatus;
  parts: YearPart[];
  pendingActivities: string[];
}

export interface TrackerSummary {
  works: number;
  complete: number;
  inProgress: number;
  notStarted: number;
  multiYear: number;
  avgCompletionPct: number;
}

export interface TrackerResult {
  summary: TrackerSummary;
  items: TrackedWork[];
  total: number;
  page: number;
  size: number;
  byYear: AnalyticsRow[];
}

export interface TrackerQuery extends AnalyticsQuery {
  status?: TrackerStatus | null;
  q?: string | null;
  page?: number;
  size?: number;
}

/** Metrics a dashboard widget can plot. */
export const ANALYTICS_METRICS: { key: keyof AnalyticsRow; label: string; unit?: string; pct?: boolean; money?: boolean }[] = [
  { key: 'completionPct', label: 'Completion %', pct: true },
  { key: 'physicalPct', label: 'Physical progress %', pct: true },
  { key: 'financialPct', label: 'Fund utilisation %', pct: true },
  { key: 'works', label: 'Works' },
  { key: 'activities', label: 'Activities' },
  { key: 'completedActivities', label: 'Completed activities' },
  { key: 'fundApproved', label: 'Fund approved (₹)', money: true },
  { key: 'fundUtilised', label: 'Fund utilised (₹)', money: true },
  { key: 'approvedPhysical', label: 'Approved physical' },
  { key: 'carriedOut', label: 'Carried out physical' },
  { key: 'inspections', label: 'Inspections' },
  { key: 'avgScore', label: 'Avg. inspection score' },
];
