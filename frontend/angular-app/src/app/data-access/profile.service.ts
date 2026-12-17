import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, of } from 'rxjs';
import { Profile } from '../models/profile.model';
import { DataAccessHelper } from './data-access.helper';

@Injectable({
  providedIn: 'root'
})
export class ProfileService {
  private readonly STORAGE_KEY = 'portfolio_profile';
  private profileSubject = new BehaviorSubject<Profile | null>(null);
  private loaded = false;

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

  updateProfile(updatedProfile: Profile): void {
    if (this.helper.useApi) {
      this.http
        .put<Profile>(this.helper.apiUrl('portfolio', '/profile'), updatedProfile)
        .pipe(catchError(() => of(updatedProfile)))
        .subscribe(saved => this.commitLocal(saved));
      return;
    }
    this.commitLocal(updatedProfile);
  }

  private ensureLoaded(): void {
    if (this.loaded) return;
    this.loaded = true;
    this.helper
      .loadWithFallback<Profile>('portfolio', '/profile', './data/profile.json', this.STORAGE_KEY)
      .subscribe({
        next: data => this.profileSubject.next(data),
        error: () => {
          this.loaded = false;
        }
      });
  }

  private commitLocal(profile: Profile): void {
    this.helper.writeStorage(this.STORAGE_KEY, profile);
    this.profileSubject.next(profile);
  }
}
