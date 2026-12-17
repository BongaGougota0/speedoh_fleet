import { HttpErrorResponse } from '@angular/common/http';

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
}

export function isUnauthorized(error: unknown): boolean {
  return error instanceof HttpErrorResponse && error.status === 401;
}

export function problemDetailMessage(error: unknown, fallback: string): string {
  if (error instanceof HttpErrorResponse) {
    const body: unknown = error.error;
    if (body && typeof body === 'object' && !Array.isArray(body)) {
      const detail = (body as ProblemDetail).detail;
      if (typeof detail === 'string' && detail.trim().length > 0) {
        return detail;
      }
    }
  }
  return fallback;
}
