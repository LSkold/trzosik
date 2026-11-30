import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { AuthService } from './auth';

const AUTH_URLS = ['/api/auth/', '/api/setup', '/api/invites/'];

/** A 401 from the app's own API means the session ended: go back to login. */
export const sessionExpiredInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return next(req).pipe(
    catchError((err: unknown) => {
      if (
        err instanceof HttpErrorResponse &&
        err.status === 401 &&
        !AUTH_URLS.some((u) => req.url.startsWith(u))
      ) {
        auth.markLoggedOut();
        void router.navigateByUrl('/logowanie');
      }
      return throwError(() => err);
    }),
  );
};
