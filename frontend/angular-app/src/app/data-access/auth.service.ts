import { Inject, Injectable, Optional, PLATFORM_ID } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { HttpClient, HttpContext, HttpErrorResponse } from '@angular/common/http';
import {
  BehaviorSubject,
  Observable,
  catchError,
  finalize,
  map,
  of,
  shareReplay,
  tap,
  throwError
} from 'rxjs';
import { environment } from '../../environments/environment';
import { AuthResult, DemoAuthStrategy } from '../core/auth/demo-auth.models';
import { DEMO_AUTH_STRATEGY } from '../core/auth/demo-auth.provider';
import { SKIP_AUTH_INTERCEPTOR } from '../core/interceptors/auth.interceptor';
import { readCsrfToken } from '../core/utils/csrf-security';
import { User } from '../models/user.model';
import { DataAccessHelper } from './data-access.helper';

export type { AuthResult } from '../core/auth/demo-auth.models';

export interface AuthApiResponse {
  user: User;
  accessToken?: string;
  token?: string;
  tokenType?: string;
  expiresIn?: number;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly currentUserSubject = new BehaviorSubject<User | null>(null);
  public readonly currentUser$ = this.currentUserSubject.asObservable();

  private accessToken: string | null = null;
  private refreshInFlight$: Observable<string> | null = null;

  constructor(
    private http: HttpClient,
    private helper: DataAccessHelper,
    @Inject(PLATFORM_ID) private platformId: Object,
    @Optional() @Inject(DEMO_AUTH_STRATEGY) private demoAuth?: DemoAuthStrategy
  ) {
    if (this.isDemoModeEnabled && this.demoAuth) {
      const restored = this.demoAuth.restoreSession();
      if (restored) {
        this.currentUserSubject.next(restored);
      }
    }
  }

  get isApiAuthEnabled(): boolean {
    return this.helper.useAuthApi;
  }

  get isDemoModeEnabled(): boolean {
    return !environment.production && environment.enableDemoAuth && !this.isApiAuthEnabled && !!this.demoAuth;
  }

  getAccessToken(): string | null {
    return this.accessToken;
  }

  restoreSession(): Observable<User | null> {
    if (!this.isApiAuthEnabled || !isPlatformBrowser(this.platformId)) {
      return of(this.currentUserSubject.value);
    }

    if (this.accessToken && this.currentUserSubject.value) {
      return of(this.currentUserSubject.value);
    }

    const csrfToken = readCsrfToken();
    const headers: Record<string, string> = csrfToken ? { 'X-CSRF-Token': csrfToken } : {};

    return this.http
      .post<AuthApiResponse>(
        this.helper.apiUrl('auth', '/refresh'),
        {},
        {
          withCredentials: true,
          headers,
          context: new HttpContext().set(SKIP_AUTH_INTERCEPTOR, true)
        }
      )
      .pipe(
        tap(res => this.applyApiSession(res)),
        map(res => res.user),
        catchError(() => {
          this.clearLocalSession();
          return of(null);
        })
      );
  }

  login(email: string, password: string): Observable<AuthResult> {
    const normalizedEmail = email.trim().toLowerCase();
    if (!normalizedEmail || !password) {
      return of({ success: false, errorKey: 'AUTH.ERRORS.INVALID_CREDENTIALS' });
    }

    if (this.isApiAuthEnabled) {
      return this.http
        .post<AuthApiResponse>(
          this.helper.apiUrl('auth', '/login'),
          { email: normalizedEmail, password },
          {
            withCredentials: true,
            context: new HttpContext().set(SKIP_AUTH_INTERCEPTOR, true)
          }
        )
        .pipe(
          tap(res => this.applyApiSession(res)),
          map(res => ({ success: true, user: res.user })),
          catchError(err => of({ success: false, errorKey: this.mapLoginErrorKey(err) }))
        );
    }

    if (this.isDemoModeEnabled && this.demoAuth) {
      return this.demoAuth.login(normalizedEmail, password).pipe(
        tap(result => {
          if (result.success && result.user) {
            this.currentUserSubject.next(result.user);
          }
        })
      );
    }

    return of({ success: false, errorKey: 'AUTH.ERRORS.AUTH_UNAVAILABLE' });
  }

