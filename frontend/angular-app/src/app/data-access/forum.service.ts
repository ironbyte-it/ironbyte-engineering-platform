import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, map, of, tap, throwError } from 'rxjs';
import { ForumPost } from '../models/forum-post.model';
import { DataAccessHelper, normalizeHttpError } from './data-access.helper';

@Injectable({
  providedIn: 'root'
})
export class ForumService {
  private readonly STORAGE_KEY = 'portfolio_forum_posts';
  private postsSubject = new BehaviorSubject<ForumPost[] | null>(null);
  private loaded = false;

  constructor(
    private http: HttpClient,
    private helper: DataAccessHelper
  ) {}

  getPosts(): Observable<ForumPost[]> {
    this.ensureLoaded();
    return this.postsSubject.asObservable().pipe(
      filter((posts): posts is ForumPost[] => posts !== null),
      map(posts => [...posts].sort((a, b) => b.createdAt.getTime() - a.createdAt.getTime()))
    );
  }

  createPost(post: Omit<ForumPost, 'id' | 'createdAt' | 'upvotes' | 'replies'>): Observable<ForumPost> {
    const newPost: ForumPost = {
      id: Date.now(),
      authorName: post.authorName.trim(),
      title: post.title.trim(),
      content: post.content.trim(),
      createdAt: new Date(),
      upvotes: 0,
      replies: 0
    };

    const current = this.postsSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http.post<ForumPost>(this.helper.apiUrl('community', '/posts'), newPost).pipe(
        map(p => this.normalizePost(p)),
        tap(created => this.commitLocal([created, ...current])),
        catchError(err => throwError(() => normalizeHttpError(err)))
      );
    }

    this.commitLocal([newPost, ...current]);
    return of(newPost);
  }

  upvotePost(id: number): Observable<void> {
    const current = this.postsSubject.value ?? [];
    const updated = current.map(p => (p.id === id ? { ...p, upvotes: p.upvotes + 1 } : p));

    if (this.helper.useApi) {
      return this.http.post<void>(this.helper.apiUrl('community', `/posts/${id}/upvote`), {}).pipe(
        tap(() => this.commitLocal(updated)),
        catchError(err => throwError(() => normalizeHttpError(err)))
      );
    }

    this.commitLocal(updated);
    return of(undefined);
  }

  private ensureLoaded(): void {
    if (this.loaded) return;
    this.loaded = true;
    this.helper
      .loadWithFallback<ForumPost[]>('community', '/posts', './data/forum.json', this.STORAGE_KEY)
      .pipe(map(posts => posts.map(p => this.normalizePost(p))))
      .subscribe({
        next: data => this.postsSubject.next(data),
        error: () => {
          this.loaded = false;
        }
      });
  }

  private normalizePost(post: ForumPost): ForumPost {
    return {
      ...post,
      createdAt: post.createdAt instanceof Date ? post.createdAt : new Date(post.createdAt)
    };
  }

  private commitLocal(posts: ForumPost[]): void {
    if (!this.helper.useApi) {
      this.helper.writeStorage(this.STORAGE_KEY, posts);
    }
    this.postsSubject.next(posts);
  }
}
