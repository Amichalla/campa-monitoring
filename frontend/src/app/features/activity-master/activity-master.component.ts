import { Component, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MasterApi } from '../../core/services/http/master.api';
import { LogFrameApi } from '../../core/services/http/logframe.api';
import { ToastService } from '../../core/services/toast.service';
import { errorMessage } from '../../core/interceptors/auth.interceptor';
import { CampaActivity } from '../../core/models/master.models';
import { LogFrameDto } from '../../core/models/logframe.models';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { ActivityPickerComponent } from '../../shared/components/activity-picker/activity-picker.component';
import { UiPageBannerComponent, UiPanelComponent, UiSelectComponent } from '../../shared/ui';

/**
 * National: map CAMPA activities (Heading → Sub-activity → Work type → Activity) to log-frame forms.
 * Every activity row of an APO work opens the form of the log frame mapped here.
 */
@Component({
  selector: 'app-activity-master',
  imports: [FormsModule, RouterLink, IconComponent, ActivityPickerComponent, UiPageBannerComponent, UiPanelComponent, UiSelectComponent],
  template: `
    <app-ui-page-banner heading="Activity ↔ form mapping" subtitle="Each CAMPA activity opens the inspection form of the log frame mapped to it" icon="network">
      <button class="btn sm outline" [disabled]="busy()" (click)="syncHierarchy()"><app-icon name="refresh" [size]="16" /> Sync State/Circle/Division</button>
      <button class="btn sm outline" [disabled]="busy()" (click)="syncActivities()"><app-icon name="refresh" [size]="16" /> Sync activities</button>
      <a class="btn sm primary" routerLink="/logframes"><app-icon name="layout-list" [size]="16" /> Log frames</a>
    </app-ui-page-banner>

    <app-ui-panel heading="1. Choose the log-frame form" icon="layout-list">
      <div class="target">
        <app-ui-select [options]="lfOptions()" placeholder="Select a log frame" [ngModel]="logframeId()" (ngModelChange)="logframeId.set($event)" />
        @if (current(); as lf) {
          <p class="muted small">{{ lf.code }} · {{ lf.sectionCount }} sections · {{ lf.fieldCount }} fields ·
            <b>{{ lf.linkedActivityCount || 0 }}</b> activities mapped
            <a [routerLink]="['/logframes', lf.id]">Open designer</a></p>
        }
      </div>
    </app-ui-panel>

    <app-ui-panel heading="2. Pick activities" icon="sprout">
      <p class="muted small">A form is built <b>once per activity</b>. Activities that already have a form are locked; it is assigned automatically to every APO work containing that activity. To replace it, clear the log frame above and unmap the activity first.</p>
      <app-activity-picker [currentLogframeId]="logframeId()" [lockLinked]="!!logframeId()" [actionLabel]="logframeId() ? 'Map to selected form' : 'Unmap selected'" (picked)="apply($event)" />
    </app-ui-panel>
  `,
  styles: [`.target { display: grid; gap: .4rem; max-width: 640px; } .target a { margin-left: .4rem; }`],
})
export class ActivityMasterComponent implements OnInit {
  private master = inject(MasterApi);
  private lfApi = inject(LogFrameApi);
  private toast = inject(ToastService);
  private picker = viewChild(ActivityPickerComponent);

  readonly logframes = signal<LogFrameDto[]>([]);
  readonly logframeId = signal<number | null>(null);
  readonly busy = signal(false);
  readonly lfOptions = computed(() => this.logframes().map((l) => ({ value: l.id, label: `${l.code} — ${l.name}`, hint: l.publishedVersion ? 'published' : 'draft' })));
  readonly current = computed(() => this.logframes().find((l) => l.id === this.logframeId()));

  async ngOnInit() {
    await this.loadLf();
  }

  private async loadLf() {
    this.logframes.set(await this.lfApi.list().catch(() => []));
  }

  async apply(rows: CampaActivity[]) {
    if (!rows.length) return;
    this.busy.set(true);
    try {
      await this.master.bind(rows.map((r) => r.id), this.logframeId());
      this.toast.ok(`${rows.length} activit${rows.length === 1 ? 'y' : 'ies'} ${this.logframeId() ? 'mapped' : 'unmapped'}`);
      await Promise.all([this.loadLf(), this.picker()?.load()]);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async syncHierarchy() {
    await this.run(() => this.master.syncHierarchy());
  }

  async syncActivities() {
    await this.run(() => this.master.syncActivities());
  }

  private async run(fn: () => Promise<{ message: string }>) {
    this.busy.set(true);
    try {
      this.toast.ok((await fn()).message);
      await this.picker()?.load();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
