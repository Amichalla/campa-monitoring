import { Injectable, inject } from '@angular/core';
import { ApiService } from '../api.service';
import { OfflineSyncService } from '../../offline/offline-sync.service';
import { KmlDetail, KmlLand, KmlOverlapQuery, KmlOverlapRows, KmlOverlapSummary, KmlOverlaps, WorkKml } from '../../models/kml.models';

function clean(q: KmlOverlapQuery): Record<string, string | number | boolean> {
  const out: Record<string, string | number | boolean> = {};
  for (const [k, v] of Object.entries(q)) if (v !== null && v !== undefined && v !== '') out[k] = v as string | number | boolean;
  return out;
}

/** APO work KML boundaries from PARIVESH, with overlap check against other works' boundaries. */
@Injectable({ providedIn: 'root' })
export class KmlApi {
  private api = inject(ApiService);
  private offline = inject(OfflineSyncService);

  static workUrl(workId: number) {
    return `/api/kml/work/${workId}`;
  }

  /** All KMLs of a work; cached on the device so the boundary check also works offline at the site. */
  work(workId: number): Promise<WorkKml> {
    return this.offline.cachedGet<WorkKml>(KmlApi.workUrl(workId));
  }

  get(uuid: string, workId?: number | null): Promise<KmlDetail> {
    return this.offline.cachedGet<KmlDetail>(`/api/kml/${encodeURIComponent(uuid)}${workId ? '?workId=' + workId : ''}`);
  }

  overlaps(uuid: string): Promise<KmlOverlaps> {
    return this.api.get(`/api/kml/${encodeURIComponent(uuid)}/overlaps`);
  }

  /** Railway lines, roads, schools, settlements... inside / near the boundary (OpenStreetMap; first call starts the lookup). */
  land(uuid: string, refresh = false): Promise<KmlLand> {
    return this.api.get(`/api/kml/${encodeURIComponent(uuid)}/land`, refresh ? { refresh: true } : undefined);
  }

  overlapSummary(q: KmlOverlapQuery): Promise<KmlOverlapSummary> {
    return this.api.get('/api/kml/overlap-summary', clean(q));
  }

  overlapList(q: KmlOverlapQuery): Promise<KmlOverlapRows> {
    return this.api.get('/api/kml/overlap-list', clean(q));
  }

  download(uuid: string, name: string) {
    return this.api.download(`/api/kml/${encodeURIComponent(uuid)}/file`, /\.km[lz]$/i.test(name) ? name : name + '.kml');
  }
}
