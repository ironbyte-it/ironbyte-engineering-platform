import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideTranslateService } from '@ngx-translate/core';
import { BehaviorSubject, of } from 'rxjs';
import { CommunityComponent } from './community';
import { AuthService } from '../../data-access/auth.service';
import { ForumService } from '../../data-access/forum.service';

describe('CommunityComponent', () => {
  let component: CommunityComponent;
  let fixture: ComponentFixture<CommunityComponent>;
  let forumServiceSpy: { getPosts: ReturnType<typeof vi.fn>; createPost: ReturnType<typeof vi.fn>; upvotePost: ReturnType<typeof vi.fn> };

  beforeEach(async () => {
    forumServiceSpy = {
      getPosts: vi.fn().mockReturnValue(
        of([
          {
            id: 1,
            authorName: 'Othmane',
            title: 'Kafka Outbox',
            content: 'Discussion about Kafka transactional outbox.',
            createdAt: new Date(),
            upvotes: 3,
            replies: 1
          }
        ])
      ),
      createPost: vi.fn().mockReturnValue(of({})),
      upvotePost: vi.fn().mockReturnValue(of(undefined))
    };

    await TestBed.configureTestingModule({
      imports: [CommunityComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideTranslateService({ fallbackLang: 'en' }),
        {
          provide: AuthService,
          useValue: {
            currentUser$: new BehaviorSubject({
              id: 2,
              username: 'Imane',
              email: 'imane@example.com',
              role: 'user'
            }).asObservable()
          }
        },
        { provide: ForumService, useValue: forumServiceSpy }
      ]
    }).compileComponents();

    fixture = TestBed.createComponent(CommunityComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create and load posts from ForumService', () => {
    expect(component).toBeTruthy();
    expect(component.filteredPosts.length).toBe(1);
  });

  it('should publish a valid post when authenticated', () => {
    component.postForm.setValue({
      title: 'GraphQL BFF Caching',
      content: 'Using Redis with Spring for GraphQL.'
    });
    component.createPost();
    expect(forumServiceSpy.createPost).toHaveBeenCalledWith({
      authorName: 'Imane',
      title: 'GraphQL BFF Caching',
      content: 'Using Redis with Spring for GraphQL.'
    });
  });
});
