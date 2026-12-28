import { KmlDetail, Rings } from '../../../core/models/kml.models';
import { distanceToRings, inPolygon, locate } from './kml-geo';

describe('kml-geo', () => {
  // ~1.1 km square near Sidhi (MP) with a hole in the middle
  const square: Rings = [
    [[24.40, 81.75], [24.40, 81.76], [24.41, 81.76], [24.41, 81.75], [24.40, 81.75]],
    [[24.404, 81.754], [24.404, 81.756], [24.406, 81.756], [24.406, 81.754], [24.404, 81.754]],
  ];
  const doc = { features: [{ props: {}, geoms: [{ type: 'Polygon', rings: square }] }] } as unknown as KmlDetail;

  it('detects inside, hole and outside', () => {
    expect(inPolygon([24.402, 81.752], square)).toBe(true);
    expect(inPolygon([24.405, 81.755], square)).toBe(false);
    expect(inPolygon([24.42, 81.755], square)).toBe(false);
  });

  it('measures metres to the boundary', () => {
    // 0.001 deg of latitude north of the top edge is about 111 m
    const d = distanceToRings([24.411, 81.755], [square[0]]);
    expect(d).toBeGreaterThan(105);
    expect(d).toBeLessThan(117);
  });

  it('locates a point against a KML', () => {
    expect(locate([24.402, 81.752], doc)).toEqual({ inside: true, distanceM: 0 });
    const out = locate([24.411, 81.755], doc);
    expect(out.inside).toBe(false);
    expect(out.distanceM).toBeGreaterThan(100);
  });
});
