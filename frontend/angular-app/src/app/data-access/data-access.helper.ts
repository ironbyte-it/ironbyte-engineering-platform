import { Injectable, Inject, PLATFORM_ID } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Observable, of, catchError, tap } from 'rxjs';
import { environment } from '../../environments/environment';

export type ApiEndpointKey = keyof typeof environment.endpoints;

@Injectable({
  providedIn: 'root'
})
export class DataAccessHelper {
  constructor(
    private http: HttpClient,
    @Inject(PLATFORM_ID) private platformId: Object
  ) {}

  get useApi(): boolean {
    return environment.useApi;
  }

  apiUrl(endpoint: ApiEndpointKey, path = ''): string {
    return `${environment.apiGatewayUrl}${environment.endpoints[endpoint]}${path}`;
  }

  readStorage<T>(key: string): T | null {
    if (!isPlatformBrowser(this.platformId)) {
      return null;
    }
    const raw = localStorage.getItem(key);
    if (!raw) {
      return null;
    }
    try {
      return JSON.parse(raw) as T;
    } catch {
      localStorage.removeItem(key);
      return null;
    }
  }

  writeStorage<T>(key: string, value: T): void {
    if (!isPlatformBrowser(this.platformId)) {
      return;
    }
    localStorage.setItem(key, JSON.stringify(value));
  }

  removeStorage(key: string): void {
    if (!isPlatformBrowser(this.platformId)) {
      return;
    }
    localStorage.removeItem(key);
  }

  loadWithFallback<T>(
    endpoint: ApiEndpointKey,
    apiPath: string,
    localAssetPath: string,
    storageKey?: string
  ): Observable<T> {
    if (this.useApi) {
      return this.http.get<T>(this.apiUrl(endpoint, apiPath)).pipe(
        catchError(() => this.loadLocal<T>(localAssetPath, storageKey))
      );
    }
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
