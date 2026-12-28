import { DOCUMENT } from '@angular/common';
import { Injectable, NgZone, inject } from '@angular/core';

/** Above this many options the popup shows a search box. */
const SEARCH_FROM = 8;

/**
 * Replaces the browser's native dropdown of every single-value <select> on mouse/pen devices with a popup that stays
 * inside the viewport, wraps long option labels and can be searched. The <select> itself stays the source of truth:
 * picking an option sets `selectedIndex` and dispatches `input`/`change`, so ngModel, reactive forms and (change)
 * handlers keep working unchanged. Touch devices keep the native picker (best on iOS/Android).
 * Opt out per element with `data-native`.
 */
@Injectable({ providedIn: 'root' })
export class SelectPopupService {
  private doc = inject(DOCUMENT);
  private zone = inject(NgZone);
  private select: HTMLSelectElement | null = null;
  private panel: HTMLDivElement | null = null;
  private list: HTMLDivElement | null = null;
  private search: HTMLInputElement | null = null;
  private items: { el: HTMLElement; index: number; text: string }[] = [];
  private active = -1;
  private started = false;

  init() {
    if (this.started || typeof window === 'undefined') return;
    this.started = true;
    this.zone.runOutsideAngular(() => {
      this.doc.addEventListener('mousedown', (e) => this.onMouseDown(e), true);
      this.doc.addEventListener('keydown', (e) => this.onSelectKey(e), true);
      window.addEventListener('resize', () => this.close());
      this.doc.addEventListener('scroll', (e) => {
        if (this.panel && !this.panel.contains(e.target as Node)) this.close();
      }, true);
    });
  }

  private enhanced(t: EventTarget | null): t is HTMLSelectElement {
    if (!(t instanceof HTMLSelectElement)) return false;
    if (t.multiple || t.size > 1 || t.disabled || t.hasAttribute('data-native')) return false;
    return !window.matchMedia?.('(pointer: coarse)').matches;
  }

  private onMouseDown(e: MouseEvent) {
    const t = e.target as Node;
    if (this.panel?.contains(t)) return;
    if (this.enhanced(e.target) && e.button === 0) {
      e.preventDefault();
      const same = this.select === e.target;
      this.close();
      if (!same) this.open(e.target);
      return;
    }
    this.close();
  }

  private onSelectKey(e: KeyboardEvent) {
    if (!this.enhanced(e.target) || this.panel) return;
    const opens = e.key === 'Enter' || e.key === ' ' || e.key === 'F4' || (e.altKey && (e.key === 'ArrowDown' || e.key === 'ArrowUp'));
    if (!opens) return;
    e.preventDefault();
    this.open(e.target);
  }

  private open(sel: HTMLSelectElement) {
    this.select = sel;
    sel.focus({ preventScroll: true });
    const d = this.doc;
    const panel = d.createElement('div');
    panel.className = 'sel-pop';
    panel.setAttribute('role', 'dialog');
    const opts = Array.from(sel.options);
    if (opts.length > SEARCH_FROM) {
      const s = d.createElement('input');
      s.type = 'search';
      s.className = 'sel-pop-q';
      s.placeholder = 'Search…';
      s.setAttribute('aria-label', 'Search options');
      s.addEventListener('input', () => this.filter(s.value));
      s.addEventListener('keydown', (e) => this.onPanelKey(e));
      panel.appendChild(s);
      this.search = s;
    }
    const list = d.createElement('div');
    list.className = 'sel-pop-list';
    list.setAttribute('role', 'listbox');
    list.tabIndex = -1;
    list.addEventListener('keydown', (e) => this.onPanelKey(e));
    this.items = [];
    let group: HTMLOptGroupElement | null = null;
    opts.forEach((o, index) => {
      if (o.hidden) return;
      const g = o.parentElement instanceof HTMLOptGroupElement ? o.parentElement : null;
      if (g && g !== group) {
        const h = d.createElement('div');
        h.className = 'sel-pop-grp';
        h.textContent = g.label;
        list.appendChild(h);
      }
      group = g;
      const el = d.createElement('div');
      el.className = 'sel-pop-opt';
      el.setAttribute('role', 'option');
      el.textContent = o.text;
      el.title = o.text;
      if (index === sel.selectedIndex) {
        el.classList.add('sel');
        el.setAttribute('aria-selected', 'true');
      }
      if (o.disabled || g?.disabled) el.setAttribute('aria-disabled', 'true');
      else el.addEventListener('click', () => this.pick(index));
      el.addEventListener('mousemove', () => this.highlight(this.items.findIndex((i) => i.el === el)));
      list.appendChild(el);
      this.items.push({ el, index, text: o.text.toLowerCase() });
    });
    panel.appendChild(list);
    // Inside a modal <dialog> everything outside it is inert and painted below it, so mount the popup in the dialog
    // and lift it into the top layer (popover) so it is drawn above the dialog and its backdrop.
    (sel.closest('dialog') ?? d.body).appendChild(panel);
    if (typeof panel.showPopover === 'function') {
      panel.setAttribute('popover', 'manual');
      try {
        panel.showPopover();
      } catch {
        /* not supported - fixed positioning + z-index still apply */
      }
    }
    this.panel = panel;
    this.list = list;
    this.place();
    this.highlight(Math.max(0, this.items.findIndex((i) => i.index === sel.selectedIndex)));
    (this.search ?? list).focus({ preventScroll: true });
  }

