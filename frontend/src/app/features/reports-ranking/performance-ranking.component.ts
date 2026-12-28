import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../../core/services/auth.service';
import { errorMessage } from '../../core/interceptors/auth.interceptor';
import { PerformanceReport, ReportFilter, ReportGroupBy, ReportRow, TeamWorkApi } from '../../core/services/http/team-work.api';
import { UiEmptyStateComponent, UiPageBannerComponent, UiPanelComponent, UiStatCardComponent } from '../../shared/ui';

/**
 * Performance report and ranking: National sees every State/UT, a State/UT authority its own, a Portal Facilitator its own work.
 * Rows can be grouped by Monitoring Entity, State/UT, activity, year, division or Field Enumerator; the best five and the
 * lowest five are highlighted.
 */
@Component({
  selector: 'app-performance-ranking',
  imports: [DecimalPipe, FormsModule, UiPageBannerComponent, UiPanelComponent, UiStatCardComponent, UiEmptyStateComponent],
  templateUrl: './performance-ranking.component.html',
  styleUrl: './performance-ranking.component.scss',
})
export class PerformanceRankingComponent implements OnInit {
  private api = inject(TeamWorkApi);
  auth = inject(AuthService);

  report = signal<PerformanceReport | null>(null);
  loading = signal(false);
  error = signal('');
  f: ReportFilter = { groupBy: 'FACILITATOR' };

  isNational = computed(() => this.auth.has('NATIONAL_ADMIN', 'CEO'));

  groups = computed<{ value: ReportGroupBy; label: string }[]>(() => [
    { value: 'FACILITATOR', label: 'Monitoring Entity / Facilitator' },
    ...(this.isNational() ? [{ value: 'STATE' as ReportGroupBy, label: 'State/UT' }] : []),
    { value: 'ACTIVITY', label: 'Activity' },
    { value: 'YEAR', label: 'Year' },
    { value: 'DIVISION', label: 'Division' },
    { value: 'ENUMERATOR', label: 'Field Enumerator' },
  ]);

  groupLabel = computed(() => this.groups().find((g) => g.value === this.report()?.groupBy)?.label ?? '');

  ngOnInit() {
    this.load();
  }

  async load() {
    this.loading.set(true);
    this.error.set('');
    try {
      this.report.set(await this.api.report(this.f));
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.loading.set(false);
    }
  }

  reset() {
    this.f = { groupBy: this.f.groupBy };
    this.load();
  }

  tone(r: ReportRow): string {
    const i = r.performanceIndex;
    return i >= 70 ? 'good' : i >= 40 ? 'mid' : 'low';
  }
}
