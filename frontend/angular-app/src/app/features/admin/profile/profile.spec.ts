import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideTranslateService } from '@ngx-translate/core';
import { of, throwError } from 'rxjs';
import { ProfileService } from '../../../data-access/profile.service';
import { AdminProfileComponent } from './profile';

describe('AdminProfileComponent', () => {
  let component: AdminProfileComponent;
  let fixture: ComponentFixture<AdminProfileComponent>;
  let profileService: ProfileService;

  const mockProfile = {
    firstName: 'Othmane',
    lastName: 'Chaikhi',
    title: 'Software Engineer',
    description: 'Portfolio',
    techStack: ['Java'],
    email: 'othmane@example.com',
    phone: '+212600000000',
    location: 'Rabat',
    linkedin: '',
    github: ''
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AdminProfileComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTranslateService({ fallbackLang: 'en' })
      ]
    }).compileComponents();

    profileService = TestBed.inject(ProfileService);
    vi.spyOn(profileService, 'getProfile').mockReturnValue(of(mockProfile));

    fixture = TestBed.createComponent(AdminProfileComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('displays error banner and suppresses success state when API save fails', () => {
    vi.spyOn(profileService, 'updateProfile').mockReturnValue(
      throwError(() => ({
        status: 500,
        code: 'SERVER_ERROR',
        messageKey: 'API.ERRORS.SERVER_ERROR',
        message: 'Server error',
        isNetworkError: false
      }))
    );

    component.saveProfile();
    fixture.detectChanges();

    expect(component.isSuccess).toBe(false);
    expect(component.errorKey).toBe('API.ERRORS.SERVER_ERROR');
    expect(fixture.nativeElement.querySelector('.error-banner')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('.success-banner')).toBeNull();
  });
});
