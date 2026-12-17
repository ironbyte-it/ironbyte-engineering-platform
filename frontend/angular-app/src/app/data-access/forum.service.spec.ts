import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ForumService } from './forum.service';

describe('ForumService', () => {
  let service: ForumService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(ForumService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('should load forum posts from local JSON and allow creating & upvoting posts', () => {
    let latestPosts: unknown[] = [];
    service.getPosts().subscribe(posts => {
      latestPosts = posts;
    });

    const req = httpMock.expectOne('./data/forum.json');
    req.flush([
      {
        id: 1,
        authorName: 'DevGuru',
        title: 'RAG question',
        content: 'How to chunk?',
        createdAt: '2026-10-12T10:00:00.000Z',
        upvotes: 2,
        replies: 0
      }
    ]);

    expect(latestPosts.length).toBe(1);

    service.createPost({
      authorName: 'Othmane',
      title: 'GraphQL BFF',
      content: 'Using Spring for GraphQL at the Gateway.'
    });

    expect(latestPosts.length).toBe(2);
    service.upvotePost(1);
    expect((latestPosts as Array<{ id: number; upvotes: number }>).find(p => p.id === 1)?.upvotes).toBe(3);
  });
});
