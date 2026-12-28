import { Component, ContentChild, TemplateRef, computed, effect, inject, input, output, signal } from '@angular/core';
import { NgTemplateOutlet, DecimalPipe, DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../../../core/services/api.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { IconComponent } from '../icon/icon.component';

export interface Col {
  key: string;
  label: string;
  type?: 'text' | 'number' | 'date' | 'badge' | 'score';
  width?: string;
  hideMobile?: boolean;
  value?: (row: any) => any;
}

export interface PivotSpec {
  rows: string[];
  cols?: string[];
  values?: { key: string; fn: 'count' | 'sum' | 'average' | 'min' | 'max' }[];
}

@Component({
  selector: 'app-data-table',
  imports: [IconComponent, FormsModule, NgTemplateOutlet, DecimalPipe, DatePipe],
  templateUrl: './data-table.component.html',
  styleUrl: './data-table.component.scss',
})
export class DataTableComponent {
  private api = inject(ApiService);
  private toast = inject(ToastService);

  title = input<string>('');
  columns = input.required<Col[]>();
  rows = input<any[]>([]);
  pivot = input<PivotSpec | null>(null);
  clickable = input(false);
  emptyText = input('No records found');
  rowClick = output<any>();

  @ContentChild('actions') actions?: TemplateRef<any>;

  q = signal('');
  sortKey = signal<string | null>(null);
  sortDir = signal<1 | -1>(1);
  page = signal(0);
  pageSize = signal(25);
  busy = signal(false);

  constructor() {
    effect(() => {
      this.rows();
      this.page.set(0);
    });
  }

  filtered = computed(() => {
    const q = this.q().trim().toLowerCase();
    let list = this.rows() || [];
    if (q) list = list.filter((r) => this.columns().some((c) => String(this.val(r, c) ?? '').toLowerCase().includes(q)));
    const k = this.sortKey();
    if (k) {
      const col = this.columns().find((c) => c.key === k)!;
      const d = this.sortDir();
      list = [...list].sort((a, b) => {
        const x = this.val(a, col), y = this.val(b, col);
        if (x == null) return 1;
        if (y == null) return -1;
        return (typeof x === 'number' && typeof y === 'number' ? x - y : String(x).localeCompare(String(y))) * d;
      });
    }
    return list;
  });

  pages = computed(() => Math.max(1, Math.ceil(this.filtered().length / this.pageSize())));
  pageRows = computed(() => this.filtered().slice(this.page() * this.pageSize(), (this.page() + 1) * this.pageSize()));

  val(r: any, c: Col) {
    return c.value ? c.value(r) : r?.[c.key];
  }

  pretty(v: any) {
    return v == null ? '' : String(v).replace(/_/g, ' ');
  }

  sortBy(k: string) {
    if (this.sortKey() === k) this.sortDir.set(this.sortDir() === 1 ? -1 : 1);
    else {
      this.sortKey.set(k);
      this.sortDir.set(1);
    }
  }

  private exportRows() {
    return this.filtered().map((r) => {
      const o: any = {};
      for (const c of this.columns()) {
        const v = this.val(r, c);
        o[c.key] = v == null ? null : typeof v === 'number' || typeof v === 'boolean' ? v : String(v);
      }
      return o;
    });
  }

  private fileName(ext: string) {
    return `${(this.title() || 'export').replace(/[^\w-]+/g, '_')}_${new Date().toISOString().slice(0, 10)}.${ext}`;
  }

  async excel() {
    this.busy.set(true);
    try {
      await this.api.download('/api/export/xlsx', this.fileName('xlsx'), {
        title: this.title(),
        columns: this.columns().map((c) => ({ key: c.key, label: c.label })),
        rows: this.exportRows(),
        pivot: this.pivot(),
      });
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async pdf() {
    this.busy.set(true);
    try {
      await this.api.download('/api/export/pdf', this.fileName('pdf'), {
        title: this.title(),
        columns: this.columns().map((c) => ({ key: c.key, label: c.label })),
        rows: this.exportRows(),
      });
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  private delimited(sep: string) {
    const esc = (v: any) => {
      const s = v == null ? '' : String(v);
      return /[",\n\t]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
    };
    const head = this.columns().map((c) => esc(c.label)).join(sep);
    const body = this.exportRows().map((r) => this.columns().map((c) => esc(r[c.key])).join(sep));
    return [head, ...body].join('\n');
  }

  csv() {
    const blob = new Blob(['\ufeff' + this.delimited(',')], { type: 'text/csv;charset=utf-8' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = this.fileName('csv');
    a.click();
  }

  async copy() {
    try {
      await navigator.clipboard.writeText(this.delimited('\t'));
      this.toast.ok('Copied - paste into Excel or Sheets');
    } catch {
      this.toast.err('Clipboard not available');
    }
  }

  print() {
    const esc = (s: any) => String(s ?? '').replace(/[&<>]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;' })[c]!);
    const rows = this.exportRows();
    const html = `<!doctype html><html><head><title>${esc(this.title())}</title><style>
      body{font-family:system-ui,Arial;margin:16px;color:#111} h2{color:#1b5e20;margin:0 0 4px}
      small{color:#666} table{border-collapse:collapse;width:100%;margin-top:10px;font-size:11px}
      th{background:#1b5e20;color:#fff;text-align:left} th,td{border:1px solid #ccc;padding:4px 6px}
      tr:nth-child(even) td{background:#f1f8e9}</style></head><body>
      <h2>${esc(this.title())}</h2><small>CAMPA TPM&amp;E Portal · ${new Date().toLocaleString()} · ${rows.length} record(s)</small>
      <table><thead><tr>${this.columns().map((c) => `<th>${esc(c.label)}</th>`).join('')}</tr></thead>
      <tbody>${rows.map((r) => `<tr>${this.columns().map((c) => `<td>${esc(r[c.key])}</td>`).join('')}</tr>`).join('')}</tbody></table>
      <script>window.onload=()=>{window.print();}</script></body></html>`;
    const w = window.open('', '_blank');
    if (!w) return this.toast.err('Allow pop-ups to print');
    w.document.write(html);
    w.document.close();
  }
}
