/**
 * Calculated fields, interval photographs and repeatable rows of dynamic forms.
 * Mirror of backend validation/FieldMath.java - keep both in sync.
 */
import { FormField, FormSchema, FormSection, IntervalTier } from '../../core/models/models';

/** BR default: up to 1 km every 250 m, 1-5 km every 500 m, 5-20 km every 1 km, 20-50 km every 2 km, beyond every 5 km. */
export const DEFAULT_TIERS: IntervalTier[] = [
  { upTo: 1000, every: 250 },
  { upTo: 5000, every: 500 },
  { upTo: 20000, every: 1000 },
  { upTo: 50000, every: 2000 },
  { upTo: null, every: 5000 },
];
export const MAX_POINTS = 500;

export interface IntervalPoint {
  atM: number;
  fileId?: number;
  fileName?: string;
  contentType?: string;
  url?: string;
  latitude?: number | null;
  longitude?: number | null;
  capturedAt?: string;
}

export interface IntervalValue {
  lengthM?: number | null;
  points: IntervalPoint[];
}

// ------------------------------------------------------------------ formula

export function formulaRefs(expr: string | undefined | null): string[] {
  const out: string[] = [];
  for (const m of (expr ?? '').matchAll(/\{([A-Za-z][A-Za-z0-9_]*)\}/g)) if (!out.includes(m[1])) out.push(m[1]);
  return out;
}

/** Returns an error message when the expression is not valid arithmetic, else null. */
export function formulaError(expr: string | undefined | null): string | null {
  try {
    parse(expr ?? '', () => 1);
    return null;
  } catch (e) {
    return (e as Error).message;
  }
}

/** Value of the formula, or null when a referenced value is missing or the result is not finite. */
export function evalFormula(expr: string | undefined | null, lookup: (key: string) => number | null): number | null {
  if (!expr || !expr.trim()) return null;
  try {
    const v = parse(expr, lookup);
    return v == null || !Number.isFinite(v) ? null : v;
  } catch {
    return null;
  }
}

function parse(s: string, lookup: (key: string) => number | null): number | null {
  let i = 0;
  let missing = false;
  const skip = () => { while (i < s.length && /\s/.test(s[i])) i++; };
  const expr = (): number => {
    let v = term();
    for (skip(); i < s.length && (s[i] === '+' || s[i] === '-'); skip()) {
      const op = s[i++];
      const r = term();
      v = op === '+' ? v + r : v - r;
    }
    return v;
  };
  const term = (): number => {
    let v = factor();
    for (skip(); i < s.length && (s[i] === '*' || s[i] === '/'); skip()) {
      const op = s[i++];
      const r = factor();
      v = op === '*' ? v * r : v / r;
    }
    return v;
  };
  const factor = (): number => {
    skip();
    if (i >= s.length) throw new Error('Formula ends unexpectedly');
    const c = s[i];
    if (c === '-') { i++; return -factor(); }
    if (c === '+') { i++; return factor(); }
    if (c === '(') {
      i++;
      const v = expr();
      skip();
      if (s[i] !== ')') throw new Error("Missing ')' in formula");
      i++;
      return v;
    }
    if (c === '{') {
      const end = s.indexOf('}', i);
      if (end < 0) throw new Error("Missing '}' in formula");
      const key = s.substring(i + 1, end).trim();
      if (!/^[A-Za-z][A-Za-z0-9_]*$/.test(key)) throw new Error(`Invalid field reference '${key}'`);
      i = end + 1;
      const v = lookup(key);
      if (v == null) { missing = true; return 0; }
      return v;
    }
    const start = i;
    while (i < s.length && /[0-9.]/.test(s[i])) i++;
    if (start === i) throw new Error(`Unexpected '${c}' in formula`);
    const n = Number(s.substring(start, i));
    if (Number.isNaN(n)) throw new Error('Invalid number in formula');
    return n;
  };
  const v = expr();
  skip();
  if (i < s.length) throw new Error(`Unexpected '${s[i]}' in formula`);
  return missing ? null : v;
}

export function toNum(v: unknown): number | null {
  if (v == null || v === '' || typeof v === 'object' || typeof v === 'boolean') return null;
  const n = Number(v);
  return Number.isFinite(n) ? n : null;
}

export function roundTo(v: number, decimals = 2): number {
  const p = Math.pow(10, Math.max(0, Math.min(6, decimals)));
  return Math.round(v * p) / p;
}

