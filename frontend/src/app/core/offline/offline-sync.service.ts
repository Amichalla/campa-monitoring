import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { HttpClient, HttpContext, HttpContextToken, HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { AuthService } from '../services/auth.service';
import { DraftItem, OfflineStore, OutboxItem } from './offline-store';

/** Requests sent by the sync engine must not trigger the global 401 → logout redirect. */
export const SKIP_LOGOUT = new HttpContextToken<boolean>(() => false);

export type QueueInput = Pick<OutboxItem, 'key' | 'method' | 'url' | 'body' | 'title'> & { order?: number };

/**
 * Offline-first outbox for field forms.
 * - Writes made without connectivity are stored in IndexedDB and replayed in order when the device is online.
 * - Connectivity is detected from online/offline events plus a periodic probe (captive portals report "online").
 * - If the session has expired, syncing pauses and {@link needLogin} asks the user to sign in; the queue survives logout.
 */
@Injectable({ providedIn: 'root' })
export class OfflineSyncService {
  private http = inject(HttpClient);
  private auth = inject(AuthService);
  private store = new OfflineStore();

  readonly online = signal(typeof navigator === 'undefined' ? true : navigator.onLine);
  readonly items = signal<OutboxItem[]>([]);
  readonly pending = computed(() => this.items().length);
  readonly syncing = signal(false);
  readonly needLogin = signal(false);
  /** Increments after each item is synced; carries the key so open pages can reload. */
  readonly lastSynced = signal<{ key: string; n: number } | null>(null);
  readonly lastResult = signal<{ ok: number; failed: number } | null>(null);

  private started = false;
  private n = 0;

  constructor() {
    effect(() => {
      // A (fresh) login resumes a paused sync.
      if (!this.auth.token()) return;
      untracked(() => {
        this.needLogin.set(false);
        void this.flush();
      });
    });
  }

  /** Called once from the root component. */
  start() {
    if (this.started || typeof window === 'undefined') return;
    this.started = true;
    window.addEventListener('online', () => this.setOnline(true));
    window.addEventListener('offline', () => this.setOnline(false));
    document.addEventListener('visibilitychange', () => document.visibilityState === 'visible' && this.flush());
    setInterval(() => this.flush(), 60000);
    void this.refresh().then(() => this.flush());
  }

  private setOnline(v: boolean) {
    this.online.set(v);
    if (v) void this.flush();
  }

  async refresh() {
    if (!OfflineStore.available()) return;
    try {
      this.items.set(await this.store.all());
    } catch {
      /* private mode / blocked */
    }
  }

  /** Queues a write; a newer write with the same key replaces the older one. */
  async enqueue(q: QueueInput) {
    await this.store.put({ ...q, order: q.order ?? 0, createdAt: Date.now(), attempts: 0 });
    await this.refresh();
  }

  async discard(key: string) {
    await this.store.remove(key);
    await this.refresh();
  }

  has(prefix: string): boolean {
    return this.items().some((i) => i.key === prefix || i.key.startsWith(prefix));
  }

  /** Queued (not yet synced) write for a key, read straight from IndexedDB. */
  async queuedItem(key: string): Promise<OutboxItem | null> {
    if (!OfflineStore.available()) return null;
    return this.store.get(key).catch(() => null);
  }

  /** Saves the latest answers of a form on this device (IndexedDB) so reopening it restores them. */
  async saveDraft(key: string, answers: Record<string, unknown>) {
    if (!OfflineStore.available()) return;
    await this.store.draftPut({ key, at: Date.now(), answers }).catch(() => {});
  }

  async draft(key: string): Promise<DraftItem | null> {
    if (!OfflineStore.available()) return null;
    return this.store.draftGet(key).catch(() => null);
  }

  async clearDraft(key: string) {
    if (!OfflineStore.available()) return;
    await this.store.draftRemove(key).catch(() => {});
  }

  /** Keeps the offline copy of a GET response in step with a successful write. */
  cacheSet(url: string, data: unknown) {
    if (OfflineStore.available()) void this.store.cachePut(url, data).catch(() => {});
  }

  /** Replays the outbox. Stops on network loss or expired session; per-item business errors are recorded and kept. */
  async flush(): Promise<void> {
    if (this.syncing() || !this.online() || !OfflineStore.available()) return;
    await this.refresh();
    if (!this.items().length) return;
    if (!this.sessionValid()) {
      this.needLogin.set(true);
      return;
    }
    this.syncing.set(true);
    let ok = 0;
    let failed = 0;
    try {
      for (const it of this.items()) {
        try {
          await firstValueFrom(this.http.request(it.method, it.url, { body: it.body, context: new HttpContext().set(SKIP_LOGOUT, true) }));
          await this.store.remove(it.key);
          ok++;
          this.lastSynced.set({ key: it.key, n: ++this.n });
        } catch (e) {
          const status = e instanceof HttpErrorResponse ? e.status : -1;
          if (status === 0) {
            this.online.set(navigator.onLine);
            break;
          }
          if (status === 401 || status === 403) {
            this.needLogin.set(true);
            break;
          }
          failed++;
          await this.store.put({ ...it, attempts: it.attempts + 1, lastError: errorText(e) });
        }
      }
    } finally {
      this.syncing.set(false);
      await this.refresh();
      if (ok || failed) this.lastResult.set({ ok, failed });
    }
  }

  dismissLogin() {
    this.needLogin.set(false);
  }

  /** Clears the prompt after the user signs in again (effect then resumes syncing). */
  loginDone() {
    this.needLogin.set(false);
    void this.flush();
  }

  /** Token present and not past its JWT `exp`. */
  sessionValid(): boolean {
    const t = this.auth.token();
    if (!t) return false;
    try {
      const p = JSON.parse(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));
      return !p.exp || p.exp * 1000 > Date.now() + 15000;
    } catch {
      return true;
    }
  }

  /** GET with an IndexedDB fallback, so recently opened forms still open without network. */
  async cachedGet<T>(url: string): Promise<T> {
    try {
      const data = await firstValueFrom(this.http.get<T>(url));
      if (OfflineStore.available()) void this.store.cachePut(url, data).catch(() => {});
      return data;
    } catch (e) {
      if (e instanceof HttpErrorResponse && e.status === 0 && OfflineStore.available()) {
        const hit = await this.store.cacheGet<T>(url).catch(() => null);
        if (hit) return hit;
      }
      throw e;
    }
  }
}

function errorText(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const b = e.error;
    return (b && typeof b === 'object' && (b.message || b.error)) || `${e.status} ${e.statusText}`;
  }
  return String(e);
}
