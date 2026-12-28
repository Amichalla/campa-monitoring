import { Injectable, inject } from '@angular/core';
import { ApiService } from '../api.service';
import {
  AnalyticsGroupBy, AnalyticsQuery, AnalyticsResult, FormQuery, FormResult, LogframeFields, TrackerQuery, TrackerResult,
} from '../../models/analytics.models';

/** Typed client for dashboard analytics and the multi-year work completion tracker. */
@Injectable({ providedIn: 'root' })
export class AnalyticsApi {
  private api = inject(ApiService);
  private readonly base = '/api/analytics';

  activities(q: AnalyticsQuery, groupBy: AnalyticsGroupBy = 'activity', splitBy?: AnalyticsGroupBy | null): Promise<AnalyticsResult> {
    return this.api.get(`${this.base}/activities`, splitBy ? { ...q, groupBy, splitBy } : { ...q, groupBy });
  }

  formFields(): Promise<LogframeFields[]> {
    return this.api.get(`${this.base}/form-fields`);
  }

  formData(q: FormQuery): Promise<FormResult> {
    return this.api.get(`${this.base}/form-data`, { ...q });
  }

  tracker(q: TrackerQuery): Promise<TrackerResult> {
    return this.api.get(`${this.base}/work-tracker`, { ...q });
  }
}
