import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { ProjectService } from '../../data-access/project.service';
import { Project } from '../../models/project.model';
import { Translatable } from '../../models/translatable.model';
import { extractSafeYouTubeEmbedUrl, isSafeHttpUrl } from '../../core/utils/url-security';

@Component({
  selector: 'app-project-details',
  standalone: true,
  imports: [CommonModule, RouterLink, TranslatePipe],
  templateUrl: './project-details.html',
  styleUrl: './project-details.scss'
})
export class ProjectDetailsComponent implements OnInit {
  project?: Project;
  safeVideoUrl?: SafeResourceUrl;

  constructor(
    private route: ActivatedRoute,
    private projectService: ProjectService,
    private sanitizer: DomSanitizer,
    public translate: TranslateService
  ) {}

  ngOnInit() {
    this.route.paramMap.subscribe(params => {
      const slug = params.get('slug');
      if (slug) {
        this.projectService.getProjectBySlug(slug).subscribe(data => {
          this.project = data;
          this.safeVideoUrl = undefined;

          const safeEmbedUrl = extractSafeYouTubeEmbedUrl(this.project?.youtubeUrl);
          if (safeEmbedUrl) {
            this.safeVideoUrl = this.sanitizer.bypassSecurityTrustResourceUrl(safeEmbedUrl);
          }
        });
      }
    });
  }

  isSafeExternalUrl(url?: string): boolean {
    return isSafeHttpUrl(url);
  }

  getTranslated(text: Translatable | undefined): string {
    if (!text) return '';
    if (typeof text === 'string') return text;
    const lang = this.translate.currentLang() || 'en';
    return text[lang as 'en' | 'fr'] || text['en'];
  }
}