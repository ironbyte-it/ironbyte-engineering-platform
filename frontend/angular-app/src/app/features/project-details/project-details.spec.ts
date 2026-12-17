import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { of } from 'rxjs';
import { ProjectDetailsComponent } from './project-details';
import { ProjectService } from '../../data-access/project.service';

describe('ProjectDetailsComponent', () => {
  let component: ProjectDetailsComponent;
  let fixture: ComponentFixture<ProjectDetailsComponent>;

  function setupWithProject(youtubeUrl?: string) {
    TestBed.resetTestingModule();
    return TestBed.configureTestingModule({
      imports: [ProjectDetailsComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTranslateService({ fallbackLang: 'en' }),
        {
          provide: ActivatedRoute,
          useValue: { paramMap: of(convertToParamMap({ slug: 'demo-project' })) }
        },
        {
          provide: ProjectService,
          useValue: {
            getProjectBySlug: () =>
              of({
                id: 1,
                slug: 'demo-project',
                title: 'Demo',
                shortDescription: 'Short',
                description: 'Desc',
                technologies: ['Angular'],
                category: 'Frontend',
                featured: true,
                youtubeUrl
              })
          }
        }
      ]
    }).compileComponents();
  }

  it('should sanitize and accept valid YouTube URLs', async () => {
    await setupWithProject('https://www.youtube.com/watch?v=dQw4w9WgXcQ');
    fixture = TestBed.createComponent(ProjectDetailsComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();

    expect(component).toBeTruthy();
    expect(component.safeVideoUrl).toBeDefined();
  });

  it('should reject untrusted iframe URLs', async () => {
    await setupWithProject('https://evil.example.com/embed/dQw4w9WgXcQ');
    fixture = TestBed.createComponent(ProjectDetailsComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();

    expect(component.safeVideoUrl).toBeUndefined();
  });
});
