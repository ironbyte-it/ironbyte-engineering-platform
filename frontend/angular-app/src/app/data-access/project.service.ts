import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, map, of, tap, throwError } from 'rxjs';
import { Project } from '../models/project.model';
import { DataAccessHelper, normalizeHttpError } from './data-access.helper';

@Injectable({
  providedIn: 'root'
})
export class ProjectService {
  private readonly STORAGE_KEY = 'portfolio_projects';
  private projectsSubject = new BehaviorSubject<Project[] | null>(null);
  private loaded = false;

  constructor(
    private http: HttpClient,
    private helper: DataAccessHelper
  ) {}

  getProjects(): Observable<Project[]> {
    this.ensureLoaded();
    return this.projectsSubject.asObservable().pipe(
      filter((projects): projects is Project[] => projects !== null)
    );
  }

  getProjectBySlug(slug: string): Observable<Project | undefined> {
    return this.getProjects().pipe(
      map(projects => projects.find(p => p.slug === slug))
    );
  }

  addProject(project: Project): Observable<Project> {
    const current = this.projectsSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http.post<Project>(this.helper.apiUrl('projects'), project).pipe(
        tap(created => this.commitLocal([...current, created])),
        catchError(err => throwError(() => normalizeHttpError(err)))
      );
    }
    this.commitLocal([...current, project]);
    return of(project);
  }

  updateProject(updatedProject: Project): Observable<Project> {
    const current = this.projectsSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http
        .put<Project>(this.helper.apiUrl('projects', `/${updatedProject.id}`), updatedProject)
        .pipe(
          tap(saved => this.commitLocal(current.map(p => (p.id === saved.id ? saved : p)))),
          catchError(err => throwError(() => normalizeHttpError(err)))
        );
    }
    this.commitLocal(current.map(p => (p.id === updatedProject.id ? updatedProject : p)));
    return of(updatedProject);
  }

  deleteProject(id: number): Observable<void> {
    const current = this.projectsSubject.value ?? [];
    if (this.helper.useApi) {
      return this.http.delete<void>(this.helper.apiUrl('projects', `/${id}`)).pipe(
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
      .loadWithFallback<Project[]>('projects', '', './data/projects.json', this.STORAGE_KEY)
      .subscribe({
        next: data => this.projectsSubject.next(data),
        error: () => {
          this.loaded = false;
        }
      });
  }

  private commitLocal(projects: Project[]): void {
    if (!this.helper.useApi) {
      this.helper.writeStorage(this.STORAGE_KEY, projects);
    }
    this.projectsSubject.next(projects);
  }
}
