import { HttpErrorResponse } from '@angular/common/http';

interface AutomationErrorBody {
  detail?: unknown;
  message?: unknown;
}

export function automationErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof HttpErrorResponse) {
    const body: unknown = error.error;
    if (body && typeof body === 'object' && !Array.isArray(body)) {
      const payload = body as AutomationErrorBody;
      if (typeof payload.detail === 'string' && payload.detail.trim().length > 0) {
        return payload.detail;
      }
      if (typeof payload.message === 'string' && payload.message.trim().length > 0) {
        return payload.message;
      }
    }
  }
  return fallback;
}
