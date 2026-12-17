import { Injectable, Inject, PLATFORM_ID } from '@angular/core';
import { CanActivate, Router } from '@angular/router';
import { isPlatformBrowser } from '@angular/common';
import { AuthService } from '../../data-access/auth.service';

@Injectable({
  providedIn: 'root'
})
export class AdminGuard implements CanActivate {

  constructor(
    private authService: AuthService,
    private router: Router,
    @Inject(PLATFORM_ID) private platformId: Object
  ) {}

  canActivate(): boolean {
    if (isPlatformBrowser(this.platformId)) {
      const user = this.authService.getCurrentUser();

      // Si l'utilisateur est connecté ET qu'il est admin
      if (user && user.role === 'admin') {
        return true;
      }

      if (!user) {
        this.router.navigate(['/login']);
        return false;
      }
    }

    // Sinon (utilisateur standard), redirection vers la page d'accueil
    this.router.navigate(['/']);
    return false;
  }
}