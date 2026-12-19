import { Injectable } from '@angular/core';
import { BehaviorSubject, Observable, filter, map } from 'rxjs';
import { Skill, SoftSkill, Language, Hobby } from '../models/skill.model';
import { ApiOperationError, DataAccessHelper, normalizeHttpError } from './data-access.helper';

interface SkillsPayload {
  skills: Skill[];
  softSkills: SoftSkill[];
  languages: Language[];
  hobbies: Hobby[];
}

@Injectable({
  providedIn: 'root'
})
export class SkillService {
  private payloadSubject = new BehaviorSubject<SkillsPayload | null>(null);
  private errorSubject = new BehaviorSubject<ApiOperationError | null>(null);
  private loaded = false;

  public readonly error$ = this.errorSubject.asObservable();

  constructor(private helper: DataAccessHelper) {}

  getSkills(): Observable<Skill[]> {
    return this.getPayload().pipe(map(data => data.skills));
  }

  getSoftSkills(): Observable<SoftSkill[]> {
    return this.getPayload().pipe(map(data => data.softSkills));
  }

  getLanguages(): Observable<Language[]> {
    return this.getPayload().pipe(map(data => data.languages));
  }

  getHobbies(): Observable<Hobby[]> {
    return this.getPayload().pipe(map(data => data.hobbies));
  }

  private getPayload(): Observable<SkillsPayload> {
    this.ensureLoaded();
    return this.payloadSubject.asObservable().pipe(
      filter((payload): payload is SkillsPayload => payload !== null)
    );
  }

  private ensureLoaded(): void {
    if (this.loaded) return;
    this.loaded = true;
    this.errorSubject.next(null);

    this.helper
      .loadWithFallback<SkillsPayload>('portfolio', '/skills', './data/skills.json')
      .subscribe({
        next: data => this.payloadSubject.next(data),
        error: err => {
          this.loaded = false;
          this.errorSubject.next(err?.code ? err : normalizeHttpError(err));
        }
      });
  }
}
