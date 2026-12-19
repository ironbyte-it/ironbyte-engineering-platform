import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners
} from '@angular/core';
import { provideRouter } from '@angular/router';
import { provideClientHydration, withEventReplay } from '@angular/platform-browser';
import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { provideTranslateService } from '@ngx-translate/core';
import { provideTranslateHttpLoader } from '@ngx-translate/http-loader';
import { provideUmami, withRouterTracking } from 'ngx-umami';
import { firstValueFrom } from 'rxjs';

import { routes } from './app.routes';
import { environment } from '../environments/environment';
import { validateEnvironment } from '../environments/environment.validator';
import { authInterceptor } from './core/interceptors/auth.interceptor';
import { AuthService } from './data-access/auth.service';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes),
    provideClientHydration(withEventReplay()),

    provideHttpClient(withFetch(), withInterceptors([authInterceptor])),

    // Demo auth provider is injected ONLY when supplied by non-production environment files.
    ...environment.demoProviders,

    provideAppInitializer(() => {
      validateEnvironment(environment);
      const authService = inject(AuthService);
      return firstValueFrom(authService.restoreSession());
    }),

    // Configuration de la traduction (v18)
    provideTranslateService({
      fallbackLang: 'en',
      loader: provideTranslateHttpLoader({
        prefix: './i18n/',
        suffix: '.json'
      })
    }),

    // --- CONFIGURATION UMAMI ---
    provideUmami({
      websiteId: '82516678-fe1d-4f4e-9c37-9868831e26ef',
      src: 'https://cloud.umami.is/script.js'
    }),
    withRouterTracking()
  ]
};