// ------------------------------------------------------------------ interval photographs

export function intervalFor(f: FormField, length: number): number {
  if (f.intervalMode === 'fixed') return f.interval && f.interval > 0 ? f.interval : 100;
  const tiers = f.tiers?.length ? f.tiers : DEFAULT_TIERS;
  let last = 0;
  for (const t of tiers) {
    last = t.every;
    if ((t.upTo == null || length <= t.upTo) && t.every > 0) return t.every;
  }
  return last > 0 ? last : 5000;
}

/** Chainages (m) needing a photograph: 0, every, 2 x every ... and the end point. */
export function intervalPoints(f: FormField, length: number | null): number[] {
  const out: number[] = [];
  if (length == null || length <= 0) return out;
  const every = intervalFor(f, length);
  const cap = f.maxPoints ?? MAX_POINTS;
  for (let d = 0; d < length - 1e-9 && out.length < cap; d += every) out.push(roundTo(d));
  if (out.length < cap) out.push(roundTo(length));
  return out;
}

/** Length for an interval-photo field: the linked field (row first, then the whole form) or the value's own lengthM. */
export function intervalLength(f: FormField, value: IntervalValue | null | undefined, scope: Record<string, any>): number | null {
  if (f.lengthKey) return toNum(scope[f.lengthKey]);
  return toNum(value?.lengthM);
}

export function intervalDone(f: FormField, value: IntervalValue | null | undefined, scope: Record<string, any>): { got: number; need: number } {
  const pts = intervalPoints(f, intervalLength(f, value, scope));
  const have = value?.points ?? [];
  const got = pts.filter((p) => have.some((h) => h.fileId != null && Math.abs(h.atM - p) < 0.01)).length;
  return { got, need: pts.length };
}

export function formatM(m: number): string {
  return m >= 1000 ? `${roundTo(m / 1000, 3)} km` : `${roundTo(m)} m`;
}

export function tiersText(tiers: IntervalTier[] | undefined): string {
  return (tiers?.length ? tiers : DEFAULT_TIERS).map((t) => `${t.upTo == null ? '*' : t.upTo}:${t.every}`).join('\n');
}

/** Parses "upTo:every" lines (metres, '*' = beyond); returns null when a line is invalid. */
export function parseTiers(text: string): IntervalTier[] | null {
  const out: IntervalTier[] = [];
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (!line) continue;
    const m = /^(\*|\d+(?:\.\d+)?)\s*[:=]\s*(\d+(?:\.\d+)?)$/.exec(line);
    if (!m || Number(m[2]) <= 0) return null;
    out.push({ upTo: m[1] === '*' ? null : Number(m[1]), every: Number(m[2]) });
  }
  return out;
}

// ------------------------------------------------------------------ answers walk

function applyFormulas(section: FormSection, target: Record<string, any>, answers: Record<string, any>): boolean {
  let changed = false;
  for (const f of section.fields) {
    if (f.type !== 'formula') continue;
    const v = evalFormula(f.formula, (k) => toNum(k in target ? target[k] : answers[k]) ?? toNum(answers[k]));
    const next = v == null ? null : roundTo(v, f.decimals ?? 2);
    if (target[f.key] !== next) {
      target[f.key] = next;
      changed = true;
    }
  }
  return changed;
}

/** Recomputes every formula (top level and repeatable rows) in place; returns true when something changed. */
export function recomputeFormulas(schema: FormSchema | null | undefined, answers: Record<string, any>): boolean {
  if (!schema) return false;
  let changed = false;
  for (let pass = 0; pass < 3; pass++) {
    let any = false;
    for (const s of schema.sections) {
      if (s.repeatable && s.key) {
        const rows = answers[s.key];
        if (Array.isArray(rows)) for (const r of rows) if (r && typeof r === 'object') any = applyFormulas(s, r, answers) || any;
      } else {
        any = applyFormulas(s, answers, answers) || any;
      }
    }
    changed = changed || any;
    if (!any) break;
  }
  return changed;
}

/** Minimum rows of a repeatable section: its minRows or the number in its rowsFromKey field. */
export function minRowsOf(s: FormSection, answers: Record<string, any>): number {
  let min = s.minRows ?? 0;
  if (s.rowsFromKey) {
    const n = toNum(answers[s.rowsFromKey]);
    if (n != null) min = Math.max(min, Math.floor(n));
  }
  return min;
}
