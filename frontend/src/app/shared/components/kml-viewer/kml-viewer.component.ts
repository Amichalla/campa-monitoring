import { Component, ElementRef, OnDestroy, computed, effect, inject, input, output, signal, untracked, viewChild } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import * as L from 'leaflet';
import { KmlCheck, KmlDetail, KmlLand, KmlLandFeature, KmlOverlap, KmlOverlaps, LatLng, Rings } from '../../../core/models/kml.models';
import { KmlApi } from '../../../core/services/http/kml.api';
import { currentPosition } from '../../../core/services/api.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { IconComponent } from '../icon/icon.component';
import { locate } from './kml-geo';

export type KmlTab = 'map' | 'details' | 'overlaps' | 'land' | 'site';

const KIND: Record<string, string> = {
  SAME_BOUNDARY: 'Same boundary',
  CONTAINS: 'Contains the other area',
  WITHIN: 'Lies inside the other area',
  PARTIAL: 'Partly overlapping',
};

/** PARIVESH-style KML viewer: satellite map, file details, overlapping works and the inspector's on-site boundary check. */
@Component({
  selector: 'app-kml-viewer',
  imports: [DecimalPipe, DatePipe, RouterLink, IconComponent],
  templateUrl: './kml-viewer.component.html',
  styleUrl: './kml-viewer.component.scss',
})
export class KmlViewerComponent implements OnDestroy {
  private kmlApi = inject(KmlApi);
  private toast = inject(ToastService);

  detail = input.required<KmlDetail>();
  /** GPS check recorded on the inspection (shown on the map and in the Site check tab). */
  check = input<KmlCheck | null>(null);
  /** Inspector may record a new on-site check. */
  canCheck = input(false);
  /** Show fund columns of linked works (hidden for TPM&E field users). */
  withMoney = input(true);
  /** Tab to open first. */
  startTab = input<KmlTab>('map');
  checked = output<KmlCheck>();

  tab = signal<KmlTab>('map');
  overlaps = signal<KmlOverlaps | null>(null);
  selected = signal<KmlOverlap | null>(null);
  locating = signal(false);
  /** Last position measured on this screen (before it is saved into the inspection). */
  live = signal<KmlCheck | null>(null);
  satellite = signal(true);
  /** Railway / roads / schools / settlements inside or near the boundary (OpenStreetMap). */
  land = signal<KmlLand | null>(null);
  landLoading = signal(false);
  landError = signal('');
  showLand = signal(true);
  landFocus = signal<KmlLandFeature | null>(null);
  landFilter = signal<'inside' | 'all'>('inside');
  landConcernCats = computed(() => (this.land()?.categories || []).filter((c) => c.concern && c.inside > 0));
  landConcerns = computed(() => this.landConcernCats().reduce((s, c) => s + c.inside, 0));
  landRows = computed(() => (this.land()?.features || []).filter((f) => this.landFilter() === 'all' || f.inside));
  landLegend = computed(() => (this.land()?.categories || []).filter((c) => c.inside > 0 || this.landFilter() === 'all'));

  private mapEl = viewChild<ElementRef<HTMLDivElement>>('map');
  private map?: L.Map;
  private base?: { sat: L.TileLayer; osm: L.TileLayer };
  private layers?: { land: L.FeatureGroup; kml: L.FeatureGroup; overlaps: L.FeatureGroup; gps: L.FeatureGroup; sel: L.FeatureGroup };
  private poll?: ReturnType<typeof setTimeout>;
  private polls = 0;
  private landPoll?: ReturnType<typeof setTimeout>;
  private landPolls = 0;

  kinds = KIND;
  shown = computed(() => this.live() ?? this.check());
  props = computed(() => {
    const keys = new Set<string>();
    for (const f of this.detail().features || []) for (const k of Object.keys(f.props || {})) keys.add(k);
    return [...keys];
  });
  overlapCount = computed(() => (this.overlaps()?.items || []).filter((o) => o.kind !== 'SAME_BOUNDARY').length);
  sameCount = computed(() => (this.overlaps()?.items || []).filter((o) => o.kind === 'SAME_BOUNDARY').length);
  areaGap = computed(() => {
    const d = this.detail();
    const ha = this.approvedHa();
    return ha && d.areaHa ? Math.round(((d.areaHa - ha) * 1000) / ha) / 10 : null;
  });

