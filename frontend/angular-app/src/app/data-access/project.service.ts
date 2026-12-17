import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, filter, map, of } from 'rxjs';
import { Project } from '../models/project.model';
import { DataAccessHelper } from './data-access.helper';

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

  addProject(project: Project): void {
    const current = this.projectsSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .post<Project>(this.helper.apiUrl('projects'), project)
        .pipe(catchError(() => of(project)))
        .subscribe(created => this.commitLocal([...current, created]));
      return;
    }
    this.commitLocal([...current, project]);
  }

  updateProject(updatedProject: Project): void {
    const current = this.projectsSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .put<Project>(this.helper.apiUrl('projects', `/${updatedProject.id}`), updatedProject)
        .pipe(catchError(() => of(updatedProject)))
        .subscribe(saved =>
          this.commitLocal(current.map(p => (p.id === saved.id ? saved : p)))
        );
      return;
    }
    this.commitLocal(current.map(p => (p.id === updatedProject.id ? updatedProject : p)));
  }

  deleteProject(id: number): void {
    const current = this.projectsSubject.value ?? [];
    if (this.helper.useApi) {
      this.http
        .delete<void>(this.helper.apiUrl('projects', `/${id}`))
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
      .loadWithFallback<Project[]>('projects', '', './data/projects.json', this.STORAGE_KEY)
      .subscribe({
        next: data => this.projectsSubject.next(data),
        error: () => {
          this.loaded = false;
        }
      });
  }

  private commitLocal(projects: Project[]): void {
    this.helper.writeStorage(this.STORAGE_KEY, projects);
    this.projectsSubject.next(projects);
  }
}
