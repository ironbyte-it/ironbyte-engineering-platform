import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { ProfileService } from '../../data-access/profile.service';
import { ExperienceService } from '../../data-access/experience.service';
import { Profile } from '../../models/profile.model';
import { Experience, Certification } from '../../models/experience.model';
import { Translatable } from '../../models/translatable.model';

@Component({
  selector: 'app-about',
  standalone: true,
  imports: [CommonModule, TranslatePipe],
  templateUrl: './about.html',
  styleUrl: './about.scss'
})
export class AboutComponent implements OnInit {
  profile!: Profile;
  workExperiences: Experience[] = [];
  education: Experience[] = [];
  certifications: Certification[] = [];

  constructor(
    private profileService: ProfileService,
    private experienceService: ExperienceService,
    public translate: TranslateService
  ) {}

  ngOnInit() {
    this.profileService.getProfile().subscribe(data => this.profile = data);
    
    this.experienceService.getExperiences().subscribe(data => {
      // On sépare les données
      this.workExperiences = data.filter(exp => exp.type === 'work');
      this.education = data.filter(exp => exp.type === 'education');
    });

    this.experienceService.getCertifications().subscribe(data => this.certifications = data);
  }

  getTranslated(text: Translatable | undefined): string {
    if (!text) return '';
    if (typeof text === 'string') return text;
    const lang = this.translate.currentLang() || 'en';
    return text[lang as 'en' | 'fr'] || text['en'];
  }
}