import { Component, HostListener, computed, effect, inject, input, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { CdkDrag, CdkDragDrop, CdkDragHandle, CdkDragPlaceholder, CdkDropList, copyArrayItem, moveItemInArray, transferArrayItem } from '@angular/cdk/drag-drop';
import { LogFrameApi, CompiledForm } from '../../../core/services/http/logframe.api';
import { DialogService } from '../../../core/services/dialog.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import {
  FieldBlock, IndicatorBlock, LogFrameDefinition, LogFrameDto, LogFrameItem, LogFrameMeta, LogFrameSection, PaletteFieldType,
} from '../../../core/models/logframe.models';
import { ConditionOp, FieldCondition } from '../../../core/models/models';
import { DEFAULT_TIERS, formulaError, formulaRefs, parseTiers, tiersText } from '../../../shared/utils/form-math';
import { DynamicFormComponent } from '../../../shared/components/dynamic-form/dynamic-form.component';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { ActivityPickerComponent } from '../../../shared/components/activity-picker/activity-picker.component';
import { MasterApi } from '../../../core/services/http/master.api';
import { CampaActivity } from '../../../core/models/master.models';
import {
  UiCheckboxComponent, UiEmptyStateComponent, UiInputComponent, UiModalComponent, UiMultiselectComponent, UiPanelComponent, UiSelectComponent,
  UiStatusPillComponent, UiTextareaComponent, UiToggleComponent,
} from '../../../shared/ui';

/** A palette tile; dragging it into a section clones a fresh block. */
export interface PaletteTile {
  kind: 'indicator' | 'field';
  type: string;
  label: string;
  icon: string;
  hasOptions: boolean;
}

const OPTION_TYPES = new Set(['select', 'radio', 'checkbox']);
const ICON_ALIASES: Record<string, string> = { 'check-square': 'list-checks', 'map-pin': 'map-pinned', paperclip: 'attach', pen: 'pen-line' };

let seq = 0;
export const uid = (p: string) => `${p}${Date.now().toString(36)}${(seq++).toString(36)}`;

export function slugKey(label: string, taken: Set<string>): string {
  const base = label.toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 40) || 'field';
  let k = base;
  for (let i = 2; taken.has(k); i++) k = `${base}_${i}`;
  return k;
}

export const emptyDefinition = (): LogFrameDefinition => ({
  includeSiteProfile: true,
  includeSummary: false,
  datasheets: false,
  sections: [{ id: uid('s'), title: 'Indicators', description: '', items: [] }],
});

export function newBlock(tile: PaletteTile, taken: Set<string>): LogFrameItem {
  if (tile.kind === 'indicator') {
    return { kind: 'indicator', id: uid('i'), work: '', indicator: '', band: 'STD', method: '', evidence: [] } satisfies IndicatorBlock;
  }
  const f: FieldBlock = { kind: 'field', id: uid('f'), key: slugKey(tile.label, taken), label: tile.label, type: tile.type, required: false };
  if (OPTION_TYPES.has(tile.type)) f.options = ['Option 1', 'Option 2'];
  if (tile.type === 'photo') f.multiple = true;
  if (tile.type === 'formula') {
    f.label = 'Calculated value';
    f.key = slugKey(f.label, taken);
    f.formula = '';
    f.decimals = 2;
  }
  if (tile.type === 'interval_photo') {
    f.label = 'Regular interval photographs';
    f.key = slugKey(f.label, taken);
    f.intervalMode = 'tiered';
    f.required = true;
    f.help = 'Live camera photos at the start, at every interval along the length and at the end';
  }
  return f;
}

const KEY_RE = /^[A-Za-z][A-Za-z0-9_]{0,60}$/;

