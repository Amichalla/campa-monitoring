import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { DecimalPipe, NgTemplateOutlet } from '@angular/common';
import { FieldCondition, FormField, FormSchema, FormSection } from '../../../core/models/models';
import { currentPosition } from '../../../core/services/api.service';
import { MediaPickerComponent } from '../media-picker/media-picker.component';
import { SignaturePadComponent } from '../signature-pad/signature-pad.component';
import { IconComponent } from '../icon/icon.component';
import { IntervalPhotoComponent } from '../interval-photo/interval-photo.component';
import { DialogService } from '../../../core/services/dialog.service';
import { intervalDone, minRowsOf, recomputeFormulas, toNum } from '../../utils/form-math';

export interface LiveScore {
  key: string;
  label: string;
  input: number | null;
  score: number | null;
}

export function num(v: any): number | null {
  if (v === null || v === undefined || v === '') return null;
  const n = typeof v === 'number' ? v : parseFloat(v);
  return isNaN(n) ? null : n;
}

/** Mirror of backend ScoringService (M&E framework 0-5 bands). */
export function scoreField(f: FormField, a: any): LiveScore {
  const sc = f.scoring || {};
  let inp: number | null = null;
  if ((sc.mode || 'ratio') === 'ratio') {
    const t = num(a[sc.targetKey]), x = num(a[sc.achievedKey]);
    inp = t != null && x != null && t > 0 ? Math.round((x * 10000) / t) / 100 : null;
  } else inp = num(a[sc.valueKey]);
  let s: number | null = null;
  if (inp != null) {
    s = Math.min(5, (sc.thresholds || []).filter((t: number) => inp! > t).length);
    if (sc.inverse) s = 5 - s;
  } else if (num(a[f.key]) != null) s = Math.max(0, Math.min(5, Math.trunc(num(a[f.key])!)));
  return { key: f.key, label: f.label, input: inp, score: s };
}

export function grade(avg: number | null) {
  if (avg == null) return null;
  return avg >= 4.5 ? 'Excellent' : avg >= 3.5 ? 'Very Good' : avg >= 2.5 ? 'Good' : avg >= 1.5 ? 'Average' : 'Poor';
}

function isEmptyAnswer(v: any): boolean {
  return v === undefined || v === null || v === '' || (Array.isArray(v) && !v.length)
    || (typeof v === 'object' && !Array.isArray(v) && v.lat == null && Object.keys(v).length === 0);
}

/** Mirror of backend FormLogic.matches - evaluates a showIf / requiredIf condition against the answers. */
export function matchCondition(c: FieldCondition, answers: Record<string, any>): boolean {
  const v = answers?.[c.key];
  const empty = isEmptyAnswer(v);
  const values = (c.values || []).filter((x) => x !== '' && x != null);
  const op = c.op || (values.length ? 'in' : 'filled');
  const lower = values.map((x) => String(x).toLowerCase());
  const any = () => (Array.isArray(v) ? v : [v]).some((x) => lower.includes(String(x).toLowerCase()));
  switch (op) {
    case 'filled': return !empty;
    case 'empty': return empty;
    case 'nin':
    case 'neq': return empty || !any();
    case 'in':
    case 'eq': return !empty && (!values.length || any());
    default: {
      const x = num(v), y = num(values[0]);
      if (empty || x == null || y == null) return false;
      return op === 'gt' ? x > y : op === 'gte' ? x >= y : op === 'lt' ? x < y : x <= y;
    }
  }
}

@Component({
  selector: 'app-dynamic-form',
  imports: [IconComponent, FormsModule, DecimalPipe, NgTemplateOutlet, MediaPickerComponent, SignaturePadComponent, IntervalPhotoComponent],
  templateUrl: './dynamic-form.component.html',
  styleUrl: './dynamic-form.component.scss',
})
export class DynamicFormComponent {
  schema = input<FormSchema | null>(null);
  answers = input<any>({});
  readonly = input(false);
  expandAll = input(false);
  showErrors = signal(false);
  changed = output<any>();
  open = signal(0);
  locating = signal(false);
  private dialog = inject(DialogService);
  private tick = signal(0);

