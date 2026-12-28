/** [lat, lng] */
export type LatLng = [number, number];
/** Outer ring first, then holes. */
export type Rings = LatLng[][];

export interface KmlGeom {
  type: 'Polygon' | 'LineString' | 'Point';
  rings: Rings;
}

export interface KmlFeature {
  name?: string | null;
  description?: string | null;
  props: Record<string, string>;
  geoms: KmlGeom[];
  areaHa: number;
  perimeterM: number;
  vertices: number;
}

/** An APO work activity that has this KML attached (amounts are null for TPM&E field users). */
export interface KmlWorkRef {
  workId: number;
  workCode: string;
  finYear: string;
  stateName?: string;
  divisionName?: string;
  mainName?: string;
  majorheadName?: string;
  workTypeName?: string;
  activityId?: number;
  activityName?: string;
  activityDescription?: string;
  approvedPhysical?: number | null;
  carriedOut?: number | null;
  unit?: string;
  fundNational?: number | null;
  utilisedFund?: number | null;
}

export type OverlapKind = 'SAME_BOUNDARY' | 'CONTAINS' | 'WITHIN' | 'PARTIAL';

export interface KmlOverlap {
  uuid: string;
  name: string;
  kind: OverlapKind;
  overlapHa: number;
  pctOfThis: number;
  pctOfOther: number;
  otherAreaHa?: number;
  otherRings: Rings[];
  intersection: Rings[];
  works: KmlWorkRef[];
}

export interface KmlIndexProgress {
  divId: number;
  divisionName?: string;
  total: number;
  done: number;
  failed: number;
  running: boolean;
  finishedAt?: string;
}

export interface KmlOverlaps {
  items: KmlOverlap[];
  checked: number;
  division?: KmlIndexProgress | null;
  complete: boolean;
}

export interface KmlDetail {
  uuid: string;
  name: string;
  version?: string;
  title?: string;
  status: 'OK' | 'EMPTY' | 'ERROR';
  error?: string | null;
  placemarks: number;
  vertices: number;
  areaHa?: number;
  perimeterM?: number;
  centroidLat?: number;
  centroidLng?: number;
  /** [minLat, minLng, maxLat, maxLng] */
  bbox?: number[] | null;
  features: KmlFeature[];
  works: KmlWorkRef[];
  overlaps: KmlOverlaps;
  fetchedAt?: string;
}

export interface WorkKml {
  workId: number;
  workCode: string;
  divisionName?: string;
  finYear?: string;
  docs: KmlDetail[];
  division?: KmlIndexProgress | null;
}

/** Inspector's GPS position compared with the APO KML boundary; stored in inspection answers as `_kml_check`. */
export interface KmlCheck {
  at: string;
  lat: number;
  lng: number;
  accuracy?: number | null;
  inside: boolean;
  distanceM: number;
  kmlUuid: string;
  kmlName: string;
  online: boolean;
}

// ---------- land features inside / near a KML (OpenStreetMap, /api/kml/{uuid}/land) ----------

export interface KmlLandCategory {
  category: string;
  group: string;
  /** Conflicts with a plantation site (railway, road, school, settlement...). */
  concern: boolean;
  color: string;
  inside: number;
  nearby: number;
  lengthM: number;
  areaHa: number;
  /** % of the KML area. */
  pct: number;
}

export interface KmlLandFeature {
  id: string;
  category: string;
  name?: string | null;
  detail?: string | null;
  concern: boolean;
  color: string;
  inside: boolean;
  lengthM?: number | null;
  areaHa?: number | null;
  pct?: number | null;
  distanceM?: number | null;
  widthM?: number | null;
  type: 'point' | 'line' | 'polygon';
  lines?: LatLng[][] | null;
  polygons?: Rings[] | null;
  point?: LatLng | null;
}

export interface KmlLand {
  uuid: string;
  status: 'READY' | 'RUNNING' | 'REFRESHING' | 'ERROR';
  error?: string | null;
  fetchedAt?: string | null;
  source?: string | null;
  kmlAreaHa?: number | null;
  footprintHa: number;
  footprintPct: number;
  insideCount: number;
  nearbyCount: number;
  categories: KmlLandCategory[];
  features: KmlLandFeature[];
  notes: string[];
}

// ---------- activity-wise overlap report (/api/kml/overlap-summary, /overlap-list) ----------

export interface KmlOverlapQuery {
  stateId?: number | string | null;
  divId?: number | string | null;
  finYear?: string | null;
  /** Ignore overlaps between activities of the same APO work (default true). */
  otherWorks?: boolean;
  activity?: string | null;
  kind?: string | null;
}

export interface KmlOption {
  id: string;
  name: string;
  kmls: number;
}

export interface KmlActivityOverlap {
  activity: string;
  kmls: number;
  overlapping: number;
  sameBoundary: number;
  partial: number;
  containsOrWithin: number;
  pairs: number;
  crossActivity: number;
  overlapHa: number;
  overlappingPct: number;
}

export interface KmlOverlapSummary {
  kmls: number;
  overlapping: number;
  pairs: number;
  overlapHa: number;
  sameBoundary: number;
  activities: KmlActivityOverlap[];
  states: KmlOption[];
  divisions: KmlOption[];
  finYears: string[];
  builtAt: string;
  buildMs: number;
}

export interface KmlOverlapWith {
  uuid: string;
  name: string;
  activityName: string;
  workCode: string;
  workId: number;
  finYear: string;
  divisionName: string;
  kind: OverlapKind;
  overlapHa: number;
  pctOfThis: number;
  pctOfOther: number;
  sameWork: boolean;
  sameYear: boolean;
}

export interface KmlOverlapRow {
  uuid: string;
  name: string;
  workId: number;
  workCode: string;
  finYear: string;
  stateName: string;
  divisionName: string;
  activityName: string;
  areaHa?: number | null;
  overlaps: number;
  overlapHa: number;
  maxPct: number;
  kinds: OverlapKind[];
  with: KmlOverlapWith[];
}

export interface KmlOverlapRows {
  activity?: string | null;
  total: number;
  items: KmlOverlapRow[];
}