import { Injectable, inject } from '@angular/core';
import { ApiService, saveBlob } from './api.service';

export interface ExportColumn {
  key: string;
  label: string;
}

export interface ExportPivot {
  rows: string[];
  cols: string[];
  values: { key: string; fn: 'sum' | 'count' | 'avg' | 'min' | 'max' }[];
}

export interface ExportTable {
  title: string;
  columns: ExportColumn[];
  rows: Record<string, unknown>[];
  pivot?: ExportPivot | null;
}

export interface ImportResult {
  headers: string[];
  rows: Record<string, string>[];
}

/**
 * Single entry point for every export/import in the portal:
 * Excel (with pivot sheet) and PDF are rendered by the backend (/api/export/*),
 * CSV, JSON and print happen in the browser, imports parse CSV/JSON client-side.
 */
@Injectable({ providedIn: 'root' })
export class ExportImportService {
  private api = inject(ApiService);

  excel(t: ExportTable): Promise<void> {
    return this.api.download('/api/export/xlsx', fileName(t.title, 'xlsx'), this.payload(t, true));
  }

  pdf(t: ExportTable): Promise<void> {
    return this.api.download('/api/export/pdf', fileName(t.title, 'pdf'), this.payload(t, false));
  }

  /** Server generated file reachable by GET (e.g. an approved report or an inspection PDF). */
  file(url: string, name: string): Promise<void> {
    return this.api.download(url, name);
  }

  csv(t: ExportTable): void {
    const text = toDelimited(t.columns, t.rows, ',');
    saveBlob(new Blob(['\ufeff' + text], { type: 'text/csv;charset=utf-8' }), fileName(t.title, 'csv'));
  }

  json(name: string, data: unknown): void {
    saveBlob(new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' }), fileName(name, 'json'));
  }

  print(): void {
    window.print();
  }

  /** Opens the native file picker and resolves with the chosen file (null if cancelled). */
  pick(accept = '.csv,.json'): Promise<File | null> {
    return new Promise((resolve) => {
      const input = document.createElement('input');
      input.type = 'file';
      input.accept = accept;
      input.onchange = () => resolve(input.files?.[0] ?? null);
      input.addEventListener('cancel', () => resolve(null));
      input.click();
    });
  }

  async readCsv(file: File): Promise<ImportResult> {
    return parseCsv(await file.text());
  }

  async readJson<T = unknown>(file: File): Promise<T> {
    return JSON.parse(await file.text()) as T;
  }

  private payload(t: ExportTable, withPivot: boolean) {
    return {
      title: t.title,
      columns: t.columns,
      rows: t.rows.map((r) => {
        const o: Record<string, unknown> = {};
        for (const c of t.columns) {
          const v = r[c.key];
          o[c.key] = v == null ? null : typeof v === 'number' || typeof v === 'boolean' ? v : String(v);
        }
        return o;
      }),
      ...(withPivot && t.pivot ? { pivot: t.pivot } : {}),
    };
  }
}

export function fileName(title: string, ext: string): string {
  const base = (title || 'export').trim().replace(/[^\w-]+/g, '_').replace(/^_+|_+$/g, '') || 'export';
  return `${base}_${new Date().toISOString().slice(0, 10)}.${ext}`;
}

export function toDelimited(columns: ExportColumn[], rows: Record<string, unknown>[], sep = ','): string {
  const esc = (v: unknown) => {
    const s = v == null ? '' : String(v);
    return /[",\n\r\t]/.test(s) || s.includes(sep) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  const head = columns.map((c) => esc(c.label)).join(sep);
  const body = rows.map((r) => columns.map((c) => esc(r[c.key])).join(sep));
  return [head, ...body].join('\r\n');
}

/** RFC 4180 CSV parser (quoted fields, escaped quotes, CRLF, BOM). */
export function parseCsv(text: string): ImportResult {
  const src = text.replace(/^\ufeff/, '');
  const records: string[][] = [];
  let row: string[] = [];
  let field = '';
  let quoted = false;
  for (let i = 0; i < src.length; i++) {
    const ch = src[i];
    if (quoted) {
      if (ch === '"' && src[i + 1] === '"') {
        field += '"';
        i++;
      } else if (ch === '"') quoted = false;
      else field += ch;
    } else if (ch === '"') quoted = true;
    else if (ch === ',') {
      row.push(field);
      field = '';
    } else if (ch === '\n' || ch === '\r') {
      if (ch === '\r' && src[i + 1] === '\n') i++;
      row.push(field);
      records.push(row);
      row = [];
      field = '';
    } else field += ch;
  }
  if (field !== '' || row.length) {
    row.push(field);
    records.push(row);
  }
  const nonEmpty = records.filter((r) => r.some((c) => c.trim() !== ''));
  const headers = (nonEmpty.shift() ?? []).map((h) => h.trim());
  const rows = nonEmpty.map((r) => Object.fromEntries(headers.map((h, i) => [h, (r[i] ?? '').trim()])));
  return { headers, rows };
}