  constructor() {
    effect(() => {
      const d = this.detail();
      untracked(() => {
        this.tab.set(this.startTab());
        this.overlaps.set(d.overlaps);
        this.selected.set(null);
        this.live.set(null);
        this.polls = 0;
        this.schedulePoll();
        this.land.set(null);
        this.landError.set('');
        this.landFocus.set(null);
        if (d.status === 'OK' && navigator.onLine) this.loadLand();
      });
    });
    // Leaflet needs a visible container to size itself, so the map is (re)drawn only while the Map tab is shown.
    effect(() => {
      const el = this.mapEl();
      const d = this.detail();
      const onMap = this.tab() === 'map';
      this.overlaps();
      this.shown();
      this.selected();
      this.land();
      this.showLand();
      this.landFocus();
      this.landFilter();
      if (el && onMap) setTimeout(() => this.tab() === 'map' && this.draw(el.nativeElement, d), 0);
    });
  }

  ngOnDestroy() {
    clearTimeout(this.poll);
    clearTimeout(this.landPoll);
    this.map?.remove();
  }

  approvedHa(): number | null {
    const w = this.detail().works?.find((x) => /ha/i.test(x.unit || ''));
    return w?.approvedPhysical ?? null;
  }

  label(k: string) {
    return KIND[k] || k;
  }

  /** Re-checks overlaps while the division's other KMLs are still being downloaded and indexed. */
  private schedulePoll() {
    clearTimeout(this.poll);
    const o = this.overlaps();
    if (!o || o.complete || !o.division?.running || this.polls >= 60 || !navigator.onLine) return;
    this.poll = setTimeout(async () => {
      this.polls++;
      try {
        this.overlaps.set(await this.kmlApi.overlaps(this.detail().uuid));
      } catch {
        /* keep last result */
      }
      this.schedulePoll();
    }, 5000);
  }

