/** Contracts of /api/logframes (drag-and-drop log frame designer). */
import { FieldCondition, IntervalTier } from './models';

export interface IndicatorBlock {
  kind: 'indicator';
  id: string;
  work: string;
  indicator: string;
  band: string;
  method: string;
  evidence: string[];
}

export interface FieldBlock {
  kind: 'field';
  id: string;
  key: string;
  label: string;
  type: string;
  required: boolean;
  options?: string[];
  help?: string;
  unit?: string;
  min?: number | null;
  max?: number | null;
  multiple?: boolean;
  readonly?: boolean;
  showIf?: FieldCondition | null;
  requiredIf?: FieldCondition | null;
  formula?: string;
  decimals?: number | null;
  lengthKey?: string;
  intervalMode?: 'tiered' | 'fixed';
  interval?: number | null;
  tiers?: IntervalTier[];
}

export type LogFrameItem = IndicatorBlock | FieldBlock;

export interface LogFrameSection {
  id: string;
  title: string;
  description?: string;
  items: LogFrameItem[];
  repeatable?: boolean;
  key?: string;
  minRows?: number | null;
  maxRows?: number | null;
  rowsFromKey?: string;
  addLabel?: string;
}

export interface LogFrameDefinition {
  includeSiteProfile: boolean;
  includeSummary: boolean;
  datasheets: boolean;
  sections: LogFrameSection[];
}

export interface LogFrameDto {
  id: number;
  code: string;
  name: string;
  category?: string;
  description?: string;
  status: 'DRAFT' | 'PUBLISHED';
  version: number;
  publishedVersion?: number | null;
  dirty: boolean;
  formTemplateId?: number | null;
  activityId?: number | null;
  sectionCount: number;
  indicatorCount: number;
  fieldCount: number;
  linkedActivityCount?: number;
  updatedByName?: string;
  updatedAt?: string;
  definition?: LogFrameDefinition | null;
}

export interface LogFrameRequest {
  code: string;
  name: string;
  category?: string;
  description?: string;
  definition: LogFrameDefinition;
}

export interface ScoreBand {
  label: string;
  thresholds: number[];
  inverse: boolean;
  mode: 'ratio' | 'percent' | 'value';
}

export interface PaletteFieldType {
  type: string;
  label: string;
  icon: string;
  hasOptions: boolean;
}

export interface LogFrameMeta {
  bands: Record<string, ScoreBand>;
  fieldTypes: PaletteFieldType[];
  evidence: string[];
  categories: string[];
}