/** Client-side mirror of LogFrameCompiler.validate so problems are flagged before the round trip. */
export function definitionErrors(def: LogFrameDefinition, bands: string[]): string[] {
  const out: string[] = [];
  if (!def.sections.length) out.push('Add at least one section');
  const keys = new Set<string>();
  const types = new Map<string, string>();
  def.sections.forEach((s, n) => {
    const name = s.title.trim() || `Section ${n + 1}`;
    if (!s.title.trim()) out.push(`Section ${n + 1} needs a title`);
    if (!s.items.length) out.push(`'${name}' is empty - drag an indicator or field into it`);
    if (s.repeatable) {
      if (!s.key || !KEY_RE.test(s.key)) out.push(`'${name}': repeatable section needs a valid key (letters, digits, _)`);
      else if (keys.has(s.key)) out.push(`Duplicate key '${s.key}'`);
      if (s.key) keys.add(s.key);
      if (s.minRows != null && s.maxRows != null && s.maxRows > 0 && s.minRows > s.maxRows) out.push(`'${name}': min rows cannot exceed max rows`);
    }
    for (const it of s.items) {
      if (it.kind === 'indicator') {
        if (s.repeatable) out.push(`'${name}' repeats per row - use fields, not indicators`);
        if (!it.work.trim() || !it.indicator.trim()) out.push(`'${name}': every indicator needs a work to be measured and an indicator`);
        if (bands.length && !bands.includes(it.band)) out.push(`'${name}': unknown score band '${it.band}'`);
      } else {
        if (!it.label.trim()) out.push(`'${name}': every field needs a label`);
        if (OPTION_TYPES.has(it.type) && !(it.options ?? []).filter((o) => o.trim()).length) out.push(`Field '${it.label}' needs options`);
        if (it.key && !KEY_RE.test(it.key)) out.push(`Field '${it.label}': invalid key '${it.key}'`);
        if (it.key && keys.has(it.key)) out.push(`Duplicate field key '${it.key}'`);
        keys.add(it.key);
        types.set(it.key, it.type);
      }
    }
  });
  for (const s of def.sections) {
    if (s.repeatable && s.rowsFromKey && !keys.has(s.rowsFromKey)) out.push(`'${s.title}': row count field '${s.rowsFromKey}' is missing`);
    for (const it of s.items) {
      if (it.kind !== 'field') continue;
      for (const [rule, label] of [['showIf', 'show-if'], ['requiredIf', 'required-if']] as const) {
        const c = it[rule];
        if (!c?.key) continue;
        if (c.key === it.key || !keys.has(c.key)) out.push(`Field '${it.label}': ${label} rule refers to a missing field`);
        else if (!['filled', 'empty'].includes(c.op || 'in') && !(c.values ?? []).length) out.push(`Field '${it.label}': ${label} rule needs a value`);
      }
      if (it.type === 'formula') {
        const err = it.formula?.trim() ? formulaError(it.formula) : 'needs a formula';
        if (err) out.push(`Calculated '${it.label}': ${err}`);
        for (const r of formulaRefs(it.formula)) if (r === it.key || !keys.has(r)) out.push(`Calculated '${it.label}' uses unknown field '${r}'`);
      }
      if (it.type === 'interval_photo') {
        if (it.lengthKey && !['number', 'formula'].includes(types.get(it.lengthKey) ?? '')) out.push(`Interval photos '${it.label}': length must come from a number field`);
        if (it.intervalMode === 'fixed' && !(Number(it.interval) > 0)) out.push(`Interval photos '${it.label}': enter the interval in metres`);
      }
    }
  }
  return [...new Set(out)];
}

/** National: drag-and-drop designer for M&E log frames (BRD + CAMPA M&E framework). */
@Component({
  selector: 'app-logframe-designer',
  imports: [
    FormsModule, RouterLink, CdkDropList, CdkDrag, CdkDragHandle, CdkDragPlaceholder, IconComponent, UiPanelComponent, UiInputComponent,
    UiSelectComponent, UiTextareaComponent, UiMultiselectComponent, UiToggleComponent, UiCheckboxComponent, UiModalComponent,
    UiStatusPillComponent, UiEmptyStateComponent, ActivityPickerComponent, DynamicFormComponent,
  ],
  templateUrl: './logframe-designer.component.html',
  styleUrl: './logframe-designer.component.scss',
})
export class LogframeDesignerComponent {
  /** Route parameter; absent on /logframes/new. */
  readonly id = input<string>();

