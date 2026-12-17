import { Routes } from '@angular/router';
import { AdminGuard } from './core/guards/admin-guard';

export const routes: Routes = [
  // --- PUBLIC ROUTES ---
  {
    path: '',
    loadComponent: () => import('./features/home/home').then(m => m.HomeComponent)
  },
  {
    path: 'about',
    loadComponent: () => import('./features/about/about').then(m => m.AboutComponent)
  },
  {
    path: 'skills',
    loadComponent: () => import('./features/skills/skills').then(m => m.SkillsComponent)
  },
  {
    path: 'projects',
    loadComponent: () => import('./features/projects/projects').then(m => m.ProjectsComponent)
  },
  {
    path: 'projects/:slug',
    loadComponent: () =>
      import('./features/project-details/project-details').then(m => m.ProjectDetailsComponent)
  },
  {
    path: 'blog',
    loadComponent: () => import('./features/blog/blog').then(m => m.BlogComponent)
  },
  {
    path: 'blog/:slug',
    loadComponent: () =>
      import('./features/blog-details/blog-details').then(m => m.BlogDetailsComponent)
  },
  {
    path: 'community',
    loadComponent: () => import('./features/community/community').then(m => m.CommunityComponent)
  },
  {
    path: 'contact',
    loadComponent: () => import('./features/contact/contact').then(m => m.ContactComponent)
  },
  {
    path: 'login',
    loadComponent: () => import('./features/login/login').then(m => m.LoginComponent)
  },
  {
    path: 'register',
    loadComponent: () => import('./features/register/register').then(m => m.RegisterComponent)
  },

  // --- ADMIN ROUTES ---
  {
    path: 'admin',
    loadComponent: () =>
      import('./features/admin/layout/admin-layout').then(m => m.AdminLayoutComponent),
    canActivate: [AdminGuard],
    children: [
      { path: '', redirectTo: 'dashboard', pathMatch: 'full' },
      {
        path: 'dashboard',
        loadComponent: () =>
          import('./features/admin-dashboard/admin-dashboard').then(m => m.AdminDashboardComponent)
      },
      {
        path: 'messages',
        loadComponent: () =>
          import('./features/admin/messages/messages').then(m => m.MessagesComponent)
      },
      {
        path: 'projects',
        loadComponent: () =>
          import('./features/admin/projects/projects').then(m => m.AdminProjectsComponent)
      },
      {
        path: 'blog',
        loadComponent: () => import('./features/admin/blog/blog').then(m => m.AdminBlogComponent)
      },
      {
        path: 'home',
        loadComponent: () => import('./features/admin/home/home').then(m => m.AdminHomeComponent)
      },
      {
        path: 'profile',
        loadComponent: () =>
          import('./features/admin/profile/profile').then(m => m.AdminProfileComponent)
      }
    ]
  },

  // --- 404 ---
  {
    path: '**',
    loadComponent: () => import('./features/not-found/not-found').then(m => m.NotFoundComponent)
  }
];
