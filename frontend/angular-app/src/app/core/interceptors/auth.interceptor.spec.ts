import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, Router } from '@angular/router';
import { Observable, firstValueFrom, of } from 'rxjs';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from '../../data-access/auth.service';
import { environment } from '../../../environments/environment';

describe('authInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  let authService: AuthService;
  let router: Router;
  const origUseApi = environment.useApi;
  const origUseAuthApi = environment.useAuthApi;

  beforeEach(() => {
    environment.useApi = true;
    environment.useAuthApi = true;

    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting()
      ]
    });

    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
    authService = TestBed.inject(AuthService);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    httpMock.verify();
    environment.useApi = origUseApi;
    environment.useAuthApi = origUseAuthApi;
  });

  it('attaches Authorization header and withCredentials for internal API requests', async () => {
    vi.spyOn(authService, 'getAccessToken').mockReturnValue('access-token-123');

    const promise = firstValueFrom(http.get(`${environment.apiGatewayUrl}/portfolio/profile`));
    const req = httpMock.expectOne(`${environment.apiGatewayUrl}/portfolio/profile`);

    expect(req.request.withCredentials).toBe(true);
    expect(req.request.headers.get('Authorization')).toBe('Bearer access-token-123');
    req.flush({ firstName: 'Othmane' });
    await promise;
  });

  it('does not attach Authorization headers or credentials to local asset URLs', async () => {
    vi.spyOn(authService, 'getAccessToken').mockReturnValue('access-token-123');

    const promise = firstValueFrom(http.get('./data/profile.json'));
    const req = httpMock.expectOne('./data/profile.json');

    expect(req.request.withCredentials).toBe(false);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
    await promise;
  });

  it('refreshes token once on 401 and retries the failed request', async () => {
    let currentToken = 'expired-token';
    vi.spyOn(authService, 'getAccessToken').mockImplementation(() => currentToken);
    const refreshSpy = vi.spyOn(authService, 'refreshAccessToken').mockImplementation(() => {
      currentToken = 'fresh-token';
      return of('fresh-token');
    });

    const promise = firstValueFrom(http.get<{ ok: boolean }>(`${environment.apiGatewayUrl}/projects`));

    const firstReq = httpMock.expectOne(`${environment.apiGatewayUrl}/projects`);
    expect(firstReq.request.headers.get('Authorization')).toBe('Bearer expired-token');
    firstReq.flush({ message: 'Expired' }, { status: 401, statusText: 'Unauthorized' });

    const retryReq = httpMock.expectOne(`${environment.apiGatewayUrl}/projects`);
    expect(retryReq.request.headers.get('Authorization')).toBe('Bearer fresh-token');
    retryReq.flush({ ok: true });

    const result = await promise;
    expect(result).toEqual({ ok: true });
    expect(refreshSpy).toHaveBeenCalledTimes(1);
  });

  it('does not trigger refresh loop when /auth/login returns 401', async () => {
    const refreshSpy = vi.spyOn(authService, 'refreshAccessToken');

    const promise = firstValueFrom(
      http.post(`${environment.authApiUrl}/auth/login`, { email: 'a@b.com', password: 'bad' })
    ).catch(err => err);

    const req = httpMock.expectOne(`${environment.authApiUrl}/auth/login`);
    req.flush({ code: 'INVALID_CREDENTIALS' }, { status: 401, statusText: 'Unauthorized' });

    const err = await promise;
    expect(err.status).toBe(401);
    expect(refreshSpy).not.toHaveBeenCalled();
  });

  it('does not attach Authorization or CSRF headers to external origins or auth lifecycle URLs', async () => {
    vi.spyOn(authService, 'getAccessToken').mockReturnValue('access-token-123');

    const externalPromise = firstValueFrom(
      http.post('https://evil.example/api/v1/auth/refresh', {})
    ).catch(err => err);
    const externalReq = httpMock.expectOne('https://evil.example/api/v1/auth/refresh');
    expect(externalReq.request.headers.has('Authorization')).toBe(false);
    expect(externalReq.request.headers.has('X-CSRF-Token')).toBe(false);
    expect(externalReq.request.withCredentials).toBe(false);
    externalReq.flush({}, { status: 200, statusText: 'OK' });
    await externalPromise;

    const loginPromise = firstValueFrom(
      http.post(`${environment.authApiUrl}/auth/login`, { email: 'a@b.com', password: 'x' })
    );
    const loginReq = httpMock.expectOne(`${environment.authApiUrl}/auth/login`);
    expect(loginReq.request.headers.has('Authorization')).toBe(false);
    expect(loginReq.request.headers.has('X-CSRF-Token')).toBe(false);
    loginReq.flush({ user: { id: 1, username: 'U', email: 'a@b.com', role: 'user' }, accessToken: 't' });
    await loginPromise;
  });

  it('clears the session and redirects admin routes when refresh fails', async () => {
    vi.spyOn(authService, 'getAccessToken').mockReturnValue('expired-token');
    vi.spyOn(authService, 'refreshAccessToken').mockReturnValue(
      new Observable<string>(subscriber => {
        subscriber.error(new Error('refresh failed'));
      })
    );
    const clearSpy = vi.spyOn(authService, 'clearLocalSession');
    vi.spyOn(router, 'url', 'get').mockReturnValue('/admin/profile');
    const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    const promise = firstValueFrom(
      http.get(`${environment.apiGatewayUrl}/projects`)
    ).catch(err => err);

    const req = httpMock.expectOne(`${environment.apiGatewayUrl}/projects`);
    req.flush({ message: 'Expired' }, { status: 401, statusText: 'Unauthorized' });

    const err = await promise;
    expect((err as Error).message).toBe('refresh failed');
    expect(clearSpy).toHaveBeenCalled();
    expect(navSpy).toHaveBeenCalledWith(['/login']);
  });

  it('does not start a second refresh when the retried request also returns 401', async () => {
    let currentToken = 'expired-token';
    vi.spyOn(authService, 'getAccessToken').mockImplementation(() => currentToken);
    const refreshSpy = vi.spyOn(authService, 'refreshAccessToken').mockImplementation(() => {
      currentToken = 'fresh-token';
      return of('fresh-token');
    });

    const promise = firstValueFrom(
      http.get(`${environment.apiGatewayUrl}/projects`)
    ).catch(err => err);

    const firstReq = httpMock.expectOne(`${environment.apiGatewayUrl}/projects`);
    firstReq.flush({}, { status: 401, statusText: 'Unauthorized' });
    const retryReq = httpMock.expectOne(`${environment.apiGatewayUrl}/projects`);
    expect(retryReq.request.headers.get('Authorization')).toBe('Bearer fresh-token');
    retryReq.flush({}, { status: 401, statusText: 'Unauthorized' });

    const err = await promise;
    expect(err.status).toBe(401);
    expect(refreshSpy).toHaveBeenCalledTimes(1);
  });

  it('does not trigger refresh on 403 Forbidden and redirects admin routes home', async () => {
    vi.spyOn(authService, 'getAccessToken').mockReturnValue('user-token');
    const refreshSpy = vi.spyOn(authService, 'refreshAccessToken');
    vi.spyOn(router, 'url', 'get').mockReturnValue('/admin/profile');
    const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    const promise = firstValueFrom(
      http.put(`${environment.apiGatewayUrl}/portfolio/profile`, {})
    ).catch(err => err);

    const req = httpMock.expectOne(`${environment.apiGatewayUrl}/portfolio/profile`);
    req.flush({ code: 'ACCESS_DENIED' }, { status: 403, statusText: 'Forbidden' });

    const err = await promise;
    expect(err.status).toBe(403);
    expect(refreshSpy).not.toHaveBeenCalled();
    expect(navSpy).toHaveBeenCalledWith(['/']);
  });
});
