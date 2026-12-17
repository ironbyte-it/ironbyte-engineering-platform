import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, map, of, tap } from 'rxjs';
import { User } from '../models/user.model';
import { DataAccessHelper } from './data-access.helper';

export interface AuthResult {
  success: boolean;
  user?: User;
  errorKey?: string;
}

interface AuthApiResponse {
  user: User;
  token?: string;
}

interface StoredAccount {
  id: number;
  username: string;
  email: string;
  password: string;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly SESSION_KEY = 'portfolio_auth_user';
  private readonly ACCOUNTS_KEY = 'portfolio_registered_users';

  // Fallback local credentials used ONLY when environment.useApi is false.
  // When connected to Auth Service (Spring Boot), JWT + BCrypt + RBAC are enforced server-side.
  public readonly DEMO_ADMIN_EMAIL = 'admin@portfolio.com';
  private readonly DEMO_ADMIN_PASSWORD = 'Admin@123';

  private currentUserSubject = new BehaviorSubject<User | null>(null);
  public currentUser$ = this.currentUserSubject.asObservable();

  constructor(
    private http: HttpClient,
    private helper: DataAccessHelper
  ) {
    const savedUser = this.helper.readStorage<User>(this.SESSION_KEY);
    if (savedUser) {
      this.currentUserSubject.next(savedUser);
    }
  }

  login(email: string, password: string): Observable<AuthResult> {
    const normalizedEmail = email.trim().toLowerCase();
    if (!normalizedEmail || !password) {
      return of({ success: false, errorKey: 'AUTH.ERRORS.INVALID_CREDENTIALS' });
    }

    if (this.helper.useApi) {
      return this.http
        .post<AuthApiResponse>(this.helper.apiUrl('auth', '/login'), {
          email: normalizedEmail,
          password
        })
        .pipe(
          tap(res => this.setSession(res.user)),
          map(res => ({ success: true, user: res.user })),
          catchError(() => of({ success: false, errorKey: 'AUTH.ERRORS.INVALID_CREDENTIALS' }))
        );
    }

    return of(this.loginLocally(normalizedEmail, password));
  }

  register(username: string, email: string, password: string): Observable<AuthResult> {
    const cleanUsername = username.trim();
    const normalizedEmail = email.trim().toLowerCase();

    if (!cleanUsername || !normalizedEmail || !password) {
      return of({ success: false, errorKey: 'AUTH.ERRORS.EMAIL_REQUIRED' });
    }

    if (this.helper.useApi) {
      return this.http
        .post<AuthApiResponse>(this.helper.apiUrl('auth', '/register'), {
          username: cleanUsername,
          email: normalizedEmail,
          password
        })
        .pipe(
          tap(res => this.setSession({ ...res.user, role: 'user' })),
          map(res => ({ success: true, user: { ...res.user, role: 'user' as const } })),
          catchError(() => of({ success: false, errorKey: 'AUTH.ERRORS.EMAIL_EXISTS' }))
        );
    }

    return of(this.registerLocally(cleanUsername, normalizedEmail, password));
  }

  logout(): void {
    this.currentUserSubject.next(null);
    this.helper.removeStorage(this.SESSION_KEY);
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

  private loginLocally(normalizedEmail: string, password: string): AuthResult {
    if (normalizedEmail === this.DEMO_ADMIN_EMAIL) {
      if (password !== this.DEMO_ADMIN_PASSWORD) {
        return { success: false, errorKey: 'AUTH.ERRORS.INVALID_CREDENTIALS' };
      }

      const adminUser: User = {
        id: 1,
        username: 'Othmane Admin',
        email: this.DEMO_ADMIN_EMAIL,
        role: 'admin'
      };
      this.setSession(adminUser);
      return { success: true, user: adminUser };
    }

    const accounts = this.helper.readStorage<StoredAccount[]>(this.ACCOUNTS_KEY) ?? [];
    const matched = accounts.find(
      a => a.email.toLowerCase() === normalizedEmail && a.password === password
    );

    if (!matched) {
      return { success: false, errorKey: 'AUTH.ERRORS.INVALID_CREDENTIALS' };
    }

    const regularUser: User = {
      id: matched.id,
      username: matched.username,
      email: matched.email,
      role: 'user'
    };
    this.setSession(regularUser);
    return { success: true, user: regularUser };
  }

  private registerLocally(cleanUsername: string, normalizedEmail: string, password: string): AuthResult {
    const accounts = this.helper.readStorage<StoredAccount[]>(this.ACCOUNTS_KEY) ?? [];
    const emailTaken =
      normalizedEmail === this.DEMO_ADMIN_EMAIL ||
      accounts.some(a => a.email.toLowerCase() === normalizedEmail);

    if (emailTaken) {
      return { success: false, errorKey: 'AUTH.ERRORS.EMAIL_EXISTS' };
    }

    const id = Date.now();
    const newAccount: StoredAccount = {
      id,
      username: cleanUsername,
      email: normalizedEmail,
      password
    };
    this.helper.writeStorage(this.ACCOUNTS_KEY, [...accounts, newAccount]);

    const newUser: User = {
      id,
      username: cleanUsername,
      email: normalizedEmail,
      role: 'user'
    };
    this.setSession(newUser);
    return { success: true, user: newUser };
  }

  private setSession(user: User): void {
    this.currentUserSubject.next(user);
    this.helper.writeStorage(this.SESSION_KEY, user);
  }
}
