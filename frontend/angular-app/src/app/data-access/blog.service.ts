import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, map, of, tap, throwError } from 'rxjs';
import { BlogPost } from '../models/blog-post.model';
import { DataAccessHelper, normalizeHttpError } from './data-access.helper';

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

  addPost(post: BlogPost): Observable<BlogPost> {
    const normalized = this.normalizePost(post);
    const current = this.postsSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http.post<BlogPost>(this.helper.apiUrl('blog', '/posts'), normalized).pipe(
        map(p => this.normalizePost(p)),
        tap(created => this.commitLocal([...current, created])),
        catchError(err => throwError(() => normalizeHttpError(err)))
      );
    }
    this.commitLocal([...current, normalized]);
    return of(normalized);
  }

  updatePost(updatedPost: BlogPost): Observable<BlogPost> {
    const normalized = this.normalizePost(updatedPost);
    const current = this.postsSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http
        .put<BlogPost>(this.helper.apiUrl('blog', `/posts/${normalized.id}`), normalized)
        .pipe(
          map(p => this.normalizePost(p)),
          tap(saved => this.commitLocal(current.map(p => (p.id === saved.id ? saved : p)))),
          catchError(err => throwError(() => normalizeHttpError(err)))
        );
    }
    this.commitLocal(current.map(p => (p.id === normalized.id ? normalized : p)));
    return of(normalized);
  }

  deletePost(id: number): Observable<void> {
    const current = this.postsSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http.delete<void>(this.helper.apiUrl('blog', `/posts/${id}`)).pipe(
        tap(() => this.commitLocal(current.filter(p => p.id !== id))),
        catchError(err => throwError(() => normalizeHttpError(err)))
      );
    }
    this.commitLocal(current.filter(p => p.id !== id));
    return of(undefined);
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
    if (!this.helper.useApi) {
      this.helper.writeStorage(this.STORAGE_KEY, posts);
    }
    this.postsSubject.next(posts);
  }
}
