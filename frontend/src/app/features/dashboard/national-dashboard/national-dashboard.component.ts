import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { DashboardApi } from '../../../core/services/http/dashboard.api';
import { MonitoringApi } from '../../../core/services/http/monitoring.api';
import { ExportImportService } from '../../../core/services/export-import.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { NationalDashboardDto, PackageDto, ReportDto } from '../../../core/models/monitoring.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { IndiaTileMapComponent, TileDatum } from '../../../shared/components/india-tile-map/india-tile-map.component';
import { UiEmptyStateComponent, UiPageBannerComponent, UiPanelComponent, UiSelectComponent, UiStatusPillComponent } from '../../../shared/ui';
import { DashboardTopComponent } from '../dashboard-top/dashboard-top.component';

export function bandOf(pct: number): number {
  if (pct >= 75) return 3;
  if (pct >= 50) return 2;
  if (pct >= 25) return 1;
  return 0;
}

/** State-wise coverage of selected sites (Completed + Unable to Visit) from the visible packages. */
export function stateCoverage(packages: PackageDto[]): TileDatum[] {
  const by = new Map<string, { sel: number; done: number; n: number }>();
  for (const p of packages) {
    const a = by.get(p.stateName) ?? { sel: 0, done: 0, n: 0 };
    a.sel += p.siteCount;
    a.done += p.completed + p.unableToVisit;
    a.n++;
    by.set(p.stateName, a);
  }
  return [...by.entries()].map(([name, a]) => {
    const percent = a.sel ? Math.round((a.done * 1000) / a.sel) / 10 : 0;
    return { name, percent, band: a.sel ? bandOf(percent) : -1, detail: `${a.done}/${a.sel} sites, ${a.n} package(s)` };
  });
}

interface StatusRow {
  stateName: string;
  cycle: string;
  packages: PackageDto[];
}

@Component({
  selector: 'app-national-dashboard',
  imports: [
    DatePipe, FormsModule, RouterLink, IconComponent, IndiaTileMapComponent, DashboardTopComponent,
    UiPageBannerComponent, UiPanelComponent, UiSelectComponent, UiStatusPillComponent, UiEmptyStateComponent,
  ],
  templateUrl: './national-dashboard.component.html',
  styleUrl: './national-dashboard.component.scss',
})
export class NationalDashboardComponent implements OnInit {
  private dash = inject(DashboardApi);
  private monitoring = inject(MonitoringApi);
  private io = inject(ExportImportService);
  private toast = inject(ToastService);

  /** Every KPI card opens its State / circle / division / year drill-down. */
  readonly cardLinks: Record<string, string> = Object.fromEntries(
    ['projects', 'funds', 'utilised', 'area', 'states', 'inspections'].map((k) => [k, '/dashboard/details/' + k]),
  );

  data = signal<NationalDashboardDto | null>(null);
  error = signal('');
  cycle = signal<string | null>(null);
  state = signal<string | null>(null);

  cycles = computed(() => [...new Set((this.data()?.packages ?? []).map((p) => p.cycle))].sort().reverse());
  packages = computed(() => (this.data()?.packages ?? []).filter((p) => !this.cycle() || p.cycle === this.cycle()));
  coverage = computed(() => {
    const fromPackages = stateCoverage(this.packages());
    const known = new Set(fromPackages.map((d) => d.name.toUpperCase()));
    const rest = (this.data()?.states ?? []).filter((s) => !known.has((s.stateName || '').toUpperCase()))
      .map((s) => ({ name: s.stateName, band: -1, percent: null, detail: `${s.works} APO works` }));
    return [...fromPackages, ...rest];
  });
  reports = computed(() =>
    (this.data()?.approvedReports ?? []).filter((r) => (!this.cycle() || r.cycle === this.cycle()) && (!this.state() || r.stateName === this.state())),
  );
  statusRows = computed<StatusRow[]>(() => {
    const m = new Map<string, StatusRow>();
    for (const p of this.packages()) {
      if (this.state() && p.stateName !== this.state()) continue;
      const k = p.stateName + '|' + p.cycle;
      if (!m.has(k)) m.set(k, { stateName: p.stateName, cycle: p.cycle, packages: [] });
      m.get(k)!.packages.push(p);
    }
    return [...m.values()].sort((a, b) => a.stateName.localeCompare(b.stateName) || b.cycle.localeCompare(a.cycle));
  });

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    try {
      this.data.set(await this.dash.national());
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  pickState(d: TileDatum) {
    this.state.set(this.state() === d.name ? null : d.name);
  }

  download(r: ReportDto) {
    this.monitoring.downloadReport(r).catch((e) => this.toast.err(errorMessage(e)));
  }

  exportReports(kind: 'excel' | 'pdf') {
    const t = {
      title: 'Approved TPM&E Reports',
      columns: [
        { key: 'cycle', label: 'Financial Year' }, { key: 'stateName', label: 'State/UT' }, { key: 'packageNo', label: 'Package' },
        { key: 'typeLabel', label: 'Report' }, { key: 'version', label: 'Version' }, { key: 'reviewedByName', label: 'Approved by' },
        { key: 'reviewedAt', label: 'Approved on' },
      ],
      rows: this.reports() as unknown as Record<string, unknown>[],
      pivot: { rows: ['stateName'], cols: ['typeLabel'], values: [{ key: 'version', fn: 'count' as const }] },
    };
    (kind === 'excel' ? this.io.excel(t) : this.io.pdf(t)).catch((e) => this.toast.err(errorMessage(e)));
  }

  exportStatus() {
    this.io.excel({
      title: 'TPM&E Package Status',
      columns: [
        { key: 'stateName', label: 'State/UT' }, { key: 'cycle', label: 'Financial Year' }, { key: 'packageLabel', label: 'Package' },
        { key: 'statusLabel', label: 'Status' }, { key: 'entityName', label: 'TPM&E Entity' }, { key: 'siteCount', label: 'Sites' },
        { key: 'completed', label: 'Completed' }, { key: 'unableToVisit', label: 'Unable to Visit' }, { key: 'pending', label: 'Pending' },
      ],
      rows: this.packages() as unknown as Record<string, unknown>[],
      pivot: { rows: ['stateName'], cols: ['statusLabel'], values: [{ key: 'siteCount', fn: 'sum' }] },
    }).catch((e) => this.toast.err(errorMessage(e)));
  }
}