  constructor() {
    effect(() => {
      const s = this.schema();
      const a = this.answers();
      if (!s || !a) return;
      this.ensureRows();
      recomputeFormulas(s, a);
      untracked(() => this.tick.update((x) => x + 1));
    });
  }

  live = computed(() => {
    this.tick();
    const a = this.answers() || {};
    const fields = (this.schema()?.sections || []).flatMap((s) => s.fields).filter((f) => f.type === 'score');
    const scores = fields.map((f) => scoreField(f, a));
    const scored = scores.filter((s) => s.score != null);
    const avg = scored.length ? Math.round((scored.reduce((x, s) => x + s.score!, 0) * 100) / scored.length) / 100 : null;
    return { scores, avg, grade: grade(avg), scored: scored.length, total: scores.length };
  });

  completion = computed(() => {
    this.tick();
    let total = 0;
    let filled = 0;
    const count = (fields: FormField[], sc: any, ctx: any) => {
      for (const f of fields) {
        if (['heading', 'score', 'formula'].includes(f.type) || f.readonly || !this.isVisible(f, ctx)) continue;
        total++;
        if (!this.isMissingValue(f, sc, ctx)) filled++;
      }
    };
    for (const s of this.schema()?.sections || []) {
      if (s.repeatable) for (const r of this.rows(s)) count(s.fields, r, this.ctx(r));
      else count(s.fields, this.answers(), this.answers());
    }
    return total ? Math.round((filled * 100) / total) : 0;
  });

  wide(f: FormField) {
    return ['textarea', 'table', 'photo', 'file', 'checkbox', 'signature', 'heading', 'gps', 'radio', 'interval_photo'].includes(f.type);
  }

  ro(f: FormField) {
    return this.readonly() || !!f.readonly || f.type === 'formula';
  }

  scoreOf(f: FormField) {
    this.tick();
    return scoreField(f, this.answers() || {});
  }

  private empty(v: any) {
    return v === undefined || v === null || v === '' || (Array.isArray(v) && !v.length) || (typeof v === 'object' && !Array.isArray(v) && v.lat == null && Object.keys(v).length === 0);
  }

  /** Condition scope: the whole form, overlaid with the row's own answers inside a repeatable section. */
  ctx(row?: any): Record<string, any> {
    const a = this.answers() || {};
    return row ? { ...a, ...row } : a;
  }

  /** Mirror of backend FormLogic.visible (showIf rules). */
  isVisible(f: FormField, ctx: any = this.answers()) {
    this.tick();
    return !f.showIf?.key || matchCondition(f.showIf, ctx || {});
  }

  /** Statically required, or required by a matching requiredIf rule - and only while visible. */
  isRequired(f: FormField, ctx: any = this.answers()) {
    this.tick();
    if (f.type === 'formula' || !this.isVisible(f, ctx)) return false;
    return !!f.required || (!!f.requiredIf?.key && matchCondition(f.requiredIf, ctx || {}));
  }

  private isMissingValue(f: FormField, sc: any, ctx: any) {
    if (f.type === 'interval_photo') {
      const d = intervalDone(f, sc?.[f.key], ctx || {});
      return !d.need || d.got < d.need;
    }
    return this.empty(sc?.[f.key]);
  }

  isMissing(f: FormField, sc: any = this.answers(), ctx: any = this.answers()) {
    return this.isRequired(f, ctx) && this.isMissingValue(f, sc, ctx);
  }

  /** Returns labels of required fields that are empty and opens the first such section. */
  validate(): string[] {
    this.ensureRows();
    const miss: string[] = [];
    let first = -1;
    (this.schema()?.sections || []).forEach((s, i) => {
      const before = miss.length;
      if (s.repeatable) {
        const rows = this.rows(s);
        const min = minRowsOf(s, this.answers() || {});
        if (rows.length < min) miss.push(`${s.title}: add at least ${min} row(s)`);
        rows.forEach((r, ri) => s.fields.forEach((f) => {
          if (this.isMissing(f, r, this.ctx(r))) miss.push(`${s.title} #${ri + 1}: ${f.label}`);
        }));
      } else {
        s.fields.forEach((f) => { if (this.isMissing(f)) miss.push(`${s.title}: ${f.label}`); });
      }
      if (first < 0 && miss.length > before) first = i;
    });
    this.showErrors.set(miss.length > 0);
    if (first >= 0) this.open.set(first);
    return miss;
  }

