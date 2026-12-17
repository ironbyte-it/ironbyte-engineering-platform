import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { ProjectService } from '../../data-access/project.service';
import { Project } from '../../models/project.model';
import { Translatable } from '../../models/translatable.model';
import { ScrollRevealDirective } from '../../shared/directives/scroll-reveal.directive'; // <-- AJOUT

@Component({
  selector: 'app-projects',
  standalone: true,
  imports: [
    CommonModule, 
    RouterLink, 
    TranslatePipe, 
    ScrollRevealDirective // <-- AJOUT ICI
  ],
  templateUrl: './projects.html',
  styleUrl: './projects.scss'
})
export class ProjectsComponent implements OnInit {
  projects: Project[] = [];
  filteredProjects: Project[] = [];
  technologies: string[] = [];
  selectedTech: string = 'All';

  constructor(
    private projectService: ProjectService,
    public translate: TranslateService
  ) {}

  ngOnInit() {
    this.projectService.getProjects().subscribe(data => {
      this.projects = data;
      this.filteredProjects = data;
      // On extrait les technologies uniques
      const allTechs = data.flatMap(p => p.technologies);
      this.technologies = ['All', ...new Set(allTechs)];
    });
  }

  getTranslated(text: Translatable | undefined): string {
    if (!text) return '';
    if (typeof text === 'string') return text;
    const lang = this.translate.currentLang() || 'en';
    return text[lang as 'en' | 'fr'] || text['en'];
  }

  filterByTech(tech: string) {
    this.selectedTech = tech;
    if (tech === 'All') {
      this.filteredProjects = this.projects;
    } else {
      this.filteredProjects = this.projects.filter(p => p.technologies.includes(tech));
    }
  }
}