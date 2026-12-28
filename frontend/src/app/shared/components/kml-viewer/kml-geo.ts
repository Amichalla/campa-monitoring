import { KmlDetail, LatLng, Rings } from '../../../core/models/kml.models';

const R = 6371008.8;
const rad = (d: number) => (d * Math.PI) / 180;

/** Ray casting on a [lat, lng] ring. */
function inRing(p: LatLng, ring: LatLng[]): boolean {
  let inside = false;
  for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    const [yi, xi] = ring[i];
    const [yj, xj] = ring[j];
    if (yi > p[0] !== yj > p[0] && p[1] < ((xj - xi) * (p[0] - yi)) / (yj - yi) + xi) inside = !inside;
  }
  return inside;
}

/** Inside the outer ring and outside every hole. */
export function inPolygon(p: LatLng, rings: Rings): boolean {
  if (!rings.length || !inRing(p, rings[0])) return false;
  return !rings.slice(1).some((h) => inRing(p, h));
}

/** Metres from p to segment a-b (local equirectangular projection, accurate at site scale). */
function segDist(p: LatLng, a: LatLng, b: LatLng): number {
  const k = Math.cos(rad(p[0]));
  const ax = rad(a[1] - p[1]) * k * R, ay = rad(a[0] - p[0]) * R;
  const bx = rad(b[1] - p[1]) * k * R, by = rad(b[0] - p[0]) * R;
  const dx = bx - ax, dy = by - ay;
  const len = dx * dx + dy * dy;
  const t = len ? Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len)) : 0;
  return Math.hypot(ax + t * dx, ay + t * dy);
}

export function distanceToRings(p: LatLng, rings: Rings): number {
  let best = Infinity;
  for (const r of rings) {
    if (r.length === 1) best = Math.min(best, segDist(p, r[0], r[0]));
    for (let i = 1; i < r.length; i++) best = Math.min(best, segDist(p, r[i - 1], r[i]));
  }
  return best;
}

/** Every polygon, line or point of a KML file. */
export function shapes(d: KmlDetail): { type: string; rings: Rings }[] {
  return (d.features || []).flatMap((f) => f.geoms || []);
}

/** Whether a GPS point is inside the KML boundary and, if not, how far away it is in metres (0 when inside). */
export function locate(p: LatLng, d: KmlDetail): { inside: boolean; distanceM: number } {
  let inside = false;
  let dist = Infinity;
  for (const g of shapes(d)) {
    if (g.type === 'Polygon' && inPolygon(p, g.rings)) inside = true;
    dist = Math.min(dist, distanceToRings(p, g.rings));
  }
  return { inside, distanceM: inside ? 0 : Number.isFinite(dist) ? Math.round(dist) : -1 };
}
