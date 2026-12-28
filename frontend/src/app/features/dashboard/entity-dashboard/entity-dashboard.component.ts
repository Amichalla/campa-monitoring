import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { DashboardApi } from '../../../core/services/http/dashboard.api';
import { MonitoringApi } from '../../../core/services/http/monitoring.api';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { EntityDashboardDto, EntitySiteDto, PackageDto } from '../../../core/models/monitoring.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { DEFAULT_HERO_SLIDES, HeroSlide, UiEmptyStateComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent } from '../../../shared/ui';
import { DashboardTopComponent } from '../dashboard-top/dashboard-top.component';

@Component({
  selector: 'app-entity-dashboard',
  imports: [RouterLink, IconComponent, DashboardTopComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent, UiEmptyStateComponent],
  templateUrl: './entity-dashboard.component.html',
  styleUrl: './entity-dashboard.component.scss',
})
export class EntityDashboardComponent implements OnInit {
  auth = inject(AuthService);
  private dash = inject(DashboardApi);
  private monitoring = inject(MonitoringApi);
  private router = inject(Router);
  private toast = inject(ToastService);

  readonly slides: HeroSlide[] = [DEFAULT_HERO_SLIDES[1], DEFAULT_HERO_SLIDES[2], DEFAULT_HERO_SLIDES[0]];
  data = signal<EntityDashboardDto | null>(null);
  error = signal('');
  opening = signal<number | null>(null);
  holder = computed(() => this.auth.role() === 'FACILITATOR');
  awaitingInitiation = computed(() => (this.data()?.packages ?? []).filter((p) => p.actions.includes('INITIATE')));
  openSites = computed(() => (this.data()?.sites ?? []).filter((s) => s.site.status === 'NOT_STARTED' || s.site.status === 'DRAFT'));

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    try {
      this.data.set(await this.dash.entity());
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  hasReport(p: PackageDto, kind: 'mid' | 'final') {
    return kind === 'mid' ? !!p.midTerm : !!p.finalReport;
  }

  canUpload(p: PackageDto, kind: 'mid' | 'final') {
    return p.actions.includes(kind === 'mid' ? 'UPLOAD_MID_TERM' : 'UPLOAD_FINAL');
  }

  async openForm(s: EntitySiteDto) {
    this.opening.set(s.site.id);
    try {
      const r = await this.monitoring.openForm(s.site.id);
      this.router.navigate(['/inspections', r.inspectionId]);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.opening.set(null);
    }
  }
}
