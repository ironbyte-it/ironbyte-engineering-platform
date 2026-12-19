import { Observable } from 'rxjs';
import { User } from '../../models/user.model';

export interface AuthResult {
  success: boolean;
  user?: User;
  errorKey?: string;
}

export interface DemoAuthStrategy {
  login(email: string, password: string): Observable<AuthResult>;
  register(username: string, email: string, password: string): Observable<AuthResult>;
  restoreSession(): User | null;
  clearSession(): void;
}
