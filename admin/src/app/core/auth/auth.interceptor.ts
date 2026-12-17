import {
  HttpErrorResponse,
  HttpInterceptorFn,
  HttpRequest,
} from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from './auth.service';
import { ToastService } from '../toast/toast.service';

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const toast = inject(ToastService);
  const router = inject(Router);

  const token = auth.token();
  const isApiRequest = req.url.startsWith(environment.apiBaseUrl);
  const request =
    token && isApiRequest
      ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } })
      : req;

  return next(request).pipe(
    catchError((error: unknown) => {
      if (
        error instanceof HttpErrorResponse &&
        error.status === 401 &&
        !isLoginRequest(req)
      ) {
        if (auth.handleSessionExpired()) {
          toast.warning('Your session has expired. Please log in again.');
          void router.navigate(['/login']);
        }
      }
      return throwError(() => error);
    }),
  );
};

function isLoginRequest(req: HttpRequest<unknown>): boolean {
  return (
    req.method === 'POST' &&
    req.url === `${environment.apiBaseUrl}/api/auth/login`
  );
}
