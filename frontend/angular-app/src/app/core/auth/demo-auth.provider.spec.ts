import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { DEMO_AUTH_STRATEGY, createDemoAuthProvider } from './demo-auth.provider';
import { DemoAuthStrategy } from './demo-auth.models';

describe('DemoAuthProvider', () => {
  let strategy: DemoAuthStrategy;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        createDemoAuthProvider([
          {
            id: 101,
            username: 'Test Admin',
            email: 'test-admin@portfolio.local',
            password: 'TestAdmin@123',
            role: 'admin'
          }
        ])
      ]
    });
    strategy = TestBed.inject(DEMO_AUTH_STRATEGY);
  });

  it('authenticates configured demo account and rejects invalid passwords', async () => {
    const ok = await firstValueFrom(strategy.login('test-admin@portfolio.local', 'TestAdmin@123'));
    expect(ok.success).toBe(true);
    expect(ok.user?.role).toBe('admin');

    const bad = await firstValueFrom(strategy.login('test-admin@portfolio.local', 'WrongPass'));
    expect(bad.success).toBe(false);
    expect(bad.errorKey).toBe('AUTH.ERRORS.INVALID_CREDENTIALS');
  });

  it('registers demo users without storing plaintext passwords in localStorage or sessionStorage', async () => {
    const secret = 'SuperSecretDemoPass!99';
    const reg = await firstValueFrom(strategy.register('Demo Visitor', 'visitor@example.com', secret));
    expect(reg.success).toBe(true);
    expect(reg.user?.role).toBe('user');

    const allLocalStorage = JSON.stringify(localStorage);
    const allSessionStorage = JSON.stringify(sessionStorage);
    expect(allLocalStorage).not.toContain(secret);
    expect(allSessionStorage).not.toContain(secret);
    expect(allLocalStorage).not.toContain('"password"');

    strategy.clearSession();
    const relogin = await firstValueFrom(strategy.login('visitor@example.com', secret));
    expect(relogin.success).toBe(true);
  });
});
