import { Injectable, inject } from '@angular/core';
import { ApiService } from '../api.service';
import {
  ActivityQuery, CampaActivity, CampaHeading, CampaWorkType, MasterCircle, MasterDivision, MasterState, SyncResult
} from '../../models/master.models';

/** PARIVESH master data. Lookups are cached per session because they rarely change. */
@Injectable({ providedIn: 'root' })
export class MasterApi {
  private api = inject(ApiService);
  private readonly base = '/api/master';
  private cache = new Map<string, Promise<any>>();

  states(): Promise<MasterState[]> {
    return this.cached('states', () => this.api.get(`${this.base}/states`));
  }
  circles(stateId: number): Promise<MasterCircle[]> {
    return this.cached(`circles:${stateId}`, () => this.api.get(`${this.base}/circles`, { stateId }));
  }
  divisions(stateId: number, circleId?: number | null): Promise<MasterDivision[]> {
    return this.cached(`divisions:${stateId}:${circleId ?? ''}`,
      () => this.api.get(`${this.base}/divisions`, { stateId, circleId }));
  }
  headings(): Promise<CampaHeading[]> {
    return this.api.get(`${this.base}/headings`);
  }
  subActivities(headingId: number): Promise<CampaHeading[]> {
    return this.api.get(`${this.base}/sub-activities`, { headingId });
  }
  workTypes(subActivityId?: number | null): Promise<CampaWorkType[]> {
    return this.api.get(`${this.base}/work-types`, { subActivityId });
  }
  activities(query: ActivityQuery = {}): Promise<CampaActivity[]> {
    return this.api.get(`${this.base}/activities`, { ...query });
  }
  activity(id: number): Promise<CampaActivity> {
    return this.api.get(`${this.base}/activities/${id}`);
  }
  /** Links the activities to a log frame; pass {@code null} to unlink. */
  bind(activityIds: number[], logframeId: number | null): Promise<CampaActivity[]> {
    return this.api.put(`${this.base}/activities/logframe`, { activityIds, logframeId });
  }
  syncHierarchy(stateId?: number | null): Promise<SyncResult> {
    this.cache.clear();
    return this.api.post(`${this.base}/sync/hierarchy`, {}, { stateId });
  }
  syncActivities(): Promise<SyncResult> {
    return this.api.post(`${this.base}/sync/activities`);
  }

  private cached<T>(key: string, load: () => Promise<T>): Promise<T> {
    let p = this.cache.get(key);
    if (!p) {
      p = load().catch(e => { this.cache.delete(key); throw e; });
      this.cache.set(key, p);
    }
    return p;
  }
}
