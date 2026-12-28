import { environment } from '../../../environments/environment';

const BASE = environment.apiUrl.replace(/\/+$/, '');

/** Prefixes a backend path ('/api/...') with environment.apiUrl; other URLs are returned unchanged. */
export function apiUrl(path: string): string {
  return BASE && path.startsWith('/api/') ? BASE + path : path;
}
