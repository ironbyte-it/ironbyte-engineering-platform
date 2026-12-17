import { Component, OnInit } from '@angular/core';
import { RouterOutlet, Router, NavigationEnd } from '@angular/router';
import { Header } from './layout/header/header';
import { Footer } from './layout/footer/footer';
import { ParticlesBgComponent } from './shared/particles-bg/particles-bg'; // <-- Import réintégré
import { CommonModule } from '@angular/common';
import { filter } from 'rxjs/operators';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [RouterOutlet, Header, Footer, ParticlesBgComponent, CommonModule], // <-- Import réintégré
  templateUrl: './app.html',
  styleUrl: './app.scss'
})
export class App implements OnInit {
  isAdminRoute = false;

  constructor(private router: Router) {}

  ngOnInit() {
    this.router.events.pipe(
      filter(event => event instanceof NavigationEnd)
    ).subscribe((event: any) => {
      // On vérifie si l'URL commence par /admin
      this.isAdminRoute = event.urlAfterRedirects.startsWith('/admin');
    });
  }
}