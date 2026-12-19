import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, of, tap, throwError } from 'rxjs';
import { ValueCard } from '../models/value-card.model';
import { DataAccessHelper, normalizeHttpError } from './data-access.helper';

@Injectable({
  providedIn: 'root'
})
export class ValueService {
  private readonly STORAGE_KEY = 'portfolio_values';
  private valuesSubject = new BehaviorSubject<ValueCard[] | null>(null);
  private loaded = false;

  constructor(
    private http: HttpClient,
    private helper: DataAccessHelper
  ) {}

  getValues(): Observable<ValueCard[]> {
    this.ensureLoaded();
    return this.valuesSubject.asObservable().pipe(
      filter((cards): cards is ValueCard[] => cards !== null)
    );
  }

  addValue(card: ValueCard): Observable<ValueCard> {
    const current = this.valuesSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http.post<ValueCard>(this.helper.apiUrl('portfolio', '/values'), card).pipe(
        tap(created => this.commitLocal([...current, created])),
        catchError(err => throwError(() => normalizeHttpError(err)))
      );
    }
    this.commitLocal([...current, card]);
    return of(card);
  }

  updateValue(updatedCard: ValueCard): Observable<ValueCard> {
    const current = this.valuesSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http
        .put<ValueCard>(this.helper.apiUrl('portfolio', `/values/${updatedCard.id}`), updatedCard)
        .pipe(
          tap(saved => this.commitLocal(current.map(c => (c.id === saved.id ? saved : c)))),
          catchError(err => throwError(() => normalizeHttpError(err)))
        );
    }
    this.commitLocal(current.map(c => (c.id === updatedCard.id ? updatedCard : c)));
    return of(updatedCard);
  }

  deleteValue(id: number): Observable<void> {
    const current = this.valuesSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http.delete<void>(this.helper.apiUrl('portfolio', `/values/${id}`)).pipe(
        tap(() => this.commitLocal(current.filter(c => c.id !== id))),
        catchError(err => throwError(() => normalizeHttpError(err)))
      );
    }
    this.commitLocal(current.filter(c => c.id !== id));
    return of(undefined);
  }

  private ensureLoaded(): void {
    if (this.loaded) return;
    this.loaded = true;
    this.helper
      .loadWithFallback<ValueCard[]>('portfolio', '/values', './data/values.json', this.STORAGE_KEY)
      .subscribe({
        next: data => this.valuesSubject.next(data),
        error: () => {
          this.loaded = false;
        }
      });
  }

  private commitLocal(cards: ValueCard[]): void {
    if (!this.helper.useApi) {
      this.helper.writeStorage(this.STORAGE_KEY, cards);
    }
    this.valuesSubject.next(cards);
  }
}
