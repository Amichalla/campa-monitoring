import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DashboardApi } from '../../../core/services/http/dashboard.api';
import { ExportImportService } from '../../../core/services/export-import.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { PackageDto, ReportDto, StateDashboardDto } from '../../../core/models/monitoring.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { HeroSlide, DEFAULT_HERO_SLIDES, UiEmptyStateComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent } from '../../../shared/ui';
import { DashboardTopComponent } from '../dashboard-top/dashboard-top.component';

/** A formal report awaiting the State/UT decision is shown in red (FRS State dashboard note). */
export function reportPending(r: ReportDto | null | undefined): boolean {
  return r?.status === 'UPLOADED';
}

@Component({
  selector: 'app-state-dashboard',
  imports: [RouterLink, IconComponent, DashboardTopComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent, UiEmptyStateComponent],
  templateUrl: './state-dashboard.component.html',
  styleUrl: './state-dashboard.component.scss',
})
export class StateDashboardComponent implements OnInit {
  private dash = inject(DashboardApi);
  private io = inject(ExportImportService);
  private toast = inject(ToastService);

  readonly slides: HeroSlide[] = [DEFAULT_HERO_SLIDES[2], DEFAULT_HERO_SLIDES[0], DEFAULT_HERO_SLIDES[1]];
  readonly pending = reportPending;
  data = signal<StateDashboardDto | null>(null);
  error = signal('');
  rows = computed<PackageDto[]>(() => [...(this.data()?.packages ?? [])].sort((a, b) => b.cycle.localeCompare(a.cycle) || a.packageNo - b.packageNo));

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    try {
      this.data.set(await this.dash.state());
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  canUpdate(p: PackageDto) {
    return p.actions.includes('REVIEW');
  }

  export() {
    this.io.excel({
      title: `${this.data()?.stateName ?? 'State'} TPM&E packages`,
      columns: [
        { key: 'cycle', label: 'Financial Year' }, { key: 'packageLabel', label: 'Package' }, { key: 'statusLabel', label: 'Status' },
        { key: 'entityName', label: 'TPM&E Entity' }, { key: 'siteCount', label: 'Sites' }, { key: 'completed', label: 'Completed' },
        { key: 'unableToVisit', label: 'Unable to Visit' }, { key: 'pending', label: 'Pending' },
      ],
      rows: this.rows() as unknown as Record<string, unknown>[],
      pivot: { rows: ['cycle'], cols: ['statusLabel'], values: [{ key: 'siteCount', fn: 'sum' }] },
    }).catch((e) => this.toast.err(errorMessage(e)));
  }
}
