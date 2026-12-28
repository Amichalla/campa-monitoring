import { buildChartOptions } from './hc-chart.component';

describe('buildChartOptions', () => {
  const spec = { kind: 'donut' as const, categories: ['A', 'B'], series: [{ name: 'Works', data: [3, 7] }] };

  it('maps a donut to a pie series with an inner size', () => {
    const o = buildChartOptions(spec, false);
    expect(o['series'][0].type).toBe('pie');
    expect(o['series'][0].innerSize).toBe('58%');
    expect(o['series'][0].data).toEqual([{ name: 'A', y: 3 }, { name: 'B', y: 7 }]);
    expect(o['xAxis']).toBeUndefined();
  });

  it('builds stacked columns with categories and percentage axis', () => {
    const o = buildChartOptions({ ...spec, kind: 'stacked', pct: true, series: [{ name: 'X', data: [1, 2] }, { name: 'Y', data: [3, 4] }] }, true);
    expect(o['series'].map((s: any) => s.type)).toEqual(['column', 'column']);
    expect(o['plotOptions'].column.stacking).toBe('normal');
    expect(o['xAxis'].categories).toEqual(['A', 'B']);
    expect(o['yAxis'].max).toBe(100);
    expect(o['legend'].enabled).toBe(true);
  });
});
