import { Component, computed, inject, input, output } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { CampaWork, WorkActivityForm } from '../../../core/models/models';
import { AuthService } from '../../../core/services/auth.service';
import { IconComponent } from '../icon/icon.component';

const DONE = new Set(['SUBMITTED', 'VERIFIED', 'APPROVED']);

/** PARIVESH APO activity table: same columns as the CAMPA progress screen, optionally with a per-activity form column. */
@Component({
  selector: 'app-work-activities',
  imports: [DecimalPipe, RouterLink, IconComponent],
  templateUrl: './work-activities.component.html',
  styleUrl: './work-activities.component.scss',
})
export class WorkActivitiesComponent {
  work = input<CampaWork | null | undefined>(null);
  /** Inspection answers, to show the verified-on-ground column. */
  verified = input<Record<string, any> | null>(null);
  /** Per-activity log-frame forms; when set, a "Form" column is shown. */
  forms = input<WorkActivityForm[] | null>(null);
  /** Whether the user may start/continue an activity inspection. */
  canOpen = input(false);
  /** Seq of the activity whose form is being opened (spinner). */
  opening = input<number | null>(null);
  /** Emits the 1-based activity seq to open. */
  openForm = output<number>();
  /** 1-based activity this inspection covers: highlighted, other rows dimmed. */
  focus = input<number | null>(null);
  /** Current user, to tell "Continue" (own draft) from "View" (someone else's). */
  meId = input<number | null>(null);
  /** Button text for activities not yet inspected (e.g. "Start" or "Assign"). */
  assignLabel = input('Start inspection');
  /** Field view: only activity name, description and physical target (no reported progress / amounts). */
  targetsOnlyIn = input<boolean | null>(null, { alias: 'targetsOnly' });
  private auth = inject(AuthService);
  targetsOnly = computed(() => this.targetsOnlyIn() ?? this.auth.isTpme());
  protected Infinity = Infinity;

  private formBySeq = computed(() => new Map((this.forms() || []).map((f) => [f.seq, f])));
  progress = computed(() => {
    const list = this.forms() || [];
    const done = list.filter((f) => f.status === 'APPROVED').length;
    return { done, total: list.length, pct: list.length ? Math.round((done * 100) / list.length) : 0 };
  });

  form(i: number) {
    return this.formBySeq().get(i + 1);
  }

  isDone(f: WorkActivityForm | undefined) {
    return !!f?.status && DONE.has(f.status);
  }

  colspan() {
    return (this.targetsOnly() ? 4 : 9) + (this.verified() ? 1 : 0) + (this.forms() ? 1 : 0);
  }

  private totals = computed(() => {
    const t: Record<string, number> = {};
    for (const a of this.work()?.activities || []) for (const k of ['quantity', 'approvedPhysical', 'costing', 'fundNational', 'utilisedFund'])
      t[k] = (t[k] || 0) + (((a as any)[k] as number) || 0);
    return t;
  });

  sum(k: string) {
    return this.totals()[k] || 0;
  }
}
