import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe, NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ApoApi } from '../../../core/services/http/apo.api';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import {
  ActivityTypeOption, ApoOption, CombinationView, ExclusionView, PreviewResponse, PreviewRow, ReferenceMappingView,
  RuleChangeResult, RuleGroupSummary, RuleVersionView, SubActivityOption, WORK_CATEGORIES, WorkCategory, WorkTypeOption, comboKey,
} from '../../../core/models/apo.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import {
  UiModalComponent, UiMultiselectComponent, UiOption, UiPageBannerComponent, UiPanelComponent, UiSelectComponent, UiStatusPillComponent,
} from '../../../shared/ui';

/** A combination that will be saved with the rule group (explicit, never an implicit Cartesian product). */
interface StagedCombination {
  activityId: number; activityName: string;
  subActivityId: number; subActivityName: string;
  workTypeId: number; workTypeName: string;
  activityTypeId: number; activityTypeName: string;
  workCategory: WorkCategory;
}

type Tab = 'groups' | 'exclusions' | 'reference' | 'history';

/**
 * National: dynamic activity filtering rules. Admins narrow four cascading classification fields, preview the
 * concrete combinations (exclusions and duplicates are flagged by the server), keep only the valid ones and save
 * them as a versioned rule group. Newly covered combinations automatically queue a state re-synchronisation.
 */
@Component({
  selector: 'app-apo-rule-builder',
  imports: [
    FormsModule, DatePipe, NgTemplateOutlet, IconComponent, UiPageBannerComponent, UiPanelComponent, UiSelectComponent, UiMultiselectComponent,
    UiStatusPillComponent, UiModalComponent,
  ],
  templateUrl: './rule-builder.component.html',
  styleUrl: './rule-builder.component.scss',
})
export class RuleBuilderComponent implements OnInit {
  private api = inject(ApoApi);
  private toast = inject(ToastService);
  private auth = inject(AuthService);

  readonly canWrite = computed(() => this.auth.has('NATIONAL_ADMIN'));
  readonly categoryOptions: UiOption<WorkCategory>[] = WORK_CATEGORIES.map((c) => ({ label: c.label, value: c.value }));

  readonly tab = signal<Tab>('groups');
  readonly busy = signal(false);

  // ---- classification masters (cascading)
  readonly activities = signal<ApoOption[]>([]);
  readonly subActivities = signal<SubActivityOption[]>([]);
  readonly workTypes = signal<WorkTypeOption[]>([]);
  readonly activityTypes = signal<ActivityTypeOption[]>([]);

  readonly selActivities = signal<number[]>([]);
  readonly selSubs = signal<number[]>([]);
  readonly selWorkTypes = signal<number[]>([]);
  readonly selActivityTypes = signal<number[]>([]);
  readonly category = signal<WorkCategory | null>(null);

  readonly activityOptions = computed<UiOption<number>[]>(() => this.activities().map((a) => ({ label: a.name, value: a.id })));
  readonly subOptions = computed<UiOption<number>[]>(() => {
    const names = new Map(this.activities().map((a) => [a.id, a.name]));
    const many = this.selActivities().length > 1;
    return this.subActivities().map((s) => ({ label: many ? `${s.name} · ${names.get(s.activityId) ?? ''}` : s.name, value: s.id }));
  });
  readonly workTypeOptions = computed<UiOption<number>[]>(() => this.workTypes().map((w) => ({ label: w.name, value: w.id })));
  readonly activityTypeOptions = computed<UiOption<number>[]>(() =>
    this.activityTypes().map((t) => ({ label: t.name, value: t.id, hint: `${t.placements.length} placement(s)` })),
  );

  // ---- preview and staged combinations
  readonly preview = signal<PreviewResponse | null>(null);
  readonly staged = signal<StagedCombination[]>([]);
  readonly stagedKeys = computed(() => new Set(this.staged().map(comboKey)));
  readonly addableRows = computed(() => (this.preview()?.rows ?? []).filter((r) => this.addable(r)));

