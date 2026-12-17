import { Injectable } from '@angular/core';
import { Observable, map, shareReplay } from 'rxjs';
import { Skill, SoftSkill, Language, Hobby } from '../models/skill.model';
import { DataAccessHelper } from './data-access.helper';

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
  private payload$?: Observable<SkillsPayload>;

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
    if (!this.payload$) {
      this.payload$ = this.helper
        .loadWithFallback<SkillsPayload>('portfolio', '/skills', './data/skills.json')
        .pipe(shareReplay(1));
    }
    return this.payload$;
  }
}
