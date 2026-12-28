import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MonitoringApi } from '../../../core/services/http/monitoring.api';
import { ExportImportService } from '../../../core/services/export-import.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { ReportDto } from '../../../core/models/monitoring.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { UiEmptyStateComponent, UiInputComponent, UiPageBannerComponent, UiPanelComponent, UiSelectComponent } from '../../../shared/ui';
import { fileSize } from '../../../shared/utils/format';

/** National / State repository of formal TPM&E reports approved by the State/UT Authority (BRD UC-PL-10). */
@Component({
  selector: 'app-approved-reports',
  imports: [DatePipe, FormsModule, RouterLink, IconComponent, UiPageBannerComponent, UiPanelComponent, UiInputComponent, UiSelectComponent, UiEmptyStateComponent],
  templateUrl: './approved-reports.component.html',
  styleUrl: './approved-reports.component.scss',
})
export class ApprovedReportsComponent implements OnInit {
  private api = inject(MonitoringApi);
  private io = inject(ExportImportService);
  private toast = inject(ToastService);

  readonly fileSize = fileSize;
  readonly types = [{ value: 'MID_TERM', label: 'Mid-term' }, { value: 'FINAL', label: 'Final' }];
  rows = signal<ReportDto[] | null>(null);
  error = signal('');
  q = signal('');
  state = signal<string | null>(null);
  cycle = signal<string | null>(null);
  type = signal<string | null>(null);

  states = computed(() => [...new Set((this.rows() ?? []).map((r) => r.stateName ?? ''))].filter(Boolean).sort());
  cycles = computed(() => [...new Set((this.rows() ?? []).map((r) => r.cycle ?? ''))].filter(Boolean).sort().reverse());
  filtered = computed(() => {
    const q = this.q().trim().toLowerCase();
    return (this.rows() ?? []).filter(
      (r) =>
        (!this.state() || r.stateName === this.state()) &&
        (!this.cycle() || r.cycle === this.cycle()) &&
        (!this.type() || r.type === this.type()) &&
        (!q || `${r.stateName} ${r.fileName} ${r.uploadedByName} ${r.reviewedByName}`.toLowerCase().includes(q)),
    );
  });

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    try {
      this.rows.set(await this.api.approvedReports());
    } catch (e) {
      this.error.set(errorMessage(e));
      this.rows.set([]);
    }
  }

  download(r: ReportDto) {
    this.api.downloadReport(r).catch((e) => this.toast.err(errorMessage(e)));
  }

  export(kind: 'excel' | 'pdf') {
    const t = {
      title: 'Approved TPM&E reports',
      columns: [
        { key: 'stateName', label: 'State/UT' }, { key: 'cycle', label: 'Financial Year' }, { key: 'packageNo', label: 'Package' },
        { key: 'typeLabel', label: 'Report' }, { key: 'version', label: 'Version' }, { key: 'fileName', label: 'File' },
        { key: 'uploadedByName', label: 'Submitted by' }, { key: 'uploadedAt', label: 'Submitted on' },
        { key: 'reviewedByName', label: 'Approved by' }, { key: 'reviewedAt', label: 'Approved on' },
      ],
      rows: this.filtered() as unknown as Record<string, unknown>[],
      pivot: { rows: ['stateName'], cols: ['typeLabel'], values: [{ key: 'id', fn: 'count' as const }] },
    };
    (kind === 'excel' ? this.io.excel(t) : this.io.pdf(t)).catch((e) => this.toast.err(errorMessage(e)));
  }
}
