import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../../core/services/auth.service';
import { DialogService } from '../../core/services/dialog.service';
import { ToastService } from '../../core/services/toast.service';
import { errorMessage } from '../../core/interceptors/auth.interceptor';
import { PendingWork, TeamMember, TeamWorkApi, WorkHistory } from '../../core/services/http/team-work.api';
import { auditActionLabel } from '../../core/models/assignment.models';
import { IconComponent } from '../../shared/components/icon/icon.component';
import {
  UiEmptyStateComponent, UiModalComponent, UiPageBannerComponent, UiPanelComponent, UiStatCardComponent, UiStatusPillComponent,
} from '../../shared/ui';

/**
 * Team work: the Portal Facilitator blocks / re-enables Field Enumerators; the Team Lead (own team) or the Facilitator
 * reassigns a blocked enumerator's pending works to one or more active enumerators. History comes from the audit trail.
 */
@Component({
  selector: 'app-team-work',
  imports: [DatePipe, FormsModule, IconComponent, UiPageBannerComponent, UiPanelComponent, UiStatCardComponent, UiStatusPillComponent,
    UiEmptyStateComponent, UiModalComponent],
  templateUrl: './team-work.component.html',
  styleUrl: './team-work.component.scss',
})
export class TeamWorkComponent implements OnInit {
  private api = inject(TeamWorkApi);
  private dialog = inject(DialogService);
  private toast = inject(ToastService);
  auth = inject(AuthService);

  members = signal<TeamMember[] | null>(null);
  error = signal('');
  filter = signal<'all' | 'blocked' | 'pending'>('all');
  q = signal('');
  busy = signal(false);
  actionLabel = auditActionLabel;

  canBlock = computed(() => this.auth.has('FACILITATOR', 'NATIONAL_ADMIN'));

  stats = computed(() => {
    const m = this.members() ?? [];
    return {
      total: m.length,
      active: m.filter((x) => x.active).length,
      blocked: m.filter((x) => !x.active).length,
      awaiting: m.filter((x) => !x.active).reduce((s, x) => s + x.pendingWorks, 0),
    };
  });

  shown = computed(() => {
    const q = this.q().trim().toLowerCase();
    return (this.members() ?? []).filter((m) => {
      if (this.filter() === 'blocked' && m.active) return false;
      if (this.filter() === 'pending' && (m.active || !m.pendingWorks)) return false;
      if (!q) return true;
      return [m.fullName, m.username, m.divisionName, m.teamLeadName].some((v) => (v ?? '').toLowerCase().includes(q));
    });
  });

  // Reassignment modal state
  from = signal<TeamMember | null>(null);
  pending = signal<PendingWork[] | null>(null);
  targets = signal<TeamMember[]>([]);
  pickedSites = signal<Set<number>>(new Set());
  pickedTargets = signal<Set<number>>(new Set());
  reason = '';

  // History modal state
  historyOf = signal<TeamMember | null>(null);
  history = signal<WorkHistory[] | null>(null);

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    try {
      this.members.set(await this.api.members());
    } catch (e) {
      this.error.set(errorMessage(e));
      this.members.set([]);
    }
  }

  async block(m: TeamMember) {
    const reason = await this.dialog.prompt(
      {
        title: `Block ${m.fullName}?`,
        message: 'The login stops working at once. Pending works stay on record and the Team Lead can reassign them to other Field Enumerators.',
        kind: 'danger',
        okText: 'Block',
      },
      { label: 'Reason for blocking', multiline: true, required: true, validate: (v) => (v.trim().length < 5 ? 'Enter at least 5 characters' : null) },
    );
    if (!reason) return;
    this.busy.set(true);
    try {
      await this.api.block(m.id, reason.trim());
      this.toast.ok(`${m.fullName} blocked`);
      await this.load();
      const updated = this.members()?.find((x) => x.id === m.id);
      if (updated?.pendingWorks && (await this.dialog.confirm({
        title: 'Reassign pending work now?',
        message: `${m.fullName} holds ${updated.pendingWorks} pending work(s). Reassign them to other Field Enumerators now?`,
        kind: 'info',
        okText: 'Reassign now',
        cancelText: 'Later',
      }))) await this.openReassign(updated);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async unblock(m: TeamMember) {
    const ok = await this.dialog.confirm({
      title: `Re-enable ${m.fullName}?`,
      message: 'The enumerator can log in again and joins the pool of the packages running now; unassigned works are distributed automatically.',
      kind: 'info',
      okText: 'Re-enable',
    });
    if (!ok) return;
    this.busy.set(true);
    try {
      const r = await this.api.unblock(m.id);
      this.toast.ok(`${m.fullName} re-enabled` + (r.works ? ` - ${r.works} work(s) distributed` : ''));
      await this.load();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async openReassign(m: TeamMember) {
    this.from.set(m);
    this.pending.set(null);
    this.targets.set([]);
    this.pickedSites.set(new Set());
    this.pickedTargets.set(new Set());
    this.reason = m.active ? '' : `${m.fullName} blocked` + (m.blockedReason ? `: ${m.blockedReason}` : '');
    try {
      const [p, t] = await Promise.all([this.api.pending(m.id), this.api.targets(m.id)]);
      this.pending.set(p);
      this.targets.set(t);
      this.pickedSites.set(new Set(p.map((x) => x.siteId)));
    } catch (e) {
      this.toast.err(errorMessage(e));
      this.from.set(null);
    }
  }

  toggle(set: 'sites' | 'targets', id: number) {
    const s = set === 'sites' ? this.pickedSites : this.pickedTargets;
    const next = new Set(s());
    if (next.has(id)) next.delete(id);
    else next.add(id);
    s.set(next);
  }

  toggleAllSites() {
    const all = this.pending() ?? [];
    this.pickedSites.set(this.pickedSites().size === all.length ? new Set() : new Set(all.map((x) => x.siteId)));
  }

  toggleAllTargets() {
    const all = this.targets();
    this.pickedTargets.set(this.pickedTargets().size === all.length ? new Set() : new Set(all.map((x) => x.id)));
  }

  /** Preview of how the selected works will be shared (the server balances by current load). */
  share = computed(() => {
    const n = this.pickedSites().size;
    const t = this.pickedTargets().size;
    if (!n || !t) return '';
    if (t === 1) return `All ${n} work(s) go to the selected enumerator.`;
    return `${n} work(s) shared among ${t} enumerators by current load - the least-loaded enumerator gets the next work.`;
  });

  async reassign() {
    const m = this.from();
    if (!m) return;
    this.busy.set(true);
    try {
      const r = await this.api.reassign({
        fromUserId: m.id,
        siteIds: [...this.pickedSites()],
        toUserIds: [...this.pickedTargets()],
        reason: this.reason.trim() || undefined,
      });
      this.from.set(null);
      await this.dialog.alert({
        title: 'Work reassigned',
        message: `${r.works} work(s) / ${r.forms} form(s) moved from ${m.fullName}.`,
        items: r.to.map((x) => `${x.toUserName}: ${x.works} work(s), ${x.forms} form(s)`),
        kind: 'success',
      });
      await this.load();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async openHistory(m: TeamMember) {
    this.historyOf.set(m);
    this.history.set(null);
    try {
      this.history.set(await this.api.history(m.id));
    } catch (e) {
      this.toast.err(errorMessage(e));
      this.history.set([]);
    }
  }
}
