import { Injectable } from '@angular/core';
import { BehaviorSubject, Observable, filter, map } from 'rxjs';
import { Experience, Certification } from '../models/experience.model';
import { ApiOperationError, DataAccessHelper, normalizeHttpError } from './data-access.helper';

interface ExperiencesPayload {
  experiences: Experience[];
  certifications: Certification[];
}

@Injectable({
  providedIn: 'root'
})
export class ExperienceService {
  private payloadSubject = new BehaviorSubject<ExperiencesPayload | null>(null);
  private errorSubject = new BehaviorSubject<ApiOperationError | null>(null);
  private loaded = false;

  public readonly error$ = this.errorSubject.asObservable();

  constructor(private helper: DataAccessHelper) {}

  getExperiences(): Observable<Experience[]> {
    return this.getPayload().pipe(map(data => data.experiences));
  }

  getCertifications(): Observable<Certification[]> {
    return this.getPayload().pipe(map(data => data.certifications));
  }

  private getPayload(): Observable<ExperiencesPayload> {
    this.ensureLoaded();
    return this.payloadSubject.asObservable().pipe(
      filter((payload): payload is ExperiencesPayload => payload !== null)
    );
  }

  private ensureLoaded(): void {
    if (this.loaded) return;
    this.loaded = true;
    this.errorSubject.next(null);

    this.helper
      .loadWithFallback<ExperiencesPayload>('portfolio', '/experiences', './data/experiences.json')
      .subscribe({
        next: data => this.payloadSubject.next(data),
        error: err => {
          this.loaded = false;
          this.errorSubject.next(err?.code ? err : normalizeHttpError(err));
        }
      });
  }
}