  private api = inject(LogFrameApi);
  private master = inject(MasterApi);
  private dialog = inject(DialogService);
  private toast = inject(ToastService);
  private router = inject(Router);

  meta = signal<LogFrameMeta | null>(null);
  lf = signal<LogFrameDto | null>(null);
  loading = signal(true);
  busy = signal(false);
  dirty = signal(false);
  /** Bumped on every mutation so computed views of the mutable definition refresh. */
  rev = signal(0);

  code = '';
  name = '';
  category: string | null = null;
  description = '';
  def: LogFrameDefinition = emptyDefinition();

  selSection = signal<string | null>(null);
  selItem = signal<string | null>(null);
  preview = signal<CompiledForm | null>(null);
  previewOpen = signal(false);
  optionsText = '';

  /** New log frames start from the CAMPA activity path (activity → sub-activity → work type → activity). */
  pendingLinks = signal<CampaActivity[]>([]);
  pathOpen = signal(false);
  previewAnswers: Record<string, unknown> = {};

  pickPath(rows: CampaActivity[]) {
    rows = rows.filter((r) => !r.logframeId);
    if (!rows.length) return;
    this.pendingLinks.set(rows);
    this.pathOpen.set(false);
    const a = rows[0];
    if (!this.name.trim()) this.name = rows.length === 1 ? `${a.name} - ${a.workTypeName ?? a.subActivityName ?? ''}`.replace(/ - $/, '') : `${a.subActivityName ?? a.name} (${rows.length} activities)`;
    if (!this.code.trim()) this.code = 'LF-' + slugKey(a.name, new Set()).toUpperCase().replace(/_/g, '-').slice(0, 18) + '-' + (a.workTypeId ?? '');
    if (!this.description.trim()) this.description = [a.headingName, a.subActivityName, a.workTypeName, ...rows.map((r) => r.name)].filter(Boolean).join(' › ');
    this.dirty.set(true);
  }

  /** CAMPA activities whose inspections open this log frame's form. */
  linked = signal<CampaActivity[]>([]);
  linkOpen = signal(false);
  linkedGroups = computed(() => {
    const m = new Map<string, CampaActivity[]>();
    for (const a of this.linked()) {
      const k = a.subActivityName || 'Other';
      m.set(k, [...(m.get(k) ?? []), a]);
    }
    return [...m.entries()].map(([key, items]) => ({ key, items }));
  });

  palette = computed<PaletteTile[]>(() => [
    { kind: 'indicator', type: 'indicator', label: 'Indicator (scored 0-5)', icon: 'target', hasOptions: false },
    ...(this.meta()?.fieldTypes ?? []).map((t: PaletteFieldType) => ({
      kind: 'field' as const, type: t.type, label: t.label, icon: ICON_ALIASES[t.icon] ?? t.icon, hasOptions: t.hasOptions,
    })),
  ]);
  fieldTypeOptions = computed(() => (this.meta()?.fieldTypes ?? []).map((t) => ({ value: t.type, label: t.label })));
  bandOptions = computed(() =>
    Object.entries(this.meta()?.bands ?? {}).map(([k, b]) => ({ value: k, label: `${k} - ${b.label}`, hint: this.bandHint(k) })),
  );
  categoryOptions = computed(() => this.meta()?.categories ?? []);
  evidenceOptions = computed(() => this.meta()?.evidence ?? []);
  sectionIds = computed(() => {
    this.rev();
    return this.def.sections.map((s) => 'sec-' + s.id);
  });
  errors = computed(() => {
    this.rev();
    return definitionErrors(this.def, Object.keys(this.meta()?.bands ?? {}));
  });
  stats = computed(() => {
    this.rev();
    const items = this.def.sections.flatMap((s) => s.items);
    return { sections: this.def.sections.length, indicators: items.filter((i) => i.kind === 'indicator').length, fields: items.filter((i) => i.kind === 'field').length };
  });
  selected = computed<{ section: LogFrameSection; item: LogFrameItem | null } | null>(() => {
    this.rev();
    const s = this.def.sections.find((x) => x.id === this.selSection());
    if (!s) return null;
    return { section: s, item: s.items.find((i) => i.id === this.selItem()) ?? null };
  });

