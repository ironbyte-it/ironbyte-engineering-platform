import { InjectionToken, Provider } from '@angular/core';
import { of } from 'rxjs';
import { User } from '../../models/user.model';
import { AuthResult, DemoAuthStrategy } from './demo-auth.models';

export interface DemoSeedAccount {
  id: number;
  username: string;
  email: string;
  password: string;
  role: 'admin' | 'user';
}

export const DEMO_AUTH_STRATEGY = new InjectionToken<DemoAuthStrategy>('DEMO_AUTH_STRATEGY');

const DEMO_SESSION_KEY = 'portfolio_demo_auth_user';
const DEMO_PROFILES_KEY = 'portfolio_demo_registered_profiles';

interface StoredDemoProfile {
  id: number;
  username: string;
  email: string;
  role: 'user';
}

function canUseLocalStorage(): boolean {
  return typeof window !== 'undefined' && typeof localStorage !== 'undefined';
}

function readJson<T>(key: string): T | null {
  if (!canUseLocalStorage()) return null;
  const raw = localStorage.getItem(key);
  if (!raw) return null;
  try {
    return JSON.parse(raw) as T;
  } catch {
    localStorage.removeItem(key);
    return null;
  }
}

function writeJson<T>(key: string, value: T): void {
  if (!canUseLocalStorage()) return;
  localStorage.setItem(key, JSON.stringify(value));
}

function hashDemoSecret(email: string, password: string): string {
  // Deterministic non-plaintext in-memory verifier for local demo sessions only.
  const input = `${email.trim().toLowerCase()}::${password}`;
  let h1 = 0xdeadbeef;
  let h2 = 0x41c6ce57;
  for (let i = 0; i < input.length; i++) {
    const ch = input.charCodeAt(i);
    h1 = Math.imul(h1 ^ ch, 2654435761);
    h2 = Math.imul(h2 ^ ch, 1597334677);
  }
  h1 = Math.imul(h1 ^ (h1 >>> 16), 2246822507) ^ Math.imul(h2 ^ (h2 >>> 13), 3266489909);
  h2 = Math.imul(h2 ^ (h2 >>> 16), 2246822507) ^ Math.imul(h1 ^ (h1 >>> 13), 3266489909);
  return `${(h2 >>> 0).toString(16)}:${(h1 >>> 0).toString(16)}`;
}

/**
 * Creates a development/testing-only mock authentication strategy.
 * Passwords are NEVER persisted to localStorage or sessionStorage.
 */
export function createDemoAuthProvider(seedAccounts: DemoSeedAccount[]): Provider {
  // In-memory verifiers for newly registered demo accounts during the current tab session.
  const sessionVerifiers = new Map<string, string>();

  const strategy: DemoAuthStrategy = {
    login(email: string, password: string) {
      const normalizedEmail = email.trim().toLowerCase();
      if (!normalizedEmail || !password) {
        return of<AuthResult>({ success: false, errorKey: 'AUTH.ERRORS.INVALID_CREDENTIALS' });
      }

      const seed = seedAccounts.find(acc => acc.email.toLowerCase() === normalizedEmail);
      if (seed) {
        if (seed.password !== password) {
          return of<AuthResult>({ success: false, errorKey: 'AUTH.ERRORS.INVALID_CREDENTIALS' });
        }
        const user: User = {
          id: seed.id,
          username: seed.username,
          email: seed.email,
          role: seed.role
        };
        writeJson(DEMO_SESSION_KEY, user);
        return of<AuthResult>({ success: true, user });
      }

      const profiles = readJson<StoredDemoProfile[]>(DEMO_PROFILES_KEY) ?? [];
      const profile = profiles.find(p => p.email.toLowerCase() === normalizedEmail);
      const expectedVerifier = sessionVerifiers.get(normalizedEmail);

      if (!profile || !expectedVerifier || expectedVerifier !== hashDemoSecret(normalizedEmail, password)) {
        return of<AuthResult>({ success: false, errorKey: 'AUTH.ERRORS.INVALID_CREDENTIALS' });
      }

      const user: User = {
        id: profile.id,
        username: profile.username,
        email: profile.email,
        role: 'user'
      };
      writeJson(DEMO_SESSION_KEY, user);
      return of<AuthResult>({ success: true, user });
    },

    register(username: string, email: string, password: string) {
      const cleanUsername = username.trim();
      const normalizedEmail = email.trim().toLowerCase();

      if (!cleanUsername || !normalizedEmail || !password) {
        return of<AuthResult>({ success: false, errorKey: 'AUTH.ERRORS.EMAIL_REQUIRED' });
      }

      const profiles = readJson<StoredDemoProfile[]>(DEMO_PROFILES_KEY) ?? [];
      const emailTaken =
        seedAccounts.some(acc => acc.email.toLowerCase() === normalizedEmail) ||
        profiles.some(p => p.email.toLowerCase() === normalizedEmail);

      if (emailTaken) {
        return of<AuthResult>({ success: false, errorKey: 'AUTH.ERRORS.EMAIL_EXISTS' });
      }

      const newProfile: StoredDemoProfile = {
        id: Date.now(),
        username: cleanUsername,
        email: normalizedEmail,
        role: 'user'
      };

      // Persist only non-sensitive profile metadata; keep password verifier only in memory.
      writeJson(DEMO_PROFILES_KEY, [...profiles, newProfile]);
      sessionVerifiers.set(normalizedEmail, hashDemoSecret(normalizedEmail, password));

      const user: User = {
        id: newProfile.id,
        username: newProfile.username,
        email: newProfile.email,
        role: 'user'
      };
      writeJson(DEMO_SESSION_KEY, user);
      return of<AuthResult>({ success: true, user });
    },

    restoreSession(): User | null {
      return readJson<User>(DEMO_SESSION_KEY);
    },

    clearSession(): void {
      if (canUseLocalStorage()) {
        localStorage.removeItem(DEMO_SESSION_KEY);
      }
    }
  };

  return {
    provide: DEMO_AUTH_STRATEGY,
    useValue: strategy
  };
}
