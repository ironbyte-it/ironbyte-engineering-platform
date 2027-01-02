import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { DEMO_AUTH_STRATEGY, createDemoAuthProvider } from '../core/auth/demo-auth.provider';
import { AuthService } from './auth.service';

describe('AuthService', () => {
  let service: AuthService;
  let httpMock: HttpTestingController;
  const origUseApi = environment.useApi;
  const origUseAuthApi = environment.useAuthApi;
  const origEnableDemo = environment.enableDemoAuth;
  const origProd = environment.production;

  afterEach(() => {
    httpMock.verify();
    environment.useApi = origUseApi;
    environment.useAuthApi = origUseAuthApi;
    environment.enableDemoAuth = origEnableDemo;
    environment.production = origProd;
    localStorage.clear();
    sessionStorage.clear();
  });

  describe('demo mode (testing/development)', () => {
    beforeEach(() => {
      localStorage.clear();
      environment.production = false;
      environment.useApi = false;
      environment.useAuthApi = false;
      environment.enableDemoAuth = true;

      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(),
          provideHttpClientTesting(),
          createDemoAuthProvider([
            {
              id: 1,
              username: 'Test Admin',
              email: 'test-admin@portfolio.local',
              password: 'TestAdmin@123',
              role: 'admin'
            }
          ])
        ]
      });
      service = TestBed.inject(AuthService);
      httpMock = TestBed.inject(HttpTestingController);
    });

    it('authenticates via demo provider and clears session on logout', async () => {
      expect(service.isDemoModeEnabled).toBe(true);
      const res = await firstValueFrom(service.login('test-admin@portfolio.local', 'TestAdmin@123'));
      expect(res.success).toBe(true);
      expect(service.isAdmin()).toBe(true);
      expect(service.getAccessToken()).toBeNull();

      service.logout();
      expect(service.isAuthenticated()).toBe(false);
      expect(service.getCurrentUser()).toBeNull();
    });
  });

  describe('API mode', () => {
    beforeEach(() => {
      localStorage.clear();
      environment.production = false;
      environment.useApi = true;
      environment.useAuthApi = true;
      environment.enableDemoAuth = false;

      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(),
          provideHttpClientTesting(),
          { provide: DEMO_AUTH_STRATEGY, useValue: undefined }
        ]
      });
      service = TestBed.inject(AuthService);
      httpMock = TestBed.inject(HttpTestingController);
    });

    it('logs in via backend API, keeps accessToken in memory only, and handles single-flight refresh and logout', async () => {
      const loginPromise = firstValueFrom(service.login('user@example.com', 'Password123!'));
      const loginReq = httpMock.expectOne(`${environment.authApiUrl}/auth/login`);
      expect(loginReq.request.withCredentials).toBe(true);
      loginReq.flush({
        user: { id: 7, username: 'User', email: 'user@example.com', role: 'user' },
        accessToken: 'jwt-1'
      });

      const loginResult = await loginPromise;
      expect(loginResult.success).toBe(true);
      expect(service.getAccessToken()).toBe('jwt-1');
      expect(JSON.stringify(localStorage)).not.toContain('jwt-1');
      expect(JSON.stringify(sessionStorage)).not.toContain('jwt-1');

      // Concurrent refresh calls share one HTTP request
      const r1 = firstValueFrom(service.refreshAccessToken());
      const r2 = firstValueFrom(service.refreshAccessToken());
      const refreshReq = httpMock.expectOne(`${environment.authApiUrl}/auth/refresh`);
      expect(refreshReq.request.withCredentials).toBe(true);
      refreshReq.flush({
        user: { id: 7, username: 'User', email: 'user@example.com', role: 'user' },
        accessToken: 'jwt-2'
      });

      expect(await r1).toBe('jwt-2');
      expect(await r2).toBe('jwt-2');
      expect(service.getAccessToken()).toBe('jwt-2');

      // Logout clears memory and calls backend /logout with Bearer token
      const logoutPromise = firstValueFrom(service.logout$());
      const logoutReq = httpMock.expectOne(`${environment.authApiUrl}/auth/logout`);
      expect(logoutReq.request.withCredentials).toBe(true);
      expect(logoutReq.request.headers.get('Authorization')).toBe('Bearer jwt-2');
      logoutReq.flush(null, { status: 204, statusText: 'No Content' });

      await logoutPromise;
      expect(service.getAccessToken()).toBeNull();
      expect(service.getCurrentUser()).toBeNull();
    });

    it('clears session if refresh fails', async () => {
      const refreshPromise = firstValueFrom(service.refreshAccessToken()).catch(err => err);
      const refreshReq = httpMock.expectOne(`${environment.authApiUrl}/auth/refresh`);
      refreshReq.flush({ code: 'INVALID_REFRESH_TOKEN' }, { status: 401, statusText: 'Unauthorized' });

      const err = await refreshPromise;
      expect(err.status).toBe(401);
      expect(service.getAccessToken()).toBeNull();
      expect(service.isAuthenticated()).toBe(false);
    });

    it('sends the CSRF cookie value on refresh, logout and session restore', async () => {
      document.cookie = 'csrf_token=csrf-abc; path=/';
      try {
        const refreshPromise = firstValueFrom(service.refreshAccessToken());
        const refreshReq = httpMock.expectOne(`${environment.authApiUrl}/auth/refresh`);
        expect(refreshReq.request.headers.get('X-CSRF-Token')).toBe('csrf-abc');
        expect(refreshReq.request.withCredentials).toBe(true);
        refreshReq.flush({
          user: { id: 7, username: 'User', email: 'user@example.com', role: 'user' },
          accessToken: 'jwt-restored'
        });
        await refreshPromise;
        expect(service.getAccessToken()).toBe('jwt-restored');

        const logoutPromise = firstValueFrom(service.logout$());
        const logoutReq = httpMock.expectOne(`${environment.authApiUrl}/auth/logout`);
        expect(logoutReq.request.headers.get('X-CSRF-Token')).toBe('csrf-abc');
        expect(logoutReq.request.headers.get('Authorization')).toBe('Bearer jwt-restored');
        logoutReq.flush(null, { status: 204, statusText: 'No Content' });
        await logoutPromise;
        expect(service.getCurrentUser()).toBeNull();

        const restorePromise = firstValueFrom(service.restoreSession());
        const restoreReq = httpMock.expectOne(`${environment.authApiUrl}/auth/refresh`);
        expect(restoreReq.request.headers.get('X-CSRF-Token')).toBe('csrf-abc');
        expect(restoreReq.request.withCredentials).toBe(true);
        restoreReq.flush({ code: 'INVALID_REFRESH_TOKEN' }, { status: 401, statusText: 'Unauthorized' });
        expect(await restorePromise).toBeNull();
        expect(service.getAccessToken()).toBeNull();
      } finally {
        document.cookie = 'csrf_token=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
      }
    });

    it('clears local session even when logout request fails and maps auth errors generically', async () => {
      const loginPromise = firstValueFrom(service.login(' User@Example.com ', 'Password123!'));
      const loginReq = httpMock.expectOne(`${environment.authApiUrl}/auth/login`);
      expect(loginReq.request.body.email).toBe('user@example.com');
      loginReq.flush({
        user: { id: 7, username: 'User', email: 'user@example.com', role: 'user' },
        accessToken: 'jwt-logout'
      });
      await loginPromise;

      const logoutPromise = firstValueFrom(service.logout$());
      const logoutReq = httpMock.expectOne(`${environment.authApiUrl}/auth/logout`);
      logoutReq.flush({ message: 'down' }, { status: 503, statusText: 'Service Unavailable' });
      await logoutPromise;
      expect(service.getAccessToken()).toBeNull();
      expect(service.isAuthenticated()).toBe(false);

      const failedLogin = firstValueFrom(service.login('user@example.com', 'WrongPassword!'));
      const failedReq = httpMock.expectOne(`${environment.authApiUrl}/auth/login`);
      failedReq.flush({ code: 'INVALID_CREDENTIALS' }, { status: 401, statusText: 'Unauthorized' });
      expect(await failedLogin).toEqual({
        success: false,
        errorKey: 'AUTH.ERRORS.INVALID_CREDENTIALS'
      });
    });
  });
});
