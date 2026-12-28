import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { MonitoringApi } from '../../../core/services/http/monitoring.api';
import { ExportImportService } from '../../../core/services/export-import.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { PackageDto } from '../../../core/models/monitoring.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import {
  UiEmptyStateComponent, UiInputComponent, UiPageBannerComponent, UiPanelComponent, UiSelectComponent, UiStatusPillComponent,
} from '../../../shared/ui';

export function progress(p: Pick<PackageDto, 'siteCount' | 'completed' | 'unableToVisit'>): number {
  return p.siteCount ? Math.round(((p.completed + p.unableToVisit) * 100) / p.siteCount) : 0;
}

@Component({
  selector: 'app-package-list',
  imports: [
    DatePipe, FormsModule, RouterLink, IconComponent, UiPageBannerComponent, UiPanelComponent, UiSelectComponent, UiInputComponent,
    UiStatusPillComponent, UiEmptyStateComponent,
  ],
  templateUrl: './package-list.component.html',
  styleUrl: './package-list.component.scss',
})
export class PackageListComponent implements OnInit {
  auth = inject(AuthService);
  private api = inject(MonitoringApi);
  private io = inject(ExportImportService);
  private toast = inject(ToastService);

  readonly progress = progress;
  rows = signal<PackageDto[] | null>(null);
  error = signal('');
  q = signal('');
  state = signal<string | null>(null);
  cycle = signal<string | null>(null);
  status = signal<string | null>(null);

  states = computed(() => [...new Set((this.rows() ?? []).map((p) => p.stateName))].sort());
  cycles = computed(() => [...new Set((this.rows() ?? []).map((p) => p.cycle))].sort().reverse());
  statuses = computed(() => {
    const m = new Map<string, string>();
    for (const p of this.rows() ?? []) m.set(p.status, p.statusLabel);
    return [...m.entries()].map(([value, label]) => ({ value, label }));
  });
  filtered = computed(() => {
    const q = this.q().trim().toLowerCase();
    return (this.rows() ?? []).filter(
      (p) =>
        (!this.state() || p.stateName === this.state()) &&
        (!this.cycle() || p.cycle === this.cycle()) &&
        (!this.status() || p.status === this.status()) &&
        (!q || `${p.packageLabel} ${p.stateName} ${p.entityName} ${p.statusLabel}`.toLowerCase().includes(q)),
    );
  });

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    try {
      this.rows.set(await this.api.packages());
    } catch (e) {
      this.error.set(errorMessage(e));
      this.rows.set([]);
    }
  }

  export(kind: 'excel' | 'pdf' | 'csv') {
    const t = {
      title: 'TPM&E monitoring packages',
      columns: [
        { key: 'stateName', label: 'State/UT' }, { key: 'cycle', label: 'Financial Year' }, { key: 'packageLabel', label: 'Package' },
        { key: 'entityName', label: 'TPM&E Entity' }, { key: 'statusLabel', label: 'Status' }, { key: 'siteCount', label: 'Sites' },
        { key: 'completed', label: 'Completed' }, { key: 'unableToVisit', label: 'Unable to Visit' }, { key: 'pending', label: 'Pending' },
        { key: 'selectionDate', label: 'Selection date' },
      ],
      rows: this.filtered() as unknown as Record<string, unknown>[],
      pivot: { rows: ['stateName'], cols: ['statusLabel'], values: [{ key: 'siteCount', fn: 'sum' as const }] },
    };
    if (kind === 'csv') {
      this.io.csv(t);
      return;
    }
    (kind === 'excel' ? this.io.excel(t) : this.io.pdf(t)).catch((e) => this.toast.err(errorMessage(e)));
  }
}
