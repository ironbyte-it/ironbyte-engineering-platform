import { Injectable } from '@angular/core';
import { Observable, map, shareReplay } from 'rxjs';
import { Experience, Certification } from '../models/experience.model';
import { DataAccessHelper } from './data-access.helper';

interface ExperiencesPayload {
  experiences: Experience[];
  certifications: Certification[];
}

@Injectable({
  providedIn: 'root'
})
export class ExperienceService {
  private payload$?: Observable<ExperiencesPayload>;

  constructor(private helper: DataAccessHelper) {}

  getExperiences(): Observable<Experience[]> {
    return this.getPayload().pipe(map(data => data.experiences));
  }

  getCertifications(): Observable<Certification[]> {
    return this.getPayload().pipe(map(data => data.certifications));
  }

  private getPayload(): Observable<ExperiencesPayload> {
    if (!this.payload$) {
      this.payload$ = this.helper
        .loadWithFallback<ExperiencesPayload>('portfolio', '/experiences', './data/experiences.json')
        .pipe(shareReplay(1));
    }
    return this.payload$;
  }
}
