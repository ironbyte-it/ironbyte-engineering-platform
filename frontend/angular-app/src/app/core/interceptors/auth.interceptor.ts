import { HttpContext, HttpContextToken, HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, switchMap, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from '../../data-access/auth.service';

export const SKIP_AUTH_INTERCEPTOR = new HttpContextToken<boolean>(() => false);

function isInternalApiRequest(url: string): boolean {
  return url.startsWith(environment.apiGatewayUrl) || url.startsWith(environment.authApiUrl);
}

function isAuthLifecycleUrl(url: string): boolean {
  const normalized = url.toLowerCase();
  return (
    normalized.includes('/auth/login') ||
    normalized.includes('/auth/register') ||
    normalized.includes('/auth/refresh') ||
    normalized.includes('/auth/logout')
  );
}

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  if (!isInternalApiRequest(req.url)) {
    return next(req);
  }

  const authService = inject(AuthService);
  const router = inject(Router);
  const skipAuth = req.context.get(SKIP_AUTH_INTERCEPTOR);
  const token = authService.getAccessToken();

  const shouldAttachBearer = !skipAuth && !!token && !isAuthLifecycleUrl(req.url);

  const authReq = req.clone({
    withCredentials: true,
    setHeaders: shouldAttachBearer ? { Authorization: `Bearer ${token}` } : {}
  });

  return next(authReq).pipe(
    catchError((error: unknown) => {
      if (!(error instanceof HttpErrorResponse)) {
        return throwError(() => error);
      }

      // Never refresh on auth lifecycle calls or if this request was already retried.
      if (error.status === 401 && !skipAuth && !isAuthLifecycleUrl(authReq.url) && authService.isApiAuthEnabled) {
        return authService.refreshAccessToken().pipe(
          switchMap(newToken => {
            const retriedReq = authReq.clone({
              context: new HttpContext().set(SKIP_AUTH_INTERCEPTOR, true),
              withCredentials: true,
              setHeaders: {
                Authorization: `Bearer ${newToken}`
              }
            });
            return next(retriedReq);
          }),
          catchError(refreshErr => {
            authService.clearLocalSession();
            if (router.url.startsWith('/admin')) {
              void router.navigate(['/login']);
            }
            return throwError(() => refreshErr);
          })
        );
      }

      if (error.status === 403 && router.url.startsWith('/admin')) {
        void router.navigate(['/']);
      }

      return throwError(() => error);
    })
  );
};
