import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { ProfileService } from './profile.service';

describe('ProfileService', () => {
  let service: ProfileService;
  let httpMock: HttpTestingController;
  const origUseApi = environment.useApi;
  const origFallback = environment.allowLocalFallback;

  beforeEach(() => {
    localStorage.clear();
    environment.useApi = true;
    environment.allowLocalFallback = false;

    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(ProfileService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    environment.useApi = origUseApi;
    environment.allowLocalFallback = origFallback;
  });

  it('does not silently save unsaved changes when backend update fails', async () => {
    const profilePayload = {
      firstName: 'Othmane',
      lastName: 'Chaikhi',
      title: 'Architect',
      description: 'Desc',
      techStack: ['Angular'],
      email: 'othmane@example.com',
      phone: '+212600000000',
      location: 'Rabat',
      linkedin: '',
      github: ''
    };

    const promise = firstValueFrom(service.updateProfile(profilePayload)).catch(err => err);
    const req = httpMock.expectOne(`${environment.apiGatewayUrl}/portfolio/profile`);
    req.flush({ code: 'INTERNAL_SERVER_ERROR' }, { status: 500, statusText: 'Server Error' });

    const error = await promise;
    expect(error.status).toBe(500);
    expect(error.messageKey).toBe('API.ERRORS.SERVER_ERROR');
    expect(localStorage.getItem('portfolio_profile')).toBeNull();
  });
});
