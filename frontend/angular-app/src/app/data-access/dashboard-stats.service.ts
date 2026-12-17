import { Injectable } from '@angular/core';
import { Observable, combineLatest, map } from 'rxjs';
import { ContactService } from './contact.service';
import { ProjectService } from './project.service';
import { BlogService } from './blog.service';

export interface DashboardStats {
  totalProjects: number;
  totalPosts: number;
  unreadMessages: number;
  totalMessages: number;
}

@Injectable({
  providedIn: 'root'
})
export class DashboardStatsService {
  constructor(
    private contactService: ContactService,
    private projectService: ProjectService,
    private blogService: BlogService
  ) {}

  getStats(): Observable<DashboardStats> {
    return combineLatest({
      messages: this.contactService.getMessages(),
      projects: this.projectService.getProjects(),
      posts: this.blogService.getPosts()
    }).pipe(
      map(data => ({
        totalProjects: data.projects.length,
        totalPosts: data.posts.length,
        unreadMessages: data.messages.filter(m => !m.isRead).length,
        totalMessages: data.messages.length
      }))
    );
  }
}
