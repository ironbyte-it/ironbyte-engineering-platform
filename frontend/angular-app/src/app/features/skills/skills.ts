import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { SkillService } from '../../data-access/skill.service';
import { Skill, SoftSkill, Language, Hobby } from '../../models/skill.model';
import { Translatable } from '../../models/translatable.model';

@Component({
  selector: 'app-skills',
  standalone: true,
  imports: [CommonModule, FormsModule, TranslatePipe],
  templateUrl: './skills.html',
  styleUrl: './skills.scss'
})
export class SkillsComponent implements OnInit {
  skills: Skill[] = [];
  softSkills: SoftSkill[] = [];
  languages: Language[] = [];
  hobbies: Hobby[] = [];
  
  filteredSkills: Skill[] = [];
  categories: string[] = [];
  selectedCategory: string = 'All';
  searchQuery: string = '';

  constructor(
    private skillService: SkillService,
    private sanitizer: DomSanitizer,
    public translate: TranslateService
  ) {}

  ngOnInit() {
    this.skillService.getSkills().subscribe(data => {
      this.skills = data;
      this.filteredSkills = data;
      this.categories = ['All', ...new Set(data.map(s => s.category))];
    });
    this.skillService.getSoftSkills().subscribe(data => this.softSkills = data);
    this.skillService.getLanguages().subscribe(data => this.languages = data);
    this.skillService.getHobbies().subscribe(data => this.hobbies = data);
  }

  getSafeHtml(svg: string): SafeHtml {
    return this.sanitizer.bypassSecurityTrustHtml(svg);
  }

  getTranslated(text: Translatable | undefined): string {
    if (!text) return '';
    if (typeof text === 'string') return text;
    const lang = this.translate.currentLang() || 'en';
    return text[lang as 'en' | 'fr'] || text['en'];
  }

  filterSkills() {
    this.filteredSkills = this.skills.filter(skill => {
      const matchCat = this.selectedCategory === 'All' || skill.category === this.selectedCategory;
      const matchSearch = skill.name.toLowerCase().includes(this.searchQuery.toLowerCase());
      return matchCat && matchSearch;
    });
  }

  selectCategory(cat: string) {
    this.selectedCategory = cat;
    this.filterSkills();
  }
}