  constructor() {
    this.api.meta().then((m) => this.meta.set(m)).catch((e) => this.toast.err(errorMessage(e)));
    effect(() => {
      const id = Number(this.id());
      if (id) this.load(id);
      else {
        this.reset();
        this.loading.set(false);
      }
    });
  }

  private reset() {
    this.lf.set(null);
    this.linked.set([]);
    this.pendingLinks.set([]);
    this.pathOpen.set(true);
    this.code = '';
    this.name = '';
    this.category = null;
    this.description = '';
    this.def = emptyDefinition();
    this.selSection.set(this.def.sections[0].id);
    this.selItem.set(null);
    this.dirty.set(false);
    this.touch(false);
  }

  async load(id: number) {
    this.loading.set(true);
    try {
      const l = await this.api.get(id);
      this.lf.set(l);
      void this.loadLinked(l.id);
      this.code = l.code;
      this.name = l.name;
      this.category = l.category ?? null;
      this.description = l.description ?? '';
      this.def = structuredClone(l.definition ?? emptyDefinition());
      for (const s of this.def.sections) {
        s.id ||= uid('s');
        for (const it of s.items) it.id ||= uid(it.kind === 'indicator' ? 'i' : 'f');
      }
      this.selSection.set(this.def.sections[0]?.id ?? null);
      this.selItem.set(null);
      this.dirty.set(false);
      this.touch(false);
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.loading.set(false);
    }
  }

  touch(markDirty = true) {
    if (markDirty) this.dirty.set(true);
    this.rev.update((v) => v + 1);
  }

  bandHint(k: string) {
    const b = this.meta()?.bands?.[k];
    if (!b) return '';
    const t = b.thresholds.join(' / ');
    return `${b.mode}${b.inverse ? ', lower is better' : ''}: ${t}`;
  }

  iconFor(it: LogFrameItem) {
    if (it.kind === 'indicator') return 'target';
    return this.palette().find((p) => p.type === it.type)?.icon ?? 'type';
  }

  private takenKeys() {
    const keys = this.def.sections.flatMap((s) => s.items).filter((i): i is FieldBlock => i.kind === 'field').map((i) => i.key);
    for (const s of this.def.sections) if (s.repeatable && s.key) keys.push(s.key);
    return new Set(keys);
  }

  // ---- form array (repeatable sections)
  setRepeatable(s: LogFrameSection, on: boolean) {
    s.repeatable = on;
    if (on) {
      if (!s.key) {
        const taken = this.takenKeys();
        s.key = slugKey(s.title || 'rows', taken);
      }
      s.addLabel ||= `Add ${(s.title || 'row').toLowerCase()}`;
      s.minRows ??= 1;
    }
    this.touch();
  }

  /** Number fields elsewhere in the form that can drive a repeatable section's row count. */
  rowCountSources(s: LogFrameSection): { value: string; label: string }[] {
    this.rev();
    return this.def.sections.filter((x) => x !== s && !x.repeatable).flatMap((x) => x.items)
      .filter((i): i is FieldBlock => i.kind === 'field' && ['number', 'select', 'radio'].includes(i.type))
      .map((i) => ({ value: i.key, label: `${i.label} (${i.key})` }));
  }

