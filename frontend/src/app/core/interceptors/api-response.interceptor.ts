import { HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { map } from 'rxjs';

/** Server-side common envelope (in.gov.campa.monitoring.dto.ApiResponse). */
export interface ApiEnvelope<T = unknown> {
  success: boolean;
  status: number;
  message: string;
  data: T;
  errors?: string[];
  path?: string;
  timestamp: string;
}

export function isApiEnvelope(body: unknown): body is ApiEnvelope {
  return (
    !!body &&
    typeof body === 'object' &&
    !Array.isArray(body) &&
    typeof (body as ApiEnvelope).success === 'boolean' &&
    typeof (body as ApiEnvelope).status === 'number' &&
    'timestamp' in (body as object)
  );
}

/**
 * Every backend response is wrapped in ApiResponse. Callers keep working with the plain
 * payload, so successful responses are unwrapped to `data` here. Error envelopes stay on
 * HttpErrorResponse.error, where errorMessage() already reads `message`.
 */
export const apiResponseInterceptor: HttpInterceptorFn = (req, next) =>
  next(req).pipe(
    map((event) => {
      if (event instanceof HttpResponse && isApiEnvelope(event.body)) {
        return event.clone({ body: event.body.data ?? null });
      }
      return event;
    }),
  );
