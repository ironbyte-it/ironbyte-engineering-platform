import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, map, of } from 'rxjs';
import { BlogPost } from '../models/blog-post.model';
import { DataAccessHelper } from './data-access.helper';

@Injectable({
  providedIn: 'root'
})
export class BlogService {
  private readonly STORAGE_KEY = 'portfolio_blog_posts';
  private postsSubject = new BehaviorSubject<BlogPost[] | null>(null);
  private loaded = false;

  constructor(
    private http: HttpClient,
    private helper: DataAccessHelper
  ) {}

  getPosts(): Observable<BlogPost[]> {
    this.ensureLoaded();
    return this.postsSubject.asObservable().pipe(
      filter((posts): posts is BlogPost[] => posts !== null)
    );
  }

  getPostBySlug(slug: string): Observable<BlogPost | undefined> {
    return this.getPosts().pipe(
      map(posts => posts.find(p => p.slug === slug))
    );
  }

  addPost(post: BlogPost): void {
    const normalized = this.normalizePost(post);
    const current = this.postsSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .post<BlogPost>(this.helper.apiUrl('blog', '/posts'), normalized)
        .pipe(
          map(p => this.normalizePost(p)),
          catchError(() => of(normalized))
        )
        .subscribe(created => this.commitLocal([...current, created]));
      return;
    }
    this.commitLocal([...current, normalized]);
  }

  updatePost(updatedPost: BlogPost): void {
    const normalized = this.normalizePost(updatedPost);
    const current = this.postsSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .put<BlogPost>(this.helper.apiUrl('blog', `/posts/${normalized.id}`), normalized)
        .pipe(
          map(p => this.normalizePost(p)),
          catchError(() => of(normalized))
        )
        .subscribe(saved =>
          this.commitLocal(current.map(p => (p.id === saved.id ? saved : p)))
        );
      return;
    }
    this.commitLocal(current.map(p => (p.id === normalized.id ? normalized : p)));
  }

  deletePost(id: number): void {
    const current = this.postsSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .delete<void>(this.helper.apiUrl('blog', `/posts/${id}`))
        .pipe(catchError(() => of(undefined)))
        .subscribe(() => this.commitLocal(current.filter(p => p.id !== id)));
      return;
    }
    this.commitLocal(current.filter(p => p.id !== id));
  }

  private ensureLoaded(): void {
    if (this.loaded) return;
    this.loaded = true;
    this.helper
      .loadWithFallback<BlogPost[]>('blog', '/posts', './data/blog.json', this.STORAGE_KEY)
      .pipe(map(posts => posts.map(p => this.normalizePost(p))))
      .subscribe({
        next: data => this.postsSubject.next(data),
        error: () => {
          this.loaded = false;
        }
      });
  }

  private normalizePost(post: BlogPost): BlogPost {
    return {
      ...post,
      publishedAt: post.publishedAt instanceof Date ? post.publishedAt : new Date(post.publishedAt)
    };
  }

  private commitLocal(posts: BlogPost[]): void {
    this.helper.writeStorage(this.STORAGE_KEY, posts);
    this.postsSubject.next(posts);
  }
}
