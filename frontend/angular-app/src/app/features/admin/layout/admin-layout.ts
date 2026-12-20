import { Component, Inject, PLATFORM_ID } from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { RouterOutlet, RouterLink, RouterLinkActive, Router } from '@angular/router';
import { AuthService } from '../../../data-access/auth.service';
import { DataAccessHelper, DataSourceOrigin } from '../../../data-access/data-access.helper';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';

@Component({
  selector: 'app-admin-layout',
  standalone: true,
  imports: [CommonModule, RouterOutlet, RouterLink, RouterLinkActive, TranslatePipe],
  templateUrl: './admin-layout.html',
  styleUrl: './admin-layout.scss'
})
export class AdminLayoutComponent {
  currentLang = 'en';
  dataSource: DataSourceOrigin = 'mock';

  constructor(
    public authService: AuthService,
    private helper: DataAccessHelper,
    private translate: TranslateService,
    private router: Router,
    @Inject(PLATFORM_ID) private platformId: Object
  ) {
    this.helper.dataSource$.subscribe(origin => {
      this.dataSource = origin;
    });
    if (isPlatformBrowser(this.platformId)) {
      this.currentLang = this.readSavedLang();
      this.translate.use(this.currentLang);
    }
  }

  switchLanguage(lang: string) {
    this.currentLang = lang;
    this.translate.use(lang);
    if (isPlatformBrowser(this.platformId)) {
      localStorage.setItem('lang', lang);
    }
  }

  logout() {
    this.authService.logout();
    this.router.navigate(['/']); // Redirection vers l'accueil
  }

  getUserInitial(): string {
    const user = this.authService.getCurrentUser();
    return user && user.username ? user.username.charAt(0).toUpperCase() : '?';
  }

  private readSavedLang(): 'fr' | 'en' {
    try {
      const saved = localStorage.getItem('lang');
      return saved === 'fr' || saved === 'en' ? saved : 'en';
    } catch {
      return 'en';
    }
  }
}
