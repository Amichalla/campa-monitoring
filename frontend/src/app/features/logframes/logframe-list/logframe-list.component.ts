import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { LogFrameApi } from '../../../core/services/http/logframe.api';
import { DialogService } from '../../../core/services/dialog.service';
import { ToastService } from '../../../core/services/toast.service';
import { ExportImportService } from '../../../core/services/export-import.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { LogFrameDto } from '../../../core/models/logframe.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { UiEmptyStateComponent, UiInputComponent, UiPageBannerComponent, UiPanelComponent, UiSelectComponent, UiStatusPillComponent } from '../../../shared/ui';

/** National: catalogue of M&E log frames (activity -> indicators -> score bands -> method -> evidence). */
@Component({
  selector: 'app-logframe-list',
  imports: [DatePipe, FormsModule, RouterLink, IconComponent, UiPageBannerComponent, UiPanelComponent, UiInputComponent, UiSelectComponent, UiStatusPillComponent, UiEmptyStateComponent],
  templateUrl: './logframe-list.component.html',
  styleUrl: './logframe-list.component.scss',
})
export class LogframeListComponent implements OnInit {
  private api = inject(LogFrameApi);
  private dialog = inject(DialogService);
  private toast = inject(ToastService);
  private io = inject(ExportImportService);
  private router = inject(Router);

  rows = signal<LogFrameDto[] | null>(null);
  error = signal('');
  busy = signal(false);
  q = signal('');
  category = signal<string | null>(null);

  categories = computed(() => [...new Set((this.rows() ?? []).map((r) => r.category ?? '').filter(Boolean))].sort());
  filtered = computed(() => {
    const q = this.q().trim().toLowerCase();
    return (this.rows() ?? []).filter(
      (r) => (!this.category() || r.category === this.category()) && (!q || `${r.code} ${r.name} ${r.category}`.toLowerCase().includes(q)),
    );
  });

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    try {
      this.rows.set(await this.api.list());
    } catch (e) {
      this.error.set(errorMessage(e));
      this.rows.set([]);
    }
  }

  async seed() {
    await this.run(async () => {
      const r = await this.api.seed();
      await this.load();
      this.toast.ok(r.created ? `${r.created} standard log frame(s) added from the M&E framework` : 'All standard log frames already exist');
    });
  }

  async duplicate(l: LogFrameDto) {
    await this.run(async () => {
      const full = await this.api.get(l.id);
      const copy = await this.api.create({
        code: `${l.code}-COPY-${Date.now().toString(36).slice(-4).toUpperCase()}`,
        name: `${l.name} (copy)`,
        category: l.category,
        description: l.description,
        definition: full.definition!,
      });
      this.router.navigate(['/logframes', copy.id]);
    });
  }

  async remove(l: LogFrameDto) {
    const ok = await this.dialog.confirm({
      title: 'Delete log frame',
      message: `Delete "${l.code} - ${l.name}"? Published inspection forms already generated from it are kept.`,
      kind: 'danger',
      okText: 'Delete',
    });
    if (!ok) return;
    await this.run(async () => {
      await this.api.remove(l.id);
      await this.load();
      this.toast.ok('Log frame deleted');
    });
  }

  export() {
    this.io
      .excel({
        title: 'M&E log frames',
        columns: [
          { key: 'code', label: 'Code' }, { key: 'name', label: 'Name' }, { key: 'category', label: 'Category' }, { key: 'status', label: 'Status' },
          { key: 'version', label: 'Version' }, { key: 'sectionCount', label: 'Sections' }, { key: 'indicatorCount', label: 'Indicators' },
          { key: 'fieldCount', label: 'Fields' }, { key: 'updatedAt', label: 'Updated' },
        ],
        rows: this.filtered() as unknown as Record<string, unknown>[],
      })
      .catch((e) => this.toast.err(errorMessage(e)));
  }

  private async run(fn: () => Promise<void>) {
    this.busy.set(true);
    try {
      await fn();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
