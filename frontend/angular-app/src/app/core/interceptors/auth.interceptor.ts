import { HttpContext, HttpContextToken, HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, switchMap, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from '../../data-access/auth.service';
import { readCsrfToken } from '../utils/csrf-security';

export const SKIP_AUTH_INTERCEPTOR = new HttpContextToken<boolean>(() => false);

const AUTH_LIFECYCLE_PATHS = new Set([
  '/api/v1/auth/login',
  '/api/v1/auth/register',
  '/api/v1/auth/refresh',
  '/api/v1/auth/logout'
]);

const CSRF_PROTECTED_PATHS = new Set([
  '/api/v1/auth/refresh',
  '/api/v1/auth/logout'
]);

function parseUrl(rawUrl: string): URL | null {
  try {
    if (rawUrl.startsWith('http://') || rawUrl.startsWith('https://')) {
      return new URL(rawUrl);
    }
    if (typeof window !== 'undefined' && window.location?.origin) {
      return new URL(rawUrl, window.location.origin);
    }
    return new URL(rawUrl, 'http://localhost');
  } catch {
    return null;
  }
}

function normalizePathname(pathname: string): string {
  if (pathname.length > 1 && pathname.endsWith('/')) {
    return pathname.slice(0, -1);
  }
  return pathname;
}

function isInternalApiRequest(rawUrl: string): boolean {
  const target = parseUrl(rawUrl);
  if (!target) {
    return false;
  }

  const bases = [
    parseUrl(environment.apiGatewayUrl),
    parseUrl(environment.authApiUrl)
  ].filter((b): b is URL => b !== null);

  return bases.some(base => {
    const targetPath = normalizePathname(target.pathname);
    const basePath = normalizePathname(base.pathname);
    return (
      target.origin === base.origin &&
      (targetPath === basePath || targetPath.startsWith(`${basePath}/`))
    );
  });
}

function isAuthLifecycleUrl(rawUrl: string): boolean {
  const target = parseUrl(rawUrl);
  if (!target) {
    return false;
  }
  return AUTH_LIFECYCLE_PATHS.has(normalizePathname(target.pathname));
}

function isCsrfProtectedUrl(rawUrl: string): boolean {
  const target = parseUrl(rawUrl);
  if (!target) {
    return false;
  }
  return CSRF_PROTECTED_PATHS.has(normalizePathname(target.pathname));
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
  const csrfToken = isCsrfProtectedUrl(req.url) ? readCsrfToken() : null;

  const headers: Record<string, string> = {};
  if (shouldAttachBearer && token) {
    headers['Authorization'] = `Bearer ${token}`;
  }
  if (csrfToken) {
    headers['X-CSRF-Token'] = csrfToken;
  }

  const authReq = req.clone({
    withCredentials: true,
    setHeaders: headers
  });

  return next(authReq).pipe(
    catchError((error: unknown) => {
      if (!(error instanceof HttpErrorResponse)) {
        return throwError(() => error);
      }

      if (error.status === 401 && !skipAuth && !isAuthLifecycleUrl(authReq.url) && authService.isApiAuthEnabled) {
        return authService.refreshAccessToken().pipe(
          switchMap(newToken => {
            const retriedHeaders: Record<string, string> = {
              Authorization: `Bearer ${newToken}`
            };
            const retriedCsrf = isCsrfProtectedUrl(authReq.url) ? readCsrfToken() : null;
            if (retriedCsrf) {
              retriedHeaders['X-CSRF-Token'] = retriedCsrf;
            }

            const retriedReq = authReq.clone({
              context: new HttpContext().set(SKIP_AUTH_INTERCEPTOR, true),
              withCredentials: true,
              setHeaders: retriedHeaders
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