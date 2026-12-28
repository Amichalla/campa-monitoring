import {
  ChangeDetectionStrategy, Component, ElementRef, OnDestroy, effect, inject, input, signal, viewChild,
} from '@angular/core';
import { ThemeService } from '../../../core/i18n/theme.service';

export type ChartKind = 'pie' | 'donut' | 'bar' | 'column' | 'stacked' | 'line' | 'spline' | 'area';

export interface ChartSeries {
  name: string;
  data: (number | null)[];
}

export interface ChartSpec {
  kind: ChartKind;
  categories: string[];
  series: ChartSeries[];
  unit?: string;
  title?: string;
  /** Show values as percentages (0-100) on the axis. */
  pct?: boolean;
}

/** Heritage palette: forest green, antique gold, terracotta, slate, olive, maroon … */
export const CHART_PALETTE = ['#1b5e36', '#b8892b', '#a5502a', '#3d5a80', '#6b7f2a', '#7a2e3a', '#2f7f7a', '#8a6d3b', '#55606e', '#c27c0e'];

/** Builds Highcharts options for a spec; pure so it can be unit-tested without a DOM. */
export function buildChartOptions(spec: ChartSpec, dark: boolean): Record<string, any> {
  const text = dark ? '#e7e2d3' : '#2b2a26';
  const grid = dark ? 'rgba(255,255,255,.08)' : 'rgba(60,50,30,.10)';
  const pie = spec.kind === 'pie' || spec.kind === 'donut';
  const fmt = spec.pct ? '{value}%' : '{value}';
  const valueSuffix = spec.pct ? '%' : spec.unit ? ' ' + spec.unit : '';
  const type = spec.kind === 'donut' ? 'pie' : spec.kind === 'stacked' ? 'column' : spec.kind;
  const series = pie
    ? [{
        type: 'pie',
        name: spec.series[0]?.name ?? '',
        innerSize: spec.kind === 'donut' ? '58%' : undefined,
        data: spec.categories.map((c, i) => ({ name: c, y: spec.series[0]?.data[i] ?? 0 })),
      }]
    : spec.series.map((s) => ({ type, name: s.name, data: s.data }));
  return {
    chart: {
      backgroundColor: 'transparent',
      style: { fontFamily: 'inherit' },
      spacing: [12, 8, 8, 8],
      animation: { duration: 450 },
    },
    colors: CHART_PALETTE,
    title: { text: spec.title ?? undefined, style: { color: text, fontSize: '14px', fontWeight: '600' } },
    credits: { enabled: false },
    accessibility: { enabled: true, description: spec.title },
    legend: {
      enabled: pie || spec.series.length > 1,
      itemStyle: { color: text, fontWeight: '500' },
      itemHoverStyle: { color: CHART_PALETTE[1] },
    },
    tooltip: { valueSuffix, valueDecimals: spec.pct ? 1 : undefined, shared: !pie && spec.series.length > 1 },
    xAxis: pie ? undefined : {
      categories: spec.categories,
      labels: { style: { color: text } },
      lineColor: grid,
      tickColor: grid,
    },
    yAxis: pie ? undefined : {
      title: { text: null },
      labels: { format: fmt, style: { color: text } },
      gridLineColor: grid,
      gridLineDashStyle: 'Dash',
      max: spec.pct ? 100 : undefined,
    },
    plotOptions: {
      series: { borderWidth: 0, borderRadius: 3 },
      column: { stacking: spec.kind === 'stacked' ? 'normal' : undefined, groupPadding: 0.12 },
      pie: {
        allowPointSelect: true,
        cursor: 'pointer',
        borderColor: dark ? '#1a201c' : '#fffdf6',
        borderWidth: 2,
        dataLabels: {
          enabled: true,
          format: spec.pct ? '<b>{point.name}</b>: {point.y:.1f}%' : '<b>{point.name}</b>: {point.percentage:.1f}%',
          style: { color: text, textOutline: 'none', fontWeight: '500' },
        },
      },
    },
    exporting: { enabled: true, buttons: { contextButton: { menuItems: ['viewFullscreen', 'printChart', 'separator', 'downloadPNG', 'downloadSVG', 'downloadPDF'] } } },
    series,
  };
}

let loader: Promise<any> | null = null;

/** Highcharts is loaded on demand so it only weighs on pages that draw charts. */
export function loadHighcharts(): Promise<any> {
  return (loader ??= (async () => {
    const mod: any = await import('highcharts');
    const H = mod.default ?? mod;
    await import('highcharts/modules/exporting');
    await import('highcharts/modules/offline-exporting');
    await import('highcharts/modules/accessibility');
    return H;
  })());
}

/**
 * Highcharts wrapper - <app-hc-chart [spec]="{ kind: 'donut', categories, series }" [height]="300" />
 * Redraws on spec or theme change; disposes the chart on destroy.
 */
@Component({
  selector: 'app-hc-chart',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div #host class="hc-host" [style.height.px]="height()" role="img" [attr.aria-label]="spec().title || 'Chart'"></div>
    @if (failed()) {
      <p class="hc-fail">Chart could not be loaded.</p>
    }
  `,
  styles: [`
    :host { display: block; position: relative; }
    .hc-host { width: 100%; }
    .hc-fail { position: absolute; inset: 0; display: grid; place-items: center; color: var(--muted, #777); margin: 0; }
  `],
})
export class HcChartComponent implements OnDestroy {
  private theme = inject(ThemeService);
  private host = viewChild.required<ElementRef<HTMLDivElement>>('host');

  readonly spec = input.required<ChartSpec>();
  readonly height = input(300);
  readonly failed = signal(false);
  private chart: any = null;

  constructor() {
    effect(() => {
      const spec = this.spec();
      const dark = this.theme.theme() === 'dark';
      const el = this.host().nativeElement;
      void this.draw(el, spec, dark);
    });
  }

  private async draw(el: HTMLElement, spec: ChartSpec, dark: boolean) {
    try {
      const H = await loadHighcharts();
      this.chart?.destroy();
      this.chart = H.chart(el, buildChartOptions(spec, dark));
    } catch {
      this.failed.set(true);
    }
  }

  ngOnDestroy(): void {
    this.chart?.destroy();
    this.chart = null;
  }
}