  /** Number / calculated fields a formula or interval-photo length can read (own row first, then the form). */
  numberSources(f: FieldBlock): { value: string; label: string }[] {
    this.rev();
    const sec = this.def.sections.find((s) => s.items.includes(f));
    return this.def.sections.filter((s) => s === sec || !s.repeatable).flatMap((s) => s.items)
      .filter((i): i is FieldBlock => i.kind === 'field' && i.id !== f.id && ['number', 'formula'].includes(i.type))
      .map((i) => ({ value: i.key, label: `${i.label} (${i.key})` }));
  }

  insertRef(f: FieldBlock, key: string) {
    f.formula = `${(f.formula ?? '').trimEnd()}${f.formula?.trim() ? ' ' : ''}{${key}}`;
    this.touch();
  }

  formulaHint(f: FieldBlock) {
    if (!f.formula?.trim()) return 'e.g. {alive} / {planted} * 100';
    return formulaError(f.formula) ?? 'Calculated live in the form and re-checked on submit';
  }

  tiersInput = '';
  tiersError = signal<string | null>(null);

  setTiers(f: FieldBlock, text: string) {
    this.tiersInput = text;
    const t = parseTiers(text);
    if (!t || !t.length) {
      this.tiersError.set('One rule per line as  upTo:every  (metres), use * for "beyond"');
      return;
    }
    this.tiersError.set(null);
    f.tiers = t;
    this.touch();
  }

  resetTiers(f: FieldBlock) {
    f.tiers = structuredClone(DEFAULT_TIERS);
    this.tiersInput = tiersText(f.tiers);
    this.tiersError.set(null);
    this.touch();
  }

  /** Plain-language summary of the interval rule for the properties panel. */
  intervalSummary(f: FieldBlock) {
    if (f.intervalMode === 'fixed') return f.interval ? `One photo every ${f.interval} m (plus start and end)` : 'Enter the interval';
    return (f.tiers?.length ? f.tiers : DEFAULT_TIERS)
      .map((t) => (t.upTo == null ? `beyond: every ${t.every} m` : `≤ ${t.upTo} m: every ${t.every} m`)).join(' · ');
  }

  /** Adds a ready-made field-verification block (fencing) showing form arrays, conditions, % formulas and interval photos. */
  addSample() {
    const taken = this.takenKeys();
    const k = (b: string) => {
      const key = slugKey(b, taken);
      taken.add(key);
      return key;
    };
    const types = k('fencing_types_count');
    const rowsKey = k('fencing_types');
    const kind = k('fencing_type'), len = k('fencing_length_m'), depth = k('trench_depth_m'), done = k('fencing_completed_m');
    const fld = (p: Partial<FieldBlock> & { key: string; label: string; type: string }): FieldBlock => ({ kind: 'field', id: uid('f'), required: false, ...p });
    this.def.sections = this.def.sections.filter((s) => s.items.length > 0);
    this.def.sections.push(
      {
        id: uid('s'), title: 'Fencing - overview', description: 'Values in red are auto-populated from the APO; verify on the ground.', items: [
          fld({ key: k('fencing_apo_length_m'), label: 'Length of fencing as per APO', type: 'number', unit: 'm', readonly: true }),
          fld({ key: types, label: 'No. of types of fencing', type: 'number', min: 1, max: 10, required: true }),
        ],
      },
      {
        id: uid('s'), title: 'Fencing type details', description: 'One row per type of fencing.', repeatable: true, key: rowsKey,
        minRows: 1, maxRows: 10, rowsFromKey: types, addLabel: 'Add fencing type', items: [
          fld({ key: kind, label: 'Type of fencing', type: 'select', required: true, options: ['Barbed wire', 'Chain link', 'Trench', 'Stone wall', 'Live hedge', 'Others'] }),
          fld({ key: k('fencing_type_other'), label: 'Name of fencing (Others)', type: 'text', showIf: { key: kind, op: 'in', values: ['Others'] }, requiredIf: { key: kind, op: 'in', values: ['Others'] } }),
          fld({ key: len, label: 'Length of fencing', type: 'number', unit: 'm', required: true }),
          fld({ key: depth, label: 'Depth (only for trench fencing)', type: 'number', unit: 'm', showIf: { key: kind, op: 'in', values: ['Trench'] }, requiredIf: { key: kind, op: 'in', values: ['Trench'] } }),
          fld({ key: done, label: 'Length found intact', type: 'number', unit: 'm' }),
          fld({ key: k('fencing_intact_pct'), label: 'Intact %', type: 'formula', formula: `{${done}} / {${len}} * 100`, decimals: 1, unit: '%' }),
          fld({ key: k('fencing_photos'), label: 'Regular interval photographs', type: 'interval_photo', lengthKey: len, intervalMode: 'tiered', required: true,
            help: 'Up to 1 km every 250 m; 1-5 km every 500 m; 5-20 km every 1 km; 20-50 km every 2 km' }),
          fld({ key: k('fencing_kml'), label: 'KML of fencing alignment', type: 'file' }),
          fld({ key: k('fencing_review'), label: 'Overall review', type: 'select', options: ['Satisfactory', 'Partially satisfactory', 'Unsatisfactory'] }),
        ],
      },
    );
    this.select(this.def.sections.at(-1)!.id, null);
    this.touch();
    this.toast.ok('Sample fencing sections added - preview to try add-row, % formula and interval photos');
  }