  /** Keeps the popup fully on screen: below the field if it fits, otherwise above; never wider than the viewport. */
  private place() {
    const sel = this.select!, panel = this.panel!, list = this.list!;
    const r = sel.getBoundingClientRect();
    const vw = window.innerWidth, vh = window.innerHeight, gap = 8;
    const width = Math.min(Math.max(r.width, 260), 520, vw - gap * 2);
    const left = Math.min(Math.max(gap, r.left), vw - width - gap);
    panel.style.width = `${width}px`;
    panel.style.left = `${left}px`;
    const below = vh - r.bottom - gap * 2, above = r.top - gap * 2;
    const searchH = this.search ? 46 : 0;
    const want = Math.min(list.scrollHeight + searchH + 8, 380);
    const down = below >= Math.min(want, 220) || below >= above;
    const room = Math.max(120, down ? below : above);
    list.style.maxHeight = `${Math.min(want, room) - searchH - 8}px`;
    const h = panel.getBoundingClientRect().height;
    panel.style.top = `${down ? r.bottom + 4 : Math.max(gap, r.top - 4 - h)}px`;
  }

  private filter(q: string) {
    const n = q.trim().toLowerCase();
    let first = -1;
    this.items.forEach((it, i) => {
      const show = !n || it.text.includes(n);
      it.el.hidden = !show;
      if (show && first < 0) first = i;
    });
    this.list!.querySelectorAll<HTMLElement>('.sel-pop-grp').forEach((h) => {
      let s = h.nextElementSibling as HTMLElement | null, any = false;
      while (s && !s.classList.contains('sel-pop-grp')) {
        if (!s.hidden) any = true;
        s = s.nextElementSibling as HTMLElement | null;
      }
      h.hidden = !any;
    });
    this.highlight(first);
  }

  private highlight(i: number) {
    this.items[this.active]?.el.classList.remove('act');
    this.active = i;
    const it = this.items[i];
    if (!it) return;
    it.el.classList.add('act');
    it.el.scrollIntoView?.({ block: 'nearest' });
  }

  private move(step: number) {
    let i = this.active;
    for (let n = 0; n < this.items.length; n++) {
      i = (i + step + this.items.length) % this.items.length;
      const el = this.items[i].el;
      if (!el.hidden && !el.hasAttribute('aria-disabled')) return this.highlight(i);
    }
  }

  private onPanelKey(e: KeyboardEvent) {
    switch (e.key) {
      case 'ArrowDown': e.preventDefault(); this.move(1); break;
      case 'ArrowUp': e.preventDefault(); this.move(-1); break;
      case 'Enter': {
        e.preventDefault();
        const it = this.items[this.active];
        if (it && !it.el.hidden && !it.el.hasAttribute('aria-disabled')) this.pick(it.index);
        break;
      }
      case 'Escape': e.preventDefault(); e.stopPropagation(); this.close(true); break;
      case 'Tab': this.close(true); break;
    }
  }

  private pick(index: number) {
    const sel = this.select!;
    const changed = sel.selectedIndex !== index;
    this.close(true);
    if (!changed) return;
    sel.selectedIndex = index;
    this.zone.run(() => {
      sel.dispatchEvent(new Event('input', { bubbles: true }));
      sel.dispatchEvent(new Event('change', { bubbles: true }));
    });
  }

  close(refocus = false) {
    if (!this.panel) {
      this.select = null;
      return;
    }
    this.panel.remove();
    if (refocus) this.select?.focus({ preventScroll: true });
    this.panel = this.list = this.search = this.select = null;
    this.items = [];
    this.active = -1;
  }
}
