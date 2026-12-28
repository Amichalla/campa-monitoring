/**
 * Minimal promise wrapper over IndexedDB (no dependency).
 * Stores: `outbox` (queued writes, keyPath `key`) and `cache` (last good GET responses, keyPath `url`).
 */
export interface OutboxItem {
  /** Stable de-duplication key, e.g. `answers:42` - a newer save of the same form replaces the older one. */
  key: string;
  method: 'POST' | 'PUT';
  url: string;
  body: unknown;
  /** Human label shown in the sync popup ("Inspection #42 - Watch and Ward"). */
  title: string;
  createdAt: number;
  attempts: number;
  lastError?: string;
  /** Lower runs first (answers before submit). */
  order: number;
}

const DB_NAME = 'campa-offline';
const DB_VERSION = 2;

/** Latest form answers typed on this device (auto-patched into the form when it is opened again). */
export interface DraftItem {
  key: string;
  at: number;
  answers: Record<string, unknown>;
}

export class OfflineStore {
  private db: Promise<IDBDatabase> | null = null;

  static available(): boolean {
    return typeof indexedDB !== 'undefined';
  }

  private open(): Promise<IDBDatabase> {
    if (!this.db) {
      this.db = new Promise((resolve, reject) => {
        const req = indexedDB.open(DB_NAME, DB_VERSION);
        req.onupgradeneeded = () => {
          const db = req.result;
          if (!db.objectStoreNames.contains('outbox')) db.createObjectStore('outbox', { keyPath: 'key' });
          if (!db.objectStoreNames.contains('cache')) db.createObjectStore('cache', { keyPath: 'url' });
          if (!db.objectStoreNames.contains('drafts')) db.createObjectStore('drafts', { keyPath: 'key' });
        };
        req.onsuccess = () => resolve(req.result);
        req.onerror = () => {
          this.db = null;
          reject(req.error);
        };
      });
    }
    return this.db;
  }

  private async tx<T>(store: string, mode: IDBTransactionMode, fn: (s: IDBObjectStore) => IDBRequest<T>): Promise<T> {
    const db = await this.open();
    return new Promise<T>((resolve, reject) => {
      const t = db.transaction(store, mode);
      const r = fn(t.objectStore(store));
      t.oncomplete = () => resolve(r.result);
      t.onerror = () => reject(t.error);
      t.onabort = () => reject(t.error);
    });
  }

  put(item: OutboxItem): Promise<IDBValidKey> {
    return this.tx('outbox', 'readwrite', (s) => s.put(item));
  }

  async all(): Promise<OutboxItem[]> {
    const rows = await this.tx<OutboxItem[]>('outbox', 'readonly', (s) => s.getAll());
    return rows.sort((a, b) => a.createdAt - b.createdAt || a.order - b.order);
  }

  remove(key: string): Promise<undefined> {
    return this.tx('outbox', 'readwrite', (s) => s.delete(key));
  }

  count(): Promise<number> {
    return this.tx('outbox', 'readonly', (s) => s.count());
  }

  cachePut(url: string, data: unknown): Promise<IDBValidKey> {
    return this.tx('cache', 'readwrite', (s) => s.put({ url, data, at: Date.now() }));
  }

  async cacheGet<T>(url: string): Promise<T | null> {
    const row = await this.tx<{ data: T } | undefined>('cache', 'readonly', (s) => s.get(url));
    return row ? row.data : null;
  }

  async get(key: string): Promise<OutboxItem | null> {
    return (await this.tx<OutboxItem | undefined>('outbox', 'readonly', (s) => s.get(key))) ?? null;
  }

  draftPut(d: DraftItem): Promise<IDBValidKey> {
    return this.tx('drafts', 'readwrite', (s) => s.put(d));
  }

  async draftGet(key: string): Promise<DraftItem | null> {
    return (await this.tx<DraftItem | undefined>('drafts', 'readonly', (s) => s.get(key))) ?? null;
  }

  draftRemove(key: string): Promise<undefined> {
    return this.tx('drafts', 'readwrite', (s) => s.delete(key));
  }
}