  register(username: string, email: string, password: string): Observable<AuthResult> {
    const cleanUsername = username.trim();
    const normalizedEmail = email.trim().toLowerCase();

    if (!cleanUsername || !normalizedEmail || !password) {
      return of({ success: false, errorKey: 'AUTH.ERRORS.EMAIL_REQUIRED' });
    }

    if (this.isApiAuthEnabled) {
      return this.http
        .post<AuthApiResponse>(
          this.helper.apiUrl('auth', '/register'),
          { username: cleanUsername, email: normalizedEmail, password },
          {
            withCredentials: true,
            context: new HttpContext().set(SKIP_AUTH_INTERCEPTOR, true)
          }
        )
        .pipe(
          tap(res => this.applyApiSession(res)),
          map(res => ({ success: true, user: res.user })),
          catchError(err => of({ success: false, errorKey: this.mapRegisterErrorKey(err) }))
        );
    }

    if (this.isDemoModeEnabled && this.demoAuth) {
      return this.demoAuth.register(cleanUsername, normalizedEmail, password).pipe(
        tap(result => {
          if (result.success && result.user) {
            this.currentUserSubject.next(result.user);
          }
        })
      );
    }

    return of({ success: false, errorKey: 'AUTH.ERRORS.AUTH_UNAVAILABLE' });
  }

  refreshAccessToken(): Observable<string> {
    if (!this.isApiAuthEnabled) {
      return throwError(() => new Error('API authentication is not enabled.'));
    }

    if (this.refreshInFlight$) {
      return this.refreshInFlight$;
    }

    const csrfToken = readCsrfToken();
    const headers: Record<string, string> = csrfToken ? { 'X-CSRF-Token': csrfToken } : {};

    this.refreshInFlight$ = this.http
      .post<AuthApiResponse>(
        this.helper.apiUrl('auth', '/refresh'),
        {},
        {
          withCredentials: true,
          headers,
          context: new HttpContext().set(SKIP_AUTH_INTERCEPTOR, true)
        }
      )
      .pipe(
        tap(res => this.applyApiSession(res)),
        map(res => {
          const token = res.accessToken ?? res.token;
          if (!token) {
            throw new Error('Refresh response missing accessToken');
          }
          return token;
        }),
        catchError(err => {
          this.clearLocalSession();
          return throwError(() => err);
        }),
        finalize(() => {
          this.refreshInFlight$ = null;
        }),
        shareReplay(1)
      );

    return this.refreshInFlight$;
  }

  fetchCurrentUser(): Observable<User> {
    return this.http.get<User>(this.helper.apiUrl('auth', '/me')).pipe(
      tap(user => this.currentUserSubject.next(user))
    );
  }

  logout$(): Observable<void> {
    const tokenForRevocation = this.accessToken;
    const csrfToken = readCsrfToken();
    this.clearLocalSession();

    if (!this.isApiAuthEnabled) {
      return of(undefined);
    }

    const headers: Record<string, string> = {};
    if (tokenForRevocation) {
      headers['Authorization'] = `Bearer ${tokenForRevocation}`;
    }
    if (csrfToken) {
      headers['X-CSRF-Token'] = csrfToken;
    }

    return this.http
      .post<void>(
        this.helper.apiUrl('auth', '/logout'),
        {},
        {
          withCredentials: true,
          headers,
          context: new HttpContext().set(SKIP_AUTH_INTERCEPTOR, true)
        }
      )
      .pipe(catchError(() => of(undefined)));
  }

  logout(): void {
    this.logout$().subscribe();
  }

  clearLocalSession(): void {
    this.accessToken = null;
    this.currentUserSubject.next(null);
    if (this.demoAuth) {
      this.demoAuth.clearSession();
    }
  }

  getCurrentUser(): User | null {
    return this.currentUserSubject.value;
  }

  isAuthenticated(): boolean {
    return !!this.currentUserSubject.value;
  }

  isAdmin(): boolean {
    return this.currentUserSubject.value?.role === 'admin';
  }

  private applyApiSession(res: AuthApiResponse): void {
    const token = res.accessToken ?? res.token ?? null;
    this.accessToken = token;
    this.currentUserSubject.next(res.user ?? null);
  }

  private mapLoginErrorKey(err: unknown): string {
    if (err instanceof HttpErrorResponse) {
      if (err.status === 429) {
        return 'AUTH.ERRORS.RATE_LIMITED';
      }
      if (err.status === 0 || err.status >= 500) {
        return 'AUTH.ERRORS.SERVICE_UNAVAILABLE';
      }
    }
    return 'AUTH.ERRORS.INVALID_CREDENTIALS';
  }

  private mapRegisterErrorKey(err: unknown): string {
    if (err instanceof HttpErrorResponse) {
      if (err.status === 409) return 'AUTH.ERRORS.EMAIL_EXISTS';
      if (err.status === 422 || err.status === 400) return 'AUTH.ERRORS.VALIDATION_FAILED';
      if (err.status === 429) return 'AUTH.ERRORS.RATE_LIMITED';
      if (err.status === 0 || err.status >= 500) return 'AUTH.ERRORS.SERVICE_UNAVAILABLE';
    }
    return 'AUTH.ERRORS.EMAIL_EXISTS';
  }
}