import { Injectable, inject } from '@angular/core';
import { ApiService } from '../api.service';
import { EntityDashboardDto, NationalDashboardDto, StateDashboardDto } from '../../models/monitoring.models';

export type BreakdownGroup = 'state' | 'circle' | 'division' | 'finYear' | 'heading';

export interface BreakdownFilter {
  stateId?: number | null;
  circleId?: number | null;
  divId?: number | null;
  finYear?: string | null;
}

export interface BreakdownRow {
  key: string;
  label: string;
  stateId: number | null;
  circleId: number | null;
  divId: number | null;
  finYear: string | null;
  works: number;
  fundApproved: number;
  totalCost: number;
  fundUtilised: number;
  utilisedPct: number;
  area: number;
  approvedArea: number;
  inspections: number;
  divisions: number;
}

export interface BreakdownTotals {
  works: number;
  fundApproved: number;
  totalCost: number;
  fundUtilised: number;
  utilisedPct: number;
  area: number;
  approvedArea: number;
  inspections: number;
  states: number;
  divisions: number;
}

export interface Breakdown {
  groupBy: BreakdownGroup;
  filter: BreakdownFilter;
  totals: BreakdownTotals;
  rows: BreakdownRow[];
  finYears: string[];
}

/** Role dashboards (FRS: National p20, State/UT p34, TPM&E entity p35). */
@Injectable({ providedIn: 'root' })
export class DashboardApi {
  private api = inject(ApiService);

  /** PARIVESH works / funds / area summed by State/UT, circle, division, year or head (KPI card drill-down). */
  breakdown(groupBy: BreakdownGroup, f: BreakdownFilter): Promise<Breakdown> {
    return this.api.get('/api/dashboard/breakdown', { groupBy, ...f });
  }

  national(): Promise<NationalDashboardDto> {
    return this.api.get('/api/dashboard/national');
  }
  state(): Promise<StateDashboardDto> {
    return this.api.get('/api/dashboard/state');
  }
  entity(): Promise<EntityDashboardDto> {
    return this.api.get('/api/dashboard/entity');
  }
}