  // ---- rule group form
  readonly editingId = signal<number | null>(null);
  groupName = '';
  groupDescription = '';
  changeReason = '';

  readonly groups = signal<RuleGroupSummary[]>([]);
  readonly lastResult = signal<RuleChangeResult | null>(null);

  // ---- history
  readonly versions = signal<RuleVersionView[]>([]);
  readonly versionsTotal = signal(0);
  readonly groupHistory = signal<{ name: string; rows: RuleVersionView[] } | null>(null);

  // ---- exclusions
  readonly exclusions = signal<ExclusionView[]>([]);
  readonly includeRetired = signal(false);
  readonly exclusionForm = signal(false);
  exActivity: number | null = null;
  exSub: number | null = null;
  exWorkType: number | null = null;
  exActivityType: number | null = null;
  exReason = '';
  exApproval = '';
  readonly exSubs = signal<SubActivityOption[]>([]);
  readonly exWorkTypes = signal<WorkTypeOption[]>([]);
  readonly exActivityTypes = signal<ActivityTypeOption[]>([]);
  readonly retiring = signal<ExclusionView | null>(null);
  retireReason = '';
  retireApproval = '';

  // ---- reference mappings
  readonly references = signal<ReferenceMappingView[]>([]);

  async ngOnInit() {
    try {
      this.activities.set(await this.api.activities());
      await this.loadGroups();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async setTab(t: Tab) {
    this.tab.set(t);
    try {
      if (t === 'exclusions') await this.loadExclusions();
      if (t === 'reference') this.references.set(await this.api.referenceMappings());
      if (t === 'history') await this.loadVersions();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  // ================= cascading selection =================

  async onActivities(ids: number[]) {
    this.selActivities.set(ids ?? []);
    this.preview.set(null);
    this.subActivities.set(ids?.length ? await this.api.subActivities(ids) : []);
    const allowed = new Set(this.subActivities().map((s) => s.id));
    await this.onSubs(this.selSubs().filter((x) => allowed.has(x)));
  }

  async onSubs(ids: number[]) {
    this.selSubs.set(ids ?? []);
    this.preview.set(null);
    this.workTypes.set(ids?.length ? await this.api.workTypes(ids) : []);
    const allowed = new Set(this.workTypes().map((w) => w.id));
    await this.onWorkTypes(this.selWorkTypes().filter((x) => allowed.has(x)));
  }

  async onWorkTypes(ids: number[]) {
    this.selWorkTypes.set(ids ?? []);
    this.preview.set(null);
    this.activityTypes.set(ids?.length && this.selSubs().length ? await this.api.activityTypes(this.selSubs(), ids) : []);
    const allowed = new Set(this.activityTypes().map((t) => t.id));
    this.selActivityTypes.set(this.selActivityTypes().filter((x) => allowed.has(x)));
  }

  onActivityTypes(ids: number[]) {
    this.selActivityTypes.set(ids ?? []);
    this.preview.set(null);
  }

  readonly canPreview = computed(
    () => this.selActivities().length > 0 && this.selSubs().length > 0 && this.selWorkTypes().length > 0
      && this.selActivityTypes().length > 0 && !!this.category(),
  );

  async runPreview() {
    if (!this.canPreview()) return;
    this.busy.set(true);
    try {
      this.preview.set(await this.api.preview({
        activityIds: this.selActivities(),
        subActivityIds: this.selSubs(),
        workTypeIds: this.selWorkTypes(),
        activityTypeIds: this.selActivityTypes(),
        workCategory: this.category()!,
        ruleGroupId: this.editingId(),
      }));
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  /** Only server-validated rows that are not already staged can be added. */
  addable(r: PreviewRow): boolean {
    return r.status === 'VALID' && !this.stagedKeys().has(comboKey(r));
  }

  previewNote(r: PreviewRow): string {
    switch (r.status) {
      case 'EXCLUDED': return `Blocked by protected exclusion #${r.exclusionId}`;
      case 'DUPLICATE_IN_OTHER_GROUP': return `Already active in "${r.conflictRuleGroupName}"`;
      case 'ALREADY_IN_GROUP': return 'Already part of this rule group';
      default: return this.stagedKeys().has(comboKey(r)) ? 'Staged' : '';
    }
  }

  stage(rows: PreviewRow[]) {
    const keys = new Set(this.stagedKeys());
    const add: StagedCombination[] = [];
    for (const r of rows) {
      const k = comboKey(r);
      if (r.status !== 'VALID' || keys.has(k)) continue;
      keys.add(k);
      add.push({
        activityId: r.activityId, activityName: r.activityName, subActivityId: r.subActivityId, subActivityName: r.subActivityName,
        workTypeId: r.workTypeId, workTypeName: r.workTypeName, activityTypeId: r.activityTypeId, activityTypeName: r.activityTypeName,
        workCategory: r.workCategory,
      });
    }
    this.staged.set([...this.staged(), ...add]);
  }

  unstage(c: StagedCombination) {
    const k = comboKey(c);
    this.staged.set(this.staged().filter((x) => comboKey(x) !== k));
  }

  setStagedCategory(c: StagedCombination, w: WorkCategory | null) {
    if (!w) return;
    this.staged.set(this.staged().map((x) => (x === c ? { ...x, workCategory: w } : x)));
  }

  // ================= rule groups =================

  async loadGroups() {
    this.groups.set(await this.api.groups());
  }

  resetForm() {
    this.editingId.set(null);
    this.groupName = '';
    this.groupDescription = '';
    this.changeReason = '';
    this.staged.set([]);
    this.preview.set(null);
  }

  async edit(g: RuleGroupSummary) {
    try {
      const v = await this.api.group(g.id);
      this.editingId.set(v.id);
      this.groupName = v.name;
      this.groupDescription = v.description ?? '';
      this.changeReason = '';
      this.staged.set(v.combinations.filter((c) => c.active).map(toStaged));
      this.preview.set(null);
      this.tab.set('groups');
      window.scrollTo({ top: 0, behavior: 'smooth' });
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async save() {
    if (!this.groupName.trim()) return this.toast.err('Rule group name is required');
    if (!this.staged().length) return this.toast.err('Add at least one combination');
    this.busy.set(true);
    try {
      const req = {
        ruleGroupName: this.groupName.trim(),
        description: this.groupDescription.trim() || null,
        reason: this.changeReason.trim() || null,
        combinations: this.staged().map((c) => ({
          activityId: c.activityId, subActivityId: c.subActivityId, workTypeId: c.workTypeId,
          activityTypeId: c.activityTypeId, workCategory: c.workCategory,
        })),
      };
      const id = this.editingId();
      const res = id ? await this.api.updateGroup(id, req) : await this.api.createGroup(req);
      this.lastResult.set(res);
      this.toast.ok(resultMessage(res));
      this.resetForm();
      await this.loadGroups();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async toggleActive(g: RuleGroupSummary) {
    const reason = prompt(`${g.active ? 'Deactivate' : 'Activate'} "${g.name}". Reason (audited):`);
    if (reason === null) return;
    this.busy.set(true);
    try {
      const res = g.active ? await this.api.deactivate(g.id, reason) : await this.api.activate(g.id, reason);
      this.lastResult.set(res);
      this.toast.ok(resultMessage(res));
      await this.loadGroups();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async showGroupHistory(g: RuleGroupSummary) {
    try {
      const p = await this.api.groupVersions(g.id);
      this.groupHistory.set({ name: g.name, rows: p.content });
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async loadVersions() {
    const p = await this.api.versions(0, 100);
    this.versions.set(p.content);
    this.versionsTotal.set(p.totalElements);
  }

  // ================= exclusions =================

  async loadExclusions() {
    this.exclusions.set(await this.api.exclusions(this.includeRetired()));
  }

  async toggleRetired() {
    this.includeRetired.set(!this.includeRetired());
    try {
      await this.loadExclusions();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async onExActivity(id: number | null) {
    this.exActivity = id;
    this.exSub = this.exWorkType = this.exActivityType = null;
    this.exSubs.set(id ? await this.api.subActivities([id]) : []);
    this.exWorkTypes.set([]);
    this.exActivityTypes.set([]);
  }

  async onExSub(id: number | null) {
    this.exSub = id;
    this.exWorkType = this.exActivityType = null;
    this.exWorkTypes.set(id ? await this.api.workTypes([id]) : []);
    this.exActivityTypes.set([]);
  }

  async onExWorkType(id: number | null) {
    this.exWorkType = id;
    this.exActivityType = null;
    this.exActivityTypes.set(id && this.exSub ? await this.api.activityTypes([this.exSub], [id]) : []);
  }

  readonly exSubOptions = computed<UiOption<number>[]>(() => this.exSubs().map((s) => ({ label: s.name, value: s.id })));
  readonly exWorkTypeOptions = computed<UiOption<number>[]>(() => this.exWorkTypes().map((w) => ({ label: w.name, value: w.id })));
  readonly exActivityTypeOptions = computed<UiOption<number>[]>(() => this.exActivityTypes().map((t) => ({ label: t.name, value: t.id })));

  async addExclusion() {
    if (!this.exReason.trim() || !this.exApproval.trim()) return this.toast.err('Reason and approval reference are required');
    if (!this.exActivity && !this.exSub) return this.toast.err('Choose at least the activity or sub-activity to exclude');
    this.busy.set(true);
    try {
      await this.api.addExclusion({
        activityId: this.exActivity, subActivityId: this.exSub, workTypeId: this.exWorkType, activityTypeId: this.exActivityType,
        reason: this.exReason.trim(), approvalReference: this.exApproval.trim(),
      });
      this.toast.ok('Exclusion added. Matching records are excluded from future syncs and packages.');
      this.exclusionForm.set(false);
      this.exReason = this.exApproval = '';
      await this.onExActivity(null);
      await this.loadExclusions();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  openRetire(x: ExclusionView) {
    this.retireReason = '';
    this.retireApproval = '';
    this.retiring.set(x);
  }

  async confirmRetire() {
    const x = this.retiring();
    if (!x) return;
    if (!this.retireReason.trim() || !this.retireApproval.trim()) return this.toast.err('Reason and approval reference are required');
    this.busy.set(true);
    try {
      await this.api.retireExclusion(x.id, this.retireReason.trim(), this.retireApproval.trim());
      this.toast.ok('Exclusion retired');
      this.retiring.set(null);
      await this.loadExclusions();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  scope(x: { activityName?: string | null; subActivityName?: string | null; workTypeName?: string | null; activityTypeName?: string | null }) {
    return [x.activityName, x.subActivityName, x.workTypeName, x.activityTypeName].map((v) => v || 'Any').join(' › ');
  }

  // ================= reference mappings =================

  async applyReference(r: ReferenceMappingView) {
    this.busy.set(true);
    try {
      const res = await this.api.applyReference(r.referenceCode);
      this.toast.ok(resultMessage(res));
      this.references.set(await this.api.referenceMappings());
      await this.loadGroups();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  categoryLabel(w: string | null | undefined) {
    return WORK_CATEGORIES.find((c) => c.value === w)?.label ?? w ?? '-';
  }
}

function toStaged(c: CombinationView): StagedCombination {
  return {
    activityId: c.activityId, activityName: c.activityName, subActivityId: c.subActivityId, subActivityName: c.subActivityName,
    workTypeId: c.workTypeId, workTypeName: c.workTypeName, activityTypeId: c.activityTypeId, activityTypeName: c.activityTypeName,
    workCategory: c.workCategory,
  };
}

function resultMessage(r: RuleChangeResult): string {
  const base = `Rule version ${r.ruleVersionId}: +${r.combinationsAdded} / -${r.combinationsRetired} combination(s).`;
  return r.requiresResync ? `${base} ${r.statesQueued} state(s) queued for re-synchronisation.` : base;
}
