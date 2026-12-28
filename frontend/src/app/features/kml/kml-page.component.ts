import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { Location } from '@angular/common';
import { KmlDetail } from '../../core/models/kml.models';
import { KmlApi } from '../../core/services/http/kml.api';
import { AuthService } from '../../core/services/auth.service';
import { errorMessage } from '../../core/interceptors/auth.interceptor';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { KmlViewerComponent, KmlTab } from '../../shared/components/kml-viewer/kml-viewer.component';

/** /kml/:uuid?workId= — opens an APO KML like PARIVESH does (map, details, overlapping works). */
@Component({
  selector: 'app-kml-page',
  imports: [IconComponent, KmlViewerComponent],
  template: `
    <div class="page-head">
      <div>
        <button type="button" class="btn sm ghost" (click)="back()"><app-icon name="arrow-left" [size]="14" /> Back</button>
        <h2>KML boundary</h2>
        <p class="muted small">Downloaded from PARIVESH and checked against the boundaries of other APO works.</p>
      </div>
    </div>
    @if (detail(); as d) {
      <app-kml-viewer [detail]="d" [withMoney]="!auth.isTpme()" [startTab]="tab" />
    } @else if (error()) {
      <div class="alert err">{{ error() }}</div>
    } @else {
      <p class="muted"><app-icon name="refresh" class="spin" [size]="14" /> Loading the KML from PARIVESH…</p>
    }
  `,
  styles: [`.spin { animation: spin 1s linear infinite } @keyframes spin { to { transform: rotate(360deg) } } h2 { margin: .3rem 0 0 }`],
})
export class KmlPageComponent {
  auth = inject(AuthService);
  private api = inject(KmlApi);
  private route = inject(ActivatedRoute);
  private location = inject(Location);
  detail = signal<KmlDetail | null>(null);
  error = signal('');
  tab: KmlTab = 'map';

  constructor() {
    this.route.paramMap.subscribe(async (pm) => {
      const uuid = pm.get('uuid')!;
      const q = this.route.snapshot.queryParamMap;
      const workId = Number(q.get('workId')) || null;
      this.tab = (q.get('tab') as KmlTab) || 'map';
      this.detail.set(null);
      this.error.set('');
      try {
        this.detail.set(await this.api.get(uuid, workId));
      } catch (e) {
        this.error.set(errorMessage(e));
      }
    });
  }

  back() {
    this.location.back();
  }
}
