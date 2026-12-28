import { Injectable, NgZone, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';

interface TranslateResult {
  targetLanguage: string;
  translations: (string | null)[];
  complete: boolean;
}

/** What was rendered by Angular (src) and what we wrote in its place (out). */
interface Slot {
  src: string;
  out: string;
}

type Target = { node: Text; attr?: undefined } | { node: Element; attr: string };

const SKIP_TAGS = new Set(['SCRIPT', 'STYLE', 'NOSCRIPT', 'CODE', 'PRE', 'TEXTAREA', 'KBD', 'SAMP', 'VAR']);
const ATTRS = ['placeholder', 'title', 'aria-label', 'alt'];
const BUTTON_INPUTS = new Set(['button', 'submit', 'reset']);
const BATCH = 120;
const MAX_RETRIES = 2;
const RETRY_DELAY_MS = 3000;
const CACHE_PREFIX = 'ui.tr.';
const CACHE_LIMIT = 6000;

/**
 * Whole-site translation through Bhashini (via the backend /api/i18n/translate proxy).
 *
 * Walks the rendered DOM, translates every visible English text node and user-facing attribute
 * (placeholder, title, aria-label, alt, button values), and keeps up with Angular re-renders using
 * a MutationObserver. The English text Angular rendered is remembered per node, so switching to
 * another language or back to English never re-translates already translated text.
 *
 * Opt out for a subtree with translate="no", class "notranslate" or "bhashini-skip-translation".
 * Form field values are never touched, so data entry and form logic keep working on English values.
 */
@Injectable({ providedIn: 'root' })
export class BhashiniTranslatorService {
  private http = inject(HttpClient);
  private zone = inject(NgZone);

  /** Number of texts waiting for Bhashini - drives the "Translating..." hint. */
  readonly pending = signal(0);
  /** Set when Bhashini could not translate part of the page. */
  readonly degraded = signal(false);

  private lang = 'en';
  private observer?: MutationObserver;
  private textSlots = new WeakMap<Text, Slot>();
  private attrSlots = new WeakMap<Element, Map<string, Slot>>();
  private cache = new Map<string, Map<string, string>>();
  private waiting = new Map<string, Target[]>();
  private dirty = new Set<Node>();
  private flushTimer?: ReturnType<typeof setTimeout>;
  private scanTimer?: ReturnType<typeof setTimeout>;
  private persistTimer?: ReturnType<typeof setTimeout>;
  private inFlight = 0;
  /** Retry count per text the server could not translate within its time budget. */
  private retries = new Map<string, number>();

  /** Switches the page to `lang` ('en' restores the original English). */
  use(lang: string) {
    if (typeof document === 'undefined' || !document.body) return;
    this.lang = lang;
    this.waiting.clear();
    this.retries.clear();
    this.pending.set(0);
    this.degraded.set(false);
    if (lang === 'en') {
      this.observer?.disconnect();
      this.observer = undefined;
      this.walk(document.body, true);
      this.restoreTitle();
      return;
    }
    this.loadCache(lang);
    this.observe();
    this.walk(document.body, false);
    this.translateTitle();
    // Angular re-renders t-pipe bindings after the language signal changes; catch them too.
    this.scheduleScan(document.body);
  }

  // ---------------------------------------------------------------------------------------------
  // DOM traversal

  private observe() {
    if (this.observer) return;
    this.zone.runOutsideAngular(() => {
      this.observer = new MutationObserver((records) => {
        for (const r of records) {
          if (r.type === 'childList') r.addedNodes.forEach((n) => this.dirty.add(n));
          else this.dirty.add(r.target);
        }
        this.scheduleScan();
      });
      this.observer.observe(document.body, {
        subtree: true,
        childList: true,
        characterData: true,
        attributes: true,
        attributeFilter: [...ATTRS, 'value'],
      });
      const title = document.querySelector('title');
      if (title) this.observer.observe(title, { childList: true, characterData: true, subtree: true });
    });
  }

  private scheduleScan(node?: Node) {
    if (node) this.dirty.add(node);
    if (this.scanTimer) return;
    this.scanTimer = setTimeout(() => {
      this.scanTimer = undefined;
      const nodes = [...this.dirty];
      this.dirty.clear();
      if (this.lang === 'en') return;
      for (const n of nodes) {
        if (!n.isConnected) continue;
        if (n.parentNode?.nodeName === 'TITLE' || n.nodeName === 'TITLE') {
          this.translateTitle();
          continue;
        }
        if (n.nodeType === Node.TEXT_NODE) {
          if (!this.skipped(n.parentElement)) this.visitText(n as Text, false);
        } else if (n.nodeType === Node.ELEMENT_NODE && !this.skipped(n as Element)) {
          this.walk(n, false);
        }
      }
    }, 40);
  }

  /** True when the element or an ancestor opted out of translation. */
  private skipped(el: Element | null): boolean {
    for (let e = el; e; e = e.parentElement) {
      if (this.isOptOut(e)) return true;
    }
    return false;
  }

  private isOptOut(e: Element): boolean {
    return (
      SKIP_TAGS.has(e.tagName) ||
      e.getAttribute('translate') === 'no' ||
      e.classList.contains('notranslate') ||
      e.classList.contains('bhashini-skip-translation') ||
      (e as HTMLElement).isContentEditable === true
    );
  }

  private walk(root: Node, restore: boolean) {
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT, {
      acceptNode: (n) =>
        n.nodeType === Node.ELEMENT_NODE && this.isOptOut(n as Element) ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_ACCEPT,
    });
    if (root.nodeType === Node.ELEMENT_NODE) this.visitElement(root as Element, restore);
    for (let n = walker.nextNode(); n; n = walker.nextNode()) {
      if (n.nodeType === Node.TEXT_NODE) this.visitText(n as Text, restore);
      else this.visitElement(n as Element, restore);
    }
  }

  private visitText(node: Text, restore: boolean) {
    const raw = node.data;
    const slot = this.textSlots.get(node);
    if (restore) {
      if (slot && raw === slot.out) node.data = slot.src;
      this.textSlots.delete(node);
      return;
    }
    const src = slot && raw === slot.out ? slot.src : raw;
    if (!slot || src !== slot.src) this.textSlots.set(node, { src, out: raw });
    this.request(src, { node });
  }

  private visitElement(el: Element, restore: boolean) {
    const attrs = el.tagName === 'INPUT' && BUTTON_INPUTS.has((el as HTMLInputElement).type) ? [...ATTRS, 'value'] : ATTRS;
    for (const a of attrs) {
      const raw = el.getAttribute(a);
      if (raw == null) continue;
      let slots = this.attrSlots.get(el);
      const slot = slots?.get(a);
      if (restore) {
        if (slot && raw === slot.out) el.setAttribute(a, slot.src);
        slots?.delete(a);
        continue;
      }
      const src = slot && raw === slot.out ? slot.src : raw;
      if (!slots) this.attrSlots.set(el, (slots = new Map()));
      if (!slot || src !== slot.src) slots.set(a, { src, out: raw });
      this.request(src, { node: el, attr: a });
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Translation

  private request(src: string, target: Target) {
    const core = src.trim();
    if (!translatable(core)) return;
    const hit = this.cache.get(this.lang)?.get(core);
    if (hit !== undefined) {
      this.apply(target, src, core, hit);
      return;
    }
    const list = this.waiting.get(core);
    if (list) list.push(target);
    else {
      this.waiting.set(core, [target]);
      this.pending.set(this.waiting.size);
    }
    this.scheduleFlush();
  }

  private scheduleFlush() {
    if (this.flushTimer || this.inFlight >= 3) return;
    this.flushTimer = setTimeout(() => {
      this.flushTimer = undefined;
      void this.flush();
    }, 60);
  }

  private async flush() {
    const lang = this.lang;
    const texts = [...this.waiting.keys()].slice(0, BATCH);
    if (!texts.length || lang === 'en') return;
    const targets = texts.map((t) => this.waiting.get(t) ?? []);
    texts.forEach((t) => this.waiting.delete(t));
    this.inFlight++;
    if (this.waiting.size) this.scheduleFlush();
    try {
      const res = await firstValueFrom(
        this.http.post<TranslateResult>('/api/i18n/translate', { targetLanguage: lang, texts }),
      );
      if (lang !== this.lang) return;
      const map = this.cacheFor(lang);
      const retry: number[] = [];
      res.translations.forEach((out, i) => {
        const core = texts[i];
        if (!out || out === core) {
          // The server answers within its budget and keeps translating in the background,
          // so an incomplete batch is asked again shortly (served from the server cache then).
          if (!res.complete && (this.retries.get(core) ?? 0) < MAX_RETRIES) retry.push(i);
          return;
        }
        this.retries.delete(core);
        map.set(core, out);
        for (const t of targets[i]) this.applyIfCurrent(t, core, out);
      });
      this.persistSoon(lang);
      if (!res.complete && !retry.length) this.degraded.set(true);
      if (retry.length) this.retryLater(lang, retry.map((i) => texts[i]), retry.map((i) => targets[i]));
    } catch {
      if (lang === this.lang) this.degraded.set(true);
    } finally {
      this.inFlight--;
      this.pending.set(this.waiting.size);
      if (this.waiting.size) this.scheduleFlush();
    }
  }

  private retryLater(lang: string, texts: string[], targets: Target[][]) {
    texts.forEach((t) => this.retries.set(t, (this.retries.get(t) ?? 0) + 1));
    setTimeout(() => {
      if (lang !== this.lang) return;
      texts.forEach((core, i) => {
        const list = this.waiting.get(core);
        if (list) list.push(...targets[i]);
        else this.waiting.set(core, [...targets[i]]);
      });
      this.pending.set(this.waiting.size);
      this.scheduleFlush();
    }, RETRY_DELAY_MS);
  }

  /** Applies a translation only if the node still shows the English it was requested for. */
  private applyIfCurrent(t: Target, core: string, out: string) {
    if (!t.node.isConnected) return;
    const slot = t.attr ? this.attrSlots.get(t.node as Element)?.get(t.attr) : this.textSlots.get(t.node as Text);
    if (!slot || slot.src.trim() !== core) return;
    const raw = t.attr ? (t.node as Element).getAttribute(t.attr) : (t.node as Text).data;
    if (raw !== slot.out) return;
    this.apply(t, slot.src, core, out);
  }

  private apply(t: Target, src: string, core: string, out: string) {
    const start = src.indexOf(core);
    const value = src.slice(0, start) + out + src.slice(start + core.length);
    if (t.attr) {
      const el = t.node as Element;
      const slot = this.attrSlots.get(el)?.get(t.attr);
      if (slot) slot.out = value;
      if (el.getAttribute(t.attr) !== value) el.setAttribute(t.attr, value);
    } else {
      const node = t.node as Text;
      const slot = this.textSlots.get(node);
      if (slot) slot.out = value;
      if (node.data !== value) node.data = value;
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Document title

  private titleSrc?: string;
  private titleOut?: string;

  private translateTitle() {
    const raw = document.title;
    const src = this.titleOut !== undefined && raw === this.titleOut ? this.titleSrc! : raw;
    this.titleSrc = src;
    const core = src.trim();
    if (!translatable(core)) return;
    const hit = this.cache.get(this.lang)?.get(core);
    if (hit) {
      this.titleOut = hit;
      document.title = hit;
      return;
    }
    const lang = this.lang;
    firstValueFrom(this.http.post<TranslateResult>('/api/i18n/translate', { targetLanguage: lang, texts: [core] }))
      .then((r) => {
        const out = r.translations[0];
        if (!out || lang !== this.lang || document.title !== src) return;
        this.cacheFor(lang).set(core, out);
        this.titleOut = out;
        document.title = out;
      })
      .catch(() => undefined);
  }

  private restoreTitle() {
    if (this.titleOut !== undefined && document.title === this.titleOut && this.titleSrc) document.title = this.titleSrc;
    this.titleOut = undefined;
  }

  // ---------------------------------------------------------------------------------------------
  // Client cache (localStorage) so repeat visits render translated text instantly

  private cacheFor(lang: string) {
    let m = this.cache.get(lang);
    if (!m) this.cache.set(lang, (m = new Map()));
    return m;
  }

  private loadCache(lang: string) {
    if (this.cache.has(lang)) return;
    const m = this.cacheFor(lang);
    try {
      const raw = localStorage.getItem(CACHE_PREFIX + lang);
      if (raw) for (const [k, v] of JSON.parse(raw) as [string, string][]) m.set(k, v);
    } catch {
      // corrupt or unavailable storage - start empty
    }
  }

  private persistSoon(lang: string) {
    clearTimeout(this.persistTimer);
    this.persistTimer = setTimeout(() => {
      const m = this.cache.get(lang);
      if (!m) return;
      const entries = [...m.entries()].slice(-CACHE_LIMIT);
      try {
        localStorage.setItem(CACHE_PREFIX + lang, JSON.stringify(entries));
      } catch {
        // quota exceeded - keep the in-memory cache only
      }
    }, 1500);
  }
}

/** Only real words are sent: skips numbers, codes (FC/CP/W/393280/2026), e-mails, URLs and symbols. */
export function translatable(s: string): boolean {
  if (s.length < 2 || s.length > 4000) return false;
  if (!/[A-Za-z]{2,}/.test(s)) return false;
  if (/^(https?:\/\/|www\.)\S+$/i.test(s)) return false;
  if (/^[\w.+-]+@[\w-]+\.[\w.-]+$/.test(s)) return false;
  if (/^[A-Z0-9][A-Z0-9/_\-.:#]*$/.test(s) && /[0-9/_\-.:#]/.test(s)) return false;
  // Initials and acronyms (FO, CA, ANR, APO, KML) and single tokens mixing letters and digits (usernames, ids)
  if (/^[A-Z]{2,4}$/.test(s)) return false;
  if (!/\s/.test(s) && /\d/.test(s)) return false;
  return true;
}
