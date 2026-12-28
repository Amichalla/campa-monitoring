/** Contracts of /api/master (PARIVESH State → Circle → Division hierarchy and the CAMPA activity tree). */

export interface MasterState {
  id: number;
  code: number;
  name: string;
  abbr: string;
  censusCode?: string;
  regionName?: string;
  type: 'S' | 'U' | string;
}

export interface MasterCircle {
  circleId: number;
  stateId: number;
  name: string;
  officeType?: string;
}

export interface MasterDivision {
  divId: number;
  circleId: number;
  stateId: number;
  name: string;
  officeType?: string;
}

export interface CampaHeading {
  id: number;
  parentId?: number | null;
  level: 'HEADING' | 'SUB_ACTIVITY';
  category: number;
  name: string;
  kmlFlag: boolean;
  speciesFlag: boolean;
  areaFlag: boolean;
  caSiteFlag: boolean;
  activityCount: number;
  linkedCount: number;
}

export interface CampaWorkType {
  id: number;
  name: string;
  orderSeq: number;
  activityCount: number;
  linkedCount: number;
}

export interface CampaActivity {
  id: number;
  activityId: number;
  headingId: number;
  headingName?: string;
  subActivityId: number;
  subActivityName?: string;
  workTypeId: number;
  workTypeName?: string;
  name: string;
  category?: number;
  unitName?: string | null;
  logframeId?: number | null;
  logframeCode?: string | null;
  logframeName?: string | null;
  formTemplateId?: number | null;
  formPublished: boolean;
}

export interface ActivityQuery {
  headingId?: number | null;
  subActivityId?: number | null;
  workTypeId?: number | null;
  logframeId?: number | null;
  q?: string | null;
}

export interface SyncResult {
  scope: string;
  live: boolean;
  created: number;
  updated: number;
  message: string;
}

/** Value emitted by the State → Circle → Division picker. */
export interface LocationValue {
  stateId: number | null;
  stateName?: string | null;
  circleId: number | null;
  circleName?: string | null;
  divId: number | null;
  divisionName?: string | null;
}
