import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, of } from 'rxjs';
import { ValueCard } from '../models/value-card.model';
import { DataAccessHelper } from './data-access.helper';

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

  addValue(card: ValueCard): void {
    const current = this.valuesSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .post<ValueCard>(this.helper.apiUrl('portfolio', '/values'), card)
        .pipe(catchError(() => of(card)))
        .subscribe(created => this.commitLocal([...current, created]));
      return;
    }
    this.commitLocal([...current, card]);
  }

  updateValue(updatedCard: ValueCard): void {
    const current = this.valuesSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .put<ValueCard>(this.helper.apiUrl('portfolio', `/values/${updatedCard.id}`), updatedCard)
        .pipe(catchError(() => of(updatedCard)))
        .subscribe(saved =>
          this.commitLocal(current.map(c => (c.id === saved.id ? saved : c)))
        );
      return;
    }
    this.commitLocal(current.map(c => (c.id === updatedCard.id ? updatedCard : c)));
  }

  deleteValue(id: number): void {
    const current = this.valuesSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .delete<void>(this.helper.apiUrl('portfolio', `/values/${id}`))
        .pipe(catchError(() => of(undefined)))
        .subscribe(() => this.commitLocal(current.filter(c => c.id !== id)));
      return;
    }
    this.commitLocal(current.filter(c => c.id !== id));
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
    this.helper.writeStorage(this.STORAGE_KEY, cards);
    this.valuesSubject.next(cards);
  }
}
