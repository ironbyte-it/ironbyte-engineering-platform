import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter } from '@angular/router';
import { provideClientHydration, withEventReplay } from '@angular/platform-browser';
import { provideHttpClient, withFetch } from '@angular/common/http';
import { provideTranslateService } from '@ngx-translate/core';
import { provideTranslateHttpLoader } from '@ngx-translate/http-loader';
import { provideUmami, withRouterTracking } from 'ngx-umami'; // <-- Import Umami

import { routes } from './app.routes';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes),
    provideClientHydration(withEventReplay()),
    
    provideHttpClient(withFetch()),
    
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
      websiteId: '82516678-fe1d-4f4e-9c37-9868831e26ef', // Votre ID
      src: 'https://cloud.umami.is/script.js' // L'URL de votre script
    }),
    withRouterTracking() // Active le tracking automatique des pages
  ]
};