  // ---- drag & drop
  readonly noDrop = () => false;

  dropSection(e: CdkDragDrop<LogFrameSection[]>) {
    moveItemInArray(this.def.sections, e.previousIndex, e.currentIndex);
    this.touch();
  }

  dropItem(e: CdkDragDrop<LogFrameItem[]>, section: LogFrameSection) {
    if (e.previousContainer.id === 'palette') {
      const tile = e.item.data as PaletteTile;
      const block = newBlock(tile, this.takenKeys());
      copyArrayItem([block], e.container.data, 0, e.currentIndex);
      this.select(section.id, block.id);
    } else if (e.previousContainer === e.container) {
      moveItemInArray(e.container.data, e.previousIndex, e.currentIndex);
    } else {
      transferArrayItem(e.previousContainer.data, e.container.data, e.previousIndex, e.currentIndex);
      this.selSection.set(section.id);
    }
    this.touch();
  }

  /** Tap-to-add for touch devices / keyboard users. */
  addTile(tile: PaletteTile) {
    let s = this.def.sections.find((x) => x.id === this.selSection()) ?? this.def.sections.at(-1);
    if (!s) {
      this.addSection();
      s = this.def.sections[0];
    }
    const block = newBlock(tile, this.takenKeys());
    s.items.push(block);
    this.select(s.id, block.id);
    this.touch();
  }

  addSection() {
    const s: LogFrameSection = { id: uid('s'), title: `Section ${this.def.sections.length + 1}`, description: '', items: [] };
    this.def.sections.push(s);
    this.select(s.id, null);
    this.touch();
  }

  async removeSection(s: LogFrameSection) {
    if (s.items.length) {
      const ok = await this.dialog.confirm({ title: 'Remove section', message: `Remove "${s.title}" and its ${s.items.length} block(s)?`, kind: 'danger', okText: 'Remove' });
      if (!ok) return;
    }
    this.def.sections = this.def.sections.filter((x) => x !== s);
    if (this.selSection() === s.id) this.select(this.def.sections[0]?.id ?? null, null);
    this.touch();
  }

  removeItem(s: LogFrameSection, it: LogFrameItem) {
    s.items = s.items.filter((x) => x !== it);
    if (this.selItem() === it.id) this.selItem.set(null);
    this.touch();
  }

  duplicateItem(s: LogFrameSection, it: LogFrameItem) {
    const copy = structuredClone(it);
    copy.id = uid(it.kind === 'indicator' ? 'i' : 'f');
    if (copy.kind === 'field') copy.key = slugKey(copy.label, this.takenKeys());
    s.items.splice(s.items.indexOf(it) + 1, 0, copy);
    this.select(s.id, copy.id);
    this.touch();
  }

