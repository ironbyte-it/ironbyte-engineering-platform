import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, of, tap, throwError } from 'rxjs';
import { Profile } from '../models/profile.model';
import { ApiOperationError, DataAccessHelper, normalizeHttpError } from './data-access.helper';

@Injectable({
  providedIn: 'root'
})
export class ProfileService {
  private readonly STORAGE_KEY = 'portfolio_profile';
  private profileSubject = new BehaviorSubject<Profile | null>(null);
  private loadingSubject = new BehaviorSubject<boolean>(false);
  private errorSubject = new BehaviorSubject<ApiOperationError | null>(null);
  private loaded = false;

  public readonly loading$ = this.loadingSubject.asObservable();
  public readonly error$ = this.errorSubject.asObservable();

  constructor(
    private http: HttpClient,
    private helper: DataAccessHelper
  ) {}

  getProfile(): Observable<Profile> {
    this.ensureLoaded();
    return this.profileSubject.asObservable().pipe(
      filter((profile): profile is Profile => profile !== null)
    );
  }

  reload(): void {
    this.loaded = false;
    this.ensureLoaded();
  }

  updateProfile(updatedProfile: Profile): Observable<Profile> {
    this.errorSubject.next(null);

    if (this.helper.useApi) {
      this.loadingSubject.next(true);
      return this.http.put<Profile>(this.helper.apiUrl('portfolio', '/profile'), updatedProfile).pipe(
        tap(saved => {
          this.loadingSubject.next(false);
          this.commitLocal(saved);
        }),
        catchError(err => {
          const normalized = normalizeHttpError(err);
          this.loadingSubject.next(false);
          this.errorSubject.next(normalized);
          return throwError(() => normalized);
        })
      );
    }

    this.commitLocal(updatedProfile);
    return of(updatedProfile);
  }

  private ensureLoaded(): void {
    if (this.loaded) return;
    this.loaded = true;
    this.loadingSubject.next(true);
    this.errorSubject.next(null);

    this.helper
      .loadWithFallback<Profile>('portfolio', '/profile', './data/profile.json', this.STORAGE_KEY)
      .subscribe({
        next: data => {
          this.loadingSubject.next(false);
          this.profileSubject.next(data);
        },
        error: err => {
          this.loaded = false;
          this.loadingSubject.next(false);
          this.errorSubject.next(err?.code ? err : normalizeHttpError(err));
        }
      });
  }

  private commitLocal(profile: Profile): void {
    if (!this.helper.useApi) {
      this.helper.writeStorage(this.STORAGE_KEY, profile);
    }
    this.profileSubject.next(profile);
  }
}
