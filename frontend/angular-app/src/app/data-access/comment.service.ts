import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, map, of, tap, throwError } from 'rxjs';
import { Comment } from '../models/comment.model';
import { DataAccessHelper, normalizeHttpError } from './data-access.helper';

@Injectable({
  providedIn: 'root'
})
export class CommentService {
  private readonly STORAGE_KEY = 'portfolio_comments';
  private commentsSubject = new BehaviorSubject<Comment[] | null>(null);
  private loaded = false;

  constructor(
    private http: HttpClient,
    private helper: DataAccessHelper
  ) {}

  getCommentsByPostId(postId: number): Observable<Comment[]> {
    this.ensureLoaded(postId);
    return this.commentsSubject.asObservable().pipe(
      filter((comments): comments is Comment[] => comments !== null),
      map(comments =>
        comments
          .filter(c => c.postId === postId)
          .sort((a, b) => b.createdAt.getTime() - a.createdAt.getTime())
      )
    );
  }

  addComment(comment: Comment): Observable<Comment> {
    const normalized = this.normalizeComment(comment);
    const current = this.commentsSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http
        .post<Comment>(this.helper.apiUrl('blog', `/posts/${normalized.postId}/comments`), normalized)
        .pipe(
          map(c => this.normalizeComment(c)),
          tap(created => this.commitLocal([...current, created])),
          catchError(err => throwError(() => normalizeHttpError(err)))
        );
    }
    this.commitLocal([...current, normalized]);
    return of(normalized);
  }

  private ensureLoaded(postId: number): void {
    const localComments = () =>
      (this.helper.readStorage<Comment[]>(this.STORAGE_KEY) ?? []).map(c =>
        this.normalizeComment(c)
      );

    if (this.helper.useApi) {
      this.http
        .get<Comment[]>(this.helper.apiUrl('blog', `/posts/${postId}/comments`))
        .pipe(
          map(items => items.map(c => this.normalizeComment(c))),
          catchError(err => {
            if (this.helper.allowLocalFallback) {
              return of(localComments());
            }
            return throwError(() => normalizeHttpError(err));
          })
        )
        .subscribe({
          next: data => {
            const existingOther = (this.commentsSubject.value ?? []).filter(c => c.postId !== postId);
            this.commentsSubject.next([...existingOther, ...data]);
          },
          error: () => {
            this.commentsSubject.next([]);
          }
        });
      return;
    }

    if (this.loaded) return;
    this.loaded = true;
    this.commentsSubject.next(localComments());
  }

  private normalizeComment(comment: Comment): Comment {
    return {
      ...comment,
      createdAt: comment.createdAt instanceof Date ? comment.createdAt : new Date(comment.createdAt)
    };
  }

  private commitLocal(comments: Comment[]): void {
    if (!this.helper.useApi) {
      this.helper.writeStorage(this.STORAGE_KEY, comments);
    }
    this.commentsSubject.next(comments);
  }
}