  select(sectionId: string | null, itemId: string | null) {
    this.selSection.set(sectionId);
    this.selItem.set(itemId);
    const it = this.selected()?.item;
    this.optionsText = it?.kind === 'field' ? (it.options ?? []).join('\n') : '';
    this.tiersInput = it?.kind === 'field' && it.type === 'interval_photo' ? tiersText(it.tiers) : '';
    this.tiersError.set(null);
  }

  setOptions(f: FieldBlock, text: string) {
    this.optionsText = text;
    f.options = text.split('\n').map((o) => o.trim()).filter(Boolean);
    this.touch();
  }

  changeType(f: FieldBlock, type: string) {
    f.type = type;
    if (OPTION_TYPES.has(type) && !f.options?.length) {
      f.options = ['Option 1', 'Option 2'];
      this.optionsText = f.options.join('\n');
    }
    if (type === 'formula') f.formula ??= '';
    if (type === 'interval_photo') {
      f.intervalMode ??= 'tiered';
      this.tiersInput = tiersText(f.tiers);
    }
    this.touch();
  }

  relabel(f: FieldBlock, label: string) {
    const auto = !f.key || f.key === slugKey(f.label, new Set());
    f.label = label;
    if (auto) {
      const taken = this.takenKeys();
      taken.delete(f.key);
      f.key = slugKey(label, taken);
    }
    this.touch();
  }

  isOptionType(t: string) {
    return OPTION_TYPES.has(t);
  }

  // ---- conditional logic (show-if / required-if)
  readonly condOps: { value: ConditionOp; label: string; needsValue: boolean }[] = [
    { value: 'in', label: 'is one of', needsValue: true },
    { value: 'nin', label: 'is not one of', needsValue: true },
    { value: 'gt', label: '>', needsValue: true },
    { value: 'gte', label: '≥', needsValue: true },
    { value: 'lt', label: '<', needsValue: true },
    { value: 'lte', label: '≤', needsValue: true },
    { value: 'filled', label: 'is answered', needsValue: false },
    { value: 'empty', label: 'is not answered', needsValue: false },
  ];

  /** Other fields of this log frame a condition can depend on. */
  conditionSources(f: FieldBlock): { value: string; label: string }[] {
    this.rev();
    return this.def.sections.flatMap((s) => s.items)
      .filter((i): i is FieldBlock => i.kind === 'field' && i.id !== f.id && i.type !== 'heading' && !!i.key)
      .map((i) => ({ value: i.key, label: `${i.label} (${i.key})` }));
  }

  sourceField(key: string | undefined): FieldBlock | undefined {
    return this.def.sections.flatMap((s) => s.items).find((i): i is FieldBlock => i.kind === 'field' && i.key === key);
  }

  needsValue(op: ConditionOp | undefined) {
    return this.condOps.find((o) => o.value === (op || 'in'))?.needsValue ?? true;
  }

  setCond(f: FieldBlock, rule: 'showIf' | 'requiredIf', patch: Partial<FieldCondition> | null) {
    if (!patch) f[rule] = null;
    else {
      const cur: FieldCondition = f[rule] ?? { key: '', op: 'in', values: [] };
      const next = { ...cur, ...patch };
      if (!this.needsValue(next.op)) next.values = [];
      f[rule] = next;
    }
    this.touch();
  }

  setCondValues(f: FieldBlock, rule: 'showIf' | 'requiredIf', text: string | string[]) {
    const values = Array.isArray(text) ? text : text.split(',').map((x) => x.trim()).filter(Boolean);
    this.setCond(f, rule, { values });
  }

  condText(c: FieldCondition | null | undefined): string {
    return (c?.values ?? []).join(', ');
  }

  isNumericOp(op: ConditionOp | undefined) {
    return op === 'gt' || op === 'gte' || op === 'lt' || op === 'lte';
  }

  toggleCondValue(f: FieldBlock, rule: 'showIf' | 'requiredIf', value: string, on: boolean) {
    const cur = (f[rule]?.values ?? []).map(String).filter((v) => v !== value);
    this.setCondValues(f, rule, on ? [...cur, value] : cur);
  }

