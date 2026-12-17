import { Component, OnInit, HostListener } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';

import { ProfileService } from '../../data-access/profile.service';
import { SkillService } from '../../data-access/skill.service';
import { ValueService } from '../../data-access/value.service';
import { ProjectService } from '../../data-access/project.service';
import { BlogService } from '../../data-access/blog.service';

import { Profile } from '../../models/profile.model';
import { Skill } from '../../models/skill.model';
import { ValueCard } from '../../models/value-card.model';
import { Project } from '../../models/project.model';
import { BlogPost } from '../../models/blog-post.model';
import { Translatable } from '../../models/translatable.model';

import { ScrollRevealDirective } from '../../shared/directives/scroll-reveal.directive';

@Component({
  selector: 'app-home',
  standalone: true,
  imports: [RouterLink, CommonModule, TranslatePipe, ScrollRevealDirective],
  templateUrl: './home.html',
  styleUrl: './home.scss'
})
export class HomeComponent implements OnInit {
  
  profile!: Profile;
  skills: Skill[] = [];
  valueCards: ValueCard[] = [];
  featuredProjects: Project[] = [];
  latestPosts: BlogPost[] = [];
  
  scrollY = 0;
  isMobile = false; // <-- Nouveau

  constructor(
    private profileService: ProfileService,
    private skillService: SkillService,
    private valueService: ValueService,
    private projectService: ProjectService,
    private blogService: BlogService,
    private sanitizer: DomSanitizer,
    public translate: TranslateService
  ) {}

  ngOnInit() {
    this.profileService.getProfile().subscribe(data => this.profile = data);
    this.skillService.getSkills().subscribe(data => this.skills = data.slice(0, 4));
    this.valueService.getValues().subscribe(data => this.valueCards = data);

    this.projectService.getProjects().subscribe(data => {
      this.featuredProjects = data.slice(0, 3);
    });

    this.blogService.getPosts().subscribe(data => {
      const sorted = [...data].sort((a, b) => b.publishedAt.getTime() - a.publishedAt.getTime());
      this.latestPosts = sorted.slice(0, 3);
    });

    // Détection de la taille de l'écran au démarrage
    if (typeof window !== 'undefined') {
      this.isMobile = window.innerWidth <= 900;
    }
  }

  @HostListener('window:resize', [])
  onResize() {
    if (typeof window !== 'undefined') {
      this.isMobile = window.innerWidth <= 900;
    }
  }

  @HostListener('window:scroll', [])
  onWindowScroll() {
    // On ne calcule le scroll que si on n'est pas sur mobile
    if (!this.isMobile) {
      this.scrollY = window.scrollY;
    }
  }

  getTranslated(text: Translatable | undefined): string {
    if (!text) return '';
    if (typeof text === 'string') return text;
    const currentLang = this.translate.currentLang() || 'en';
    return text[currentLang as 'en' | 'fr'] || text['en'];
  }

  getSafeHtml(svg: string): SafeHtml {
    return this.sanitizer.bypassSecurityTrustHtml(svg);
  }

  onMouseMove(event: MouseEvent) {
    const container = document.querySelector('.avatar-container') as HTMLElement;
    if (!container) return;
    const { clientX, clientY } = event;
    const { innerWidth, innerHeight } = window;
    const rotateY = ((clientX / innerWidth) - 0.5) * 30;
    const rotateX = ((clientY / innerHeight) - 0.5) * -30;
    container.style.transform = `rotateY(${rotateY}deg) rotateX(${rotateX}deg)`;
  }

  onMouseLeave() {
    const container = document.querySelector('.avatar-container') as HTMLElement;
    if (container) {
      container.style.transform = `rotateY(0deg) rotateX(0deg)`;
    }
  }
}