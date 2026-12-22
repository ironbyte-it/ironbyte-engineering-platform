import { Component, OnInit, Inject, PLATFORM_ID, HostListener } from '@angular/core';
import { isPlatformBrowser, CommonModule } from '@angular/common';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { AuthService } from '../../data-access/auth.service';
import { User } from '../../models/user.model';

@Component({
  selector: 'app-header',
  standalone: true,
  imports: [RouterLink, RouterLinkActive, TranslatePipe, CommonModule],
  templateUrl: './header.html',
  styleUrl: './header.scss'
})
export class Header implements OnInit {
  currentLang = 'en';
  currentUser: User | null = null;
  isMenuOpen = false;
  isMobileMenuOpen = false; // <-- Nouveau

  constructor(
    private translate: TranslateService,
    private authService: AuthService,
    @Inject(PLATFORM_ID) private platformId: Object
  ) {}

  ngOnInit() {
    if (isPlatformBrowser(this.platformId)) {
      const savedLang = this.readSavedLang();
      this.currentLang = savedLang;
      this.translate.use(savedLang);
    }

    this.authService.currentUser$.subscribe(user => {
      this.currentUser = user;
    });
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
    this.isMenuOpen = false;
    this.isMobileMenuOpen = false;
  }

  toggleMenu(event: Event) {
    event.stopPropagation();
    this.isMenuOpen = !this.isMenuOpen;
  }

  // --- MENU MOBILE ---
  toggleMobileMenu() {
    this.isMobileMenuOpen = !this.isMobileMenuOpen;
    // Empêche le scroll du body quand le menu est ouvert
    if (isPlatformBrowser(this.platformId)) {
      document.body.style.overflow = this.isMobileMenuOpen ? 'hidden' : 'auto';
    }
  }

  // --- FERMETURE AUTOMATIQUE DU MENU ---
  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent) {
    const target = event.target as HTMLElement;
    if (!target.closest('.user-profile')) {
      this.isMenuOpen = false;
    }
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