  // ---- persistence
  private request() {
    return { code: this.code.trim(), name: this.name.trim(), category: this.category ?? undefined, description: this.description.trim() || undefined, definition: this.def };
  }

  headerError() {
    if (!this.code.trim()) return 'Enter a code';
    if (!this.name.trim()) return 'Enter a name';
    return null;
  }

  async showPreview() {
    await this.run(async () => {
      this.preview.set(await this.api.previewDraft(this.name || 'Preview', this.def));
      this.previewAnswers = {};
      this.previewOpen.set(true);
    });
  }

  private pvForm = viewChild(DynamicFormComponent);

  checkPreview() {
    const miss = this.pvForm()?.validate() ?? [];
    if (miss.length) this.toast.err(`${miss.length} required field(s) empty: ${miss.slice(0, 3).join(', ')}${miss.length > 3 ? ' …' : ''}`);
    else this.toast.ok('All required fields are filled');
  }

  @HostListener('window:keydown', ['$event'])
  onKey(e: KeyboardEvent) {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
      e.preventDefault();
      this.save();
    }
  }

  async save(): Promise<LogFrameDto | null> {
    const err = this.headerError() ?? this.errors()[0];
    if (err) {
      this.toast.err(err);
      return null;
    }
    let saved: LogFrameDto | null = null;
    await this.run(async () => {
      const cur = this.lf();
      saved = cur ? await this.api.update(cur.id, this.request()) : await this.api.create(this.request());
      this.lf.set(saved);
      this.dirty.set(false);
      const pending = this.pendingLinks();
      if (!cur && pending.length) {
        await this.master.bind(pending.map((a) => a.id), saved.id);
        this.pendingLinks.set([]);
      }
      this.toast.ok(!cur && pending.length ? `Log frame saved and linked to ${pending.length} activit${pending.length === 1 ? 'y' : 'ies'}` : 'Log frame saved');
      if (!cur) this.router.navigate(['/logframes', saved.id], { replaceUrl: true });
    });
    return saved;
  }

  async publish() {
    const ok = await this.dialog.confirm({
      title: 'Publish log frame',
      message: 'A new version of the inspection form will be generated from this log frame. Inspections already in progress keep their current version.',
      okText: 'Publish',
    });
    if (!ok) return;
    if (this.dirty() || !this.lf()) {
      if (!(await this.save())) return;
    }
    await this.run(async () => {
      this.lf.set(await this.api.publish(this.lf()!.id, this.lf()!.activityId));
      this.toast.ok('Published - the inspection form is now live');
    });
  }

  async loadLinked(id: number) {
    try {
      this.linked.set(await this.master.activities({ logframeId: id }));
    } catch {
      this.linked.set([]);
    }
  }

  async link(rows: CampaActivity[]) {
    const lf = this.lf();
    if (!lf || !rows.length) return;
    // A form is built once per activity; the picker locks activities that already have one.
    const taken = rows.filter((r) => r.logframeId && r.logframeId !== lf.id);
    if (taken.length) {
      this.toast.err(`${taken.map((r) => r.name).join(', ')} already ha${taken.length === 1 ? 's' : 've'} a form (${[...new Set(taken.map((r) => r.logframeCode))].join(', ')}).`);
      return;
    }
    await this.run(async () => {
      await this.master.bind(rows.map((r) => r.id), lf.id);
      await this.loadLinked(lf.id);
      this.linkOpen.set(false);
      this.toast.ok(`${rows.length} activit${rows.length === 1 ? 'y' : 'ies'} linked to ${lf.code}`);
    });
  }

  async unlink(a: CampaActivity) {
    const lf = this.lf();
    if (!lf) return;
    await this.run(async () => {
      await this.master.bind([a.id], null);
      this.linked.update((xs) => xs.filter((x) => x.id !== a.id));
      this.toast.ok(`${a.name} unlinked`);
    });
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
