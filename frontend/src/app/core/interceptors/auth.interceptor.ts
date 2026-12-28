import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { AuthService } from '../services/auth.service';
import { SKIP_LOGOUT } from '../offline/offline-sync.service';
import { deviceId } from '../services/device-id';
import { apiUrl } from '../config/api-url';

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const token = auth.token();
  const isApi = req.url.startsWith('/api/');
  const authed = token && isApi && !req.url.startsWith('/api/auth/login') && !req.url.startsWith('/api/auth/parivesh');
  const r = authed ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req;
  return next(isApi ? r.clone({ setHeaders: { 'X-Device-Id': deviceId() }, url: apiUrl(req.url) }) : r).pipe(
    catchError((e: HttpErrorResponse) => {
      if (e.status === 401 && authed && !req.context.get(SKIP_LOGOUT)) auth.logout();
      return throwError(() => e);
    }),
  );
};

export function errorMessage(e: any): string {
  if (!e) return 'Unknown error';
  if (e instanceof HttpErrorResponse) {
    if (e.status === 0) return 'Network unavailable - you appear to be offline.';
    const b = e.error;
    if (b && typeof b === 'object' && (b.message || b.error)) return b.message || b.error;
    if (typeof b === 'string' && b.length < 300) {
      try {
        const j = JSON.parse(b);
        return j.message || b;
      } catch {
        return b;
      }
    }
    return `${e.status} ${e.statusText}`;
  }
  return e.message || String(e);
}
