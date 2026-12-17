import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, map, of, tap } from 'rxjs';
import { ContactMessage } from '../models/contact-message.model';
import { DataAccessHelper } from './data-access.helper';

@Injectable({ providedIn: 'root' })
export class ContactService {
  private readonly STORAGE_KEY = 'portfolio_messages';
  private messagesSubject = new BehaviorSubject<ContactMessage[] | null>(null);
  private loaded = false;

  constructor(
    private http: HttpClient,
    private helper: DataAccessHelper
  ) {}

  getMessages(): Observable<ContactMessage[]> {
    this.ensureLoaded();
    return this.messagesSubject.asObservable().pipe(
      filter((messages): messages is ContactMessage[] => messages !== null)
    );
  }

  sendMessage(message: Partial<ContactMessage>): Observable<boolean> {
    this.ensureLoaded();
    const newMessage: ContactMessage = {
      id: Date.now(),
      name: message.name || '',
      email: message.email || '',
      subject: message.subject || '',
      message: message.message || '',
      sentAt: new Date(),
      isRead: false
    };

    if (this.helper.useApi) {
      return this.http.post<ContactMessage>(this.helper.apiUrl('contact', '/messages'), newMessage).pipe(
        tap(saved => {
          const current = this.messagesSubject.value ?? [];
          this.commitLocal([...current, this.normalizeMessage(saved)]);
        }),
        map(() => true),
        catchError(() => {
          const current = this.messagesSubject.value ?? [];
          this.commitLocal([...current, newMessage]);
          return of(true);
        })
      );
    }

    const current = this.messagesSubject.value ?? [];
    this.commitLocal([...current, newMessage]);
    return of(true);
  }

  markAsRead(id: number): void {
    const current = this.messagesSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .patch<void>(this.helper.apiUrl('contact', `/messages/${id}/read`), {})
        .pipe(catchError(() => of(undefined)))
        .subscribe(() =>
          this.commitLocal(current.map(m => (m.id === id ? { ...m, isRead: true } : m)))
        );
      return;
    }
    this.commitLocal(current.map(m => (m.id === id ? { ...m, isRead: true } : m)));
  }

  deleteMessage(id: number): void {
    const current = this.messagesSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .delete<void>(this.helper.apiUrl('contact', `/messages/${id}`))
        .pipe(catchError(() => of(undefined)))
        .subscribe(() => this.commitLocal(current.filter(m => m.id !== id)));
      return;
    }
    this.commitLocal(current.filter(m => m.id !== id));
  }

  private ensureLoaded(): void {
    if (this.loaded) return;
    this.loaded = true;

    const localMessages = () =>
      (this.helper.readStorage<ContactMessage[]>(this.STORAGE_KEY) ?? []).map(m =>
        this.normalizeMessage(m)
      );

    if (this.helper.useApi) {
      this.http
        .get<ContactMessage[]>(this.helper.apiUrl('contact', '/messages'))
        .pipe(
          map(items => items.map(m => this.normalizeMessage(m))),
          catchError(() => of(localMessages()))
        )
        .subscribe(data => this.messagesSubject.next(data));
      return;
    }

    this.messagesSubject.next(localMessages());
  }

  private normalizeMessage(msg: ContactMessage): ContactMessage {
    return {
      ...msg,
      sentAt: msg.sentAt instanceof Date ? msg.sentAt : new Date(msg.sentAt)
    };
  }

  private commitLocal(messages: ContactMessage[]): void {
    this.helper.writeStorage(this.STORAGE_KEY, messages);
    this.messagesSubject.next(messages);
  }
}