  set(sc: any, k: string, v: any) {
    sc[k] = v;
    this.emit();
  }

  emit() {
    const a = this.answers();
    if (a) {
      this.ensureRows();
      recomputeFormulas(this.schema(), a);
    }
    this.tick.update((x) => x + 1);
    this.changed.emit(a);
  }

  toggle(sc: any, k: string, o: string) {
    const l: string[] = [...(sc[k] || [])];
    const i = l.indexOf(o);
    i >= 0 ? l.splice(i, 1) : l.push(o);
    this.set(sc, k, l);
  }

  gpsSet(sc: any, k: string, p: 'lat' | 'lng', v: any) {
    this.set(sc, k, { ...(sc[k] || {}), [p]: num(v) });
  }

  async gps(sc: any, k: string) {
    this.locating.set(true);
    const p = await currentPosition();
    this.locating.set(false);
    if (p) this.set(sc, k, p);
    else void this.dialog.alert({ title: 'Location not available', message: 'Please allow location access (Settings › Safari › Location on iPhone) or enter the coordinates manually.', kind: 'warn' });
  }

  addRow(sc: any, k: string) {
    this.set(sc, k, [...(sc[k] || []), {}]);
  }

  delRow(sc: any, k: string, i: number) {
    const l = [...(sc[k] || [])];
    l.splice(i, 1);
    this.set(sc, k, l);
  }

  // ---------------------------------------------------------------- repeatable sections (form array)

  rows(s: FormSection): any[] {
    const v = s.key ? this.answers()?.[s.key] : null;
    return Array.isArray(v) ? v : [];
  }

  maxRows(s: FormSection) {
    return s.maxRows && s.maxRows > 0 ? s.maxRows : 100;
  }

  canAddRow(s: FormSection) {
    return !this.readonly() && this.rows(s).length < this.maxRows(s);
  }

  canRemoveRow(s: FormSection) {
    return !this.readonly() && this.rows(s).length > (s.minRows ?? 0);
  }

  /** Rows beyond the number asked for in rowsFromKey (e.g. count was reduced). */
  extraRows(s: FormSection) {
    this.tick();
    if (!s.rowsFromKey) return 0;
    const n = num(this.answers()?.[s.rowsFromKey]);
    return n == null ? 0 : Math.max(0, this.rows(s).length - Math.floor(n));
  }

  addSecRow(s: FormSection) {
    if (!s.key || !this.canAddRow(s)) return;
    this.answers()[s.key] = [...this.rows(s), {}];
    this.emit();
  }

  async delSecRow(s: FormSection, i: number) {
    if (!s.key) return;
    const ok = await this.dialog.confirm({ title: 'Remove row?', message: `Row ${i + 1} of "${s.title}" and its answers will be removed.`, okText: 'Remove', kind: 'danger' });
    if (!ok) return;
    const l = [...this.rows(s)];
    l.splice(i, 1);
    this.answers()[s.key] = l;
    this.emit();
  }

  rowTitle(s: FormSection, row: any, i: number) {
    const first = s.fields.find((f) => ['text', 'select', 'radio'].includes(f.type) && row?.[f.key]);
    return `#${i + 1}${first ? ' · ' + row[first.key] : ''}`;
  }

  /** Length (m) for an interval-photo field: linked field from the row first, then the whole form. */
  linkedLength(f: FormField, ctx: any) {
    this.tick();
    return f.lengthKey ? toNum(ctx?.[f.lengthKey]) : null;
  }

  /** Makes sure every repeatable section has an answer array with at least its minimum rows. */
  private ensureRows() {
    const a = this.answers();
    if (!a) return;
    for (const s of this.schema()?.sections || []) {
      if (!s.repeatable || !s.key) continue;
      if (!Array.isArray(a[s.key])) a[s.key] = [];
      if (this.readonly()) continue;
      const want = Math.min(minRowsOf(s, a), this.maxRows(s));
      while (a[s.key].length < want) a[s.key].push({});
    }
  }
}
