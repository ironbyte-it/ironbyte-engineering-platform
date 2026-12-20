import { Injectable, Inject, PLATFORM_ID } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, of, tap, throwError } from 'rxjs';
import { environment } from '../../environments/environment';

export type ApiEndpointKey = keyof typeof environment.endpoints;
export type DataSourceOrigin = 'mock' | 'api' | 'mock-fallback';

export interface ApiOperationError {
  status: number;
  code: string;
  messageKey: string;
  message: string;
  isNetworkError: boolean;
}

export function normalizeHttpError(err: unknown): ApiOperationError {
  if (err instanceof HttpErrorResponse) {
    const serverCode = typeof err.error?.code === 'string' ? err.error.code : '';
    const isNetwork = err.status === 0;

    if (isNetwork) {
      return {
        status: 0,
        code: 'SERVICE_UNAVAILABLE',
        messageKey: 'API.ERRORS.SERVICE_UNAVAILABLE',
        message: 'Unable to reach the backend service.',
        isNetworkError: true
      };
    }

    if (err.status === 401) {
      return {
        status: 401,
        code: serverCode || 'UNAUTHORIZED',
        messageKey: 'API.ERRORS.UNAUTHORIZED',
        message: 'Authentication is required.',
        isNetworkError: false
      };
    }

    if (err.status === 403) {
      return {
        status: 403,
        code: serverCode || 'ACCESS_DENIED',
        messageKey: 'API.ERRORS.FORBIDDEN',
        message: 'You do not have permission to perform this action.',
        isNetworkError: false
      };
    }

    if (err.status === 404) {
      return {
        status: 404,
        code: serverCode || 'RESOURCE_NOT_FOUND',
        messageKey: 'API.ERRORS.NOT_FOUND',
        message: 'The requested resource was not found.',
        isNetworkError: false
      };
    }

    if (err.status === 422 || err.status === 400) {
      return {
        status: err.status,
        code: serverCode || 'VALIDATION_FAILED',
        messageKey: 'API.ERRORS.VALIDATION_FAILED',
        message: 'Please verify the submitted fields.',
        isNetworkError: false
      };
    }

    return {
      status: err.status,
      code: serverCode || 'API_ERROR',
      messageKey: 'API.ERRORS.SERVER_ERROR',
      message: 'A server error occurred while processing the request.',
      isNetworkError: false
    };
  }

  return {
    status: 500,
    code: 'UNKNOWN_ERROR',
    messageKey: 'API.ERRORS.SERVER_ERROR',
    message: 'An unexpected error occurred.',
    isNetworkError: false
  };
}

@Injectable({
  providedIn: 'root'
})
export class DataAccessHelper {
  private readonly dataSourceSubject = new BehaviorSubject<DataSourceOrigin>(
    environment.useApi ? 'api' : 'mock'
  );
  public readonly dataSource$ = this.dataSourceSubject.asObservable();

  constructor(
    private http: HttpClient,
    @Inject(PLATFORM_ID) private platformId: Object
  ) {
    this.purgeLegacyLocalStorage();
  }

  /**
   * Mock-mode data lives in sessionStorage only (cleared when the tab closes) and is never
   * persisted at all in production builds.
   */
  private get storage(): Storage | null {
    if (environment.production || !isPlatformBrowser(this.platformId)) {
      return null;
    }
    return sessionStorage;
  }

  /** Removes data written to localStorage by older versions of the app (privacy clean-up). */
  private purgeLegacyLocalStorage(): void {
    if (!isPlatformBrowser(this.platformId)) {
      return;
    }
    try {
      Object.keys(localStorage)
        .filter(key => key.startsWith('portfolio_'))
        .forEach(key => localStorage.removeItem(key));
    } catch {
      // Storage may be blocked (private mode / policy): nothing to clean.
    }
  }

  get useApi(): boolean {
    return environment.useApi;
  }

  get useAuthApi(): boolean {
    return environment.useApi || environment.useAuthApi;
  }

  get allowLocalFallback(): boolean {
    return !environment.production && environment.allowLocalFallback;
  }

  get dataSourceOrigin(): DataSourceOrigin {
    return this.dataSourceSubject.value;
  }

  apiUrl(endpoint: ApiEndpointKey, path = ''): string {
    const baseUrl = endpoint === 'auth' ? environment.authApiUrl : environment.apiGatewayUrl;
    return `${baseUrl}${environment.endpoints[endpoint]}${path}`;
  }

  readStorage<T>(key: string): T | null {
    const store = this.storage;
    if (!store) {
      return null;
    }
    const raw = store.getItem(key);
    if (!raw) {
      return null;
    }
    try {
      return JSON.parse(raw) as T;
    } catch {
      store.removeItem(key);
      return null;
    }
  }

  writeStorage<T>(key: string, value: T): void {
    try {
      this.storage?.setItem(key, JSON.stringify(value));
    } catch {
      // Quota exceeded or storage blocked: mock data simply stays in memory.
    }
  }

  removeStorage(key: string): void {
    this.storage?.removeItem(key);
  }

  loadWithFallback<T>(
    endpoint: ApiEndpointKey,
    apiPath: string,
    localAssetPath: string,
    storageKey?: string
  ): Observable<T> {
    if (this.useApi) {
      return this.http.get<T>(this.apiUrl(endpoint, apiPath)).pipe(
        tap(() => this.dataSourceSubject.next('api')),
        catchError(err => {
          const normalized = normalizeHttpError(err);
          if (this.allowLocalFallback) {
            console.warn(
              `[DataAccessHelper] API request failed for ${endpoint}${apiPath} (${normalized.status}); using dev mock fallback.`,
              normalized.code
            );
            this.dataSourceSubject.next('mock-fallback');
            return this.loadLocal<T>(localAssetPath, storageKey);
          }
          return throwError(() => normalized);
        })
      );
    }

    this.dataSourceSubject.next('mock');
    return this.loadLocal<T>(localAssetPath, storageKey);
  }

  private loadLocal<T>(localAssetPath: string, storageKey?: string): Observable<T> {
    if (storageKey) {
      const cached = this.readStorage<T>(storageKey);
      if (cached !== null) {
        return of(cached);
      }
    }

    return this.http.get<T>(localAssetPath).pipe(
      tap(data => {
        if (storageKey) {
          this.writeStorage(storageKey, data);
        }
      })
    );
  }
}