  async refreshOverlaps() {
    try {
      this.overlaps.set(await this.kmlApi.overlaps(this.detail().uuid));
      this.polls = 0;
      this.schedulePoll();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  /** Loads the OpenStreetMap land-use check; the server analyses it in the background, so poll while it runs. */
  async loadLand(refresh = false) {
    clearTimeout(this.landPoll);
    const uuid = this.detail().uuid;
    this.landLoading.set(true);
    this.landError.set('');
    if (refresh) this.landPolls = 0;
    try {
      const l = await this.kmlApi.land(uuid, refresh);
      if (uuid !== this.detail().uuid) return;
      if (l.status === 'READY' || l.status === 'REFRESHING') this.land.set(l);
      if (l.status === 'ERROR') this.landError.set(l.error || 'Land-use check failed');
      if ((l.status === 'RUNNING' || l.status === 'REFRESHING') && this.landPolls++ < 40) {
        this.landPoll = setTimeout(() => this.loadLand(), 5000);
        return;
      }
      if (l.status === 'RUNNING') this.landError.set('OpenStreetMap is slow right now - try again in a minute.');
    } catch (e) {
      this.landError.set(errorMessage(e));
    }
    this.landLoading.set(false);
  }

  focusLand(f: KmlLandFeature) {
    this.showLand.set(true);
    this.selected.set(null);
    this.landFocus.set(this.landFocus() === f ? null : f);
    this.tab.set('map');
  }

  focus(o: KmlOverlap) {
    this.landFocus.set(null);
    this.selected.set(this.selected() === o ? null : o);
    this.tab.set('map');
  }

  setBase(sat: boolean) {
    this.satellite.set(sat);
    if (!this.map || !this.base) return;
    this.map.removeLayer(sat ? this.base.osm : this.base.sat);
    (sat ? this.base.sat : this.base.osm).addTo(this.map);
  }

  download() {
    const d = this.detail();
    this.kmlApi.download(d.uuid, d.name || d.uuid).catch((e) => this.toast.err(errorMessage(e)));
  }

  /** GPS fix compared with the boundary entirely on the device, so it also works offline at the site. */
  async locateMe() {
    this.locating.set(true);
    try {
      const p = await currentPosition(20000);
      if (!p) {
        this.toast.err('Could not read GPS location. Allow location access and try again in the open.');
        return;
      }
      const d = this.detail();
      const r = locate([p.lat, p.lng], d);
      const c: KmlCheck = { at: new Date().toISOString(), lat: p.lat, lng: p.lng, accuracy: p.accuracy, inside: r.inside, distanceM: r.distanceM,
        kmlUuid: d.uuid, kmlName: d.name, online: navigator.onLine };
      this.live.set(c);
      this.tab.set('site');
      if (this.canCheck()) this.checked.emit(c);
    } finally {
      this.locating.set(false);
    }
  }

  mapsLink(lat?: number | null, lng?: number | null) {
    return lat != null && lng != null ? `https://www.google.com/maps?q=${lat},${lng}` : null;
  }

  private draw(el: HTMLDivElement, d: KmlDetail) {
    if (!this.map) {
      this.map = L.map(el, { zoomControl: true, attributionControl: true, preferCanvas: false });
      this.base = {
        sat: L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}', {
          maxZoom: 19, attribution: 'Imagery © Esri, Maxar, Earthstar Geographics',
        }),
        osm: L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '© OpenStreetMap contributors' }),
      };
      (this.satellite() ? this.base.sat : this.base.osm).addTo(this.map);
      this.layers = { land: L.featureGroup().addTo(this.map), overlaps: L.featureGroup().addTo(this.map), kml: L.featureGroup().addTo(this.map), sel: L.featureGroup().addTo(this.map), gps: L.featureGroup().addTo(this.map) };
      L.control.scale({ imperial: false }).addTo(this.map);
    }
    const ly = this.layers!;
    Object.values(ly).forEach((g) => g.clearLayers());

    const focus = this.landFocus();
    if (this.showLand()) {
      for (const f of this.landRows()) {
        const on = focus === f;
        const tip = `<b>${esc(f.category)}</b>${f.name ? ' · ' + esc(f.name) : ''}<br>${f.inside ? 'Inside' : esc(String(f.distanceM)) + ' m outside'}`
          + (f.lengthM ? ` · ${Math.round(f.lengthM)} m long` : '') + (f.pct ? ` · ${f.pct}% of KML` : '');
        const st = { color: f.color, weight: on ? 5 : f.type === 'line' ? 3 : 1.5, fillColor: f.color, fillOpacity: on ? 0.55 : 0.3, opacity: f.inside ? 1 : 0.6 };
        if (f.type === 'polygon') for (const p of f.polygons || []) L.polygon(p as L.LatLngExpression[][], st).bindTooltip(tip, { sticky: true }).addTo(on ? ly.sel : ly.land);
        else if (f.type === 'line') for (const l of f.lines || []) L.polyline(l as L.LatLngExpression[], { ...st, dashArray: f.category.startsWith('Railway') ? '10 6' : undefined }).bindTooltip(tip, { sticky: true }).addTo(on ? ly.sel : ly.land);
        else if (f.point) L.circleMarker(f.point as L.LatLngExpression, { radius: on ? 9 : 6, color: '#fff', weight: 2, fillColor: f.color, fillOpacity: 1 }).bindTooltip(tip).addTo(on ? ly.sel : ly.land);
      }
    }
    for (const f of d.features || []) {
      for (const g of f.geoms || []) {
        const tip = `<b>${esc(f.name || d.name)}</b>${f.areaHa ? '<br>' + f.areaHa.toFixed(2) + ' ha' : ''}`;
        if (g.type === 'Polygon') L.polygon(g.rings as L.LatLngExpression[][], { color: '#ffeb3b', weight: 3, fillColor: '#ffeb3b', fillOpacity: 0.12 }).bindTooltip(tip, { sticky: true }).addTo(ly.kml);
        else if (g.type === 'LineString') L.polyline(g.rings[0] as L.LatLngExpression[], { color: '#ffeb3b', weight: 3 }).bindTooltip(tip).addTo(ly.kml);
        else if (g.rings[0]?.[0]) L.circleMarker(g.rings[0][0] as L.LatLngExpression, { radius: 6, color: '#ffeb3b', fillOpacity: 0.9 }).bindTooltip(tip).addTo(ly.kml);
      }
    }
    for (const o of this.overlaps()?.items || []) {
      if (o.kind === 'SAME_BOUNDARY') continue;
      const sel = this.selected() === o;
      for (const poly of o.otherRings || []) L.polygon(poly as L.LatLngExpression[][], { color: sel ? '#ff9800' : '#4fc3f7', weight: sel ? 3 : 2, dashArray: '6 4', fillOpacity: sel ? 0.15 : 0.04 })
        .bindTooltip(`<b>${esc(o.name)}</b><br>${esc(this.label(o.kind))}<br>${o.overlapHa.toFixed(2)} ha common`, { sticky: true }).on('click', () => this.selected.set(o)).addTo(ly.overlaps);
      for (const poly of o.intersection || []) L.polygon(poly as L.LatLngExpression[][], { color: '#e53935', weight: 1, fillColor: '#e53935', fillOpacity: sel ? 0.6 : 0.4 }).addTo(sel ? ly.sel : ly.overlaps);
    }
    const c = this.shown();
    if (c) {
      if (c.accuracy) L.circle([c.lat, c.lng], { radius: c.accuracy, color: '#1e88e5', weight: 1, fillOpacity: 0.1 }).addTo(ly.gps);
      L.circleMarker([c.lat, c.lng], { radius: 7, color: '#fff', weight: 2, fillColor: c.inside ? '#2e7d32' : '#e53935', fillOpacity: 1 })
        .bindTooltip(`Inspector GPS · ${c.inside ? 'inside boundary' : c.distanceM + ' m outside'}`).addTo(ly.gps);
    }
    const sel = this.selected();
    // Bounds from the coordinates themselves: layer bounds need a map that already has a view.
    const pts: L.LatLngTuple[] = [];
    const addRings = (rs: Rings) => rs.forEach((r) => r.forEach((p) => pts.push([p[0], p[1]])));
    for (const f of d.features || []) for (const g of f.geoms || []) addRings(g.rings);
    if (sel) (sel.otherRings || []).forEach(addRings);
    else if (focus) {
      (focus.polygons || []).forEach(addRings);
      (focus.lines || []).forEach((l) => l.forEach((p) => pts.push([p[0], p[1]])));
      if (focus.point) pts.push([focus.point[0], focus.point[1]]);
    } else if (c) pts.push([c.lat, c.lng]);
    const b = L.latLngBounds(pts);
    this.fit = () => {
      if (!this.map) return;
      this.map.invalidateSize();
      if (b.isValid()) this.map.fitBounds(b, { padding: [24, 24], maxZoom: 18 });
      else if (d.centroidLat != null && d.centroidLng != null) this.map.setView([d.centroidLat, d.centroidLng], 14);
      else this.map.setView([22.5, 79], 5);
    };
    // Re-fit only when the KML, selected overlap or GPS point changes, so polling does not reset the user's zoom.
    const key = `${d.uuid}|${sel?.uuid ?? ''}|${focus?.id ?? ''}|${c?.lat ?? ''},${c?.lng ?? ''}`;
    if (key !== this.fitKey) {
      this.fitKey = key;
      this.fit();
      setTimeout(() => this.fit?.(), 50);
    } else this.map.invalidateSize();
  }

  private fit?: () => void;
  private fitKey = '';

  vertexList(rings: Rings): LatLng[] {
    return rings[0] || [];
  }
}

function esc(s: string | null | undefined) {
  return String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!);
}
