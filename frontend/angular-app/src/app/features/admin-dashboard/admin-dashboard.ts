import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { DashboardStatsService, DashboardStats } from '../../data-access/dashboard-stats.service';
import { TranslatePipe } from '@ngx-translate/core';

@Component({
  selector: 'app-admin-dashboard',
  standalone: true,
  imports: [CommonModule, RouterLink, TranslatePipe],
  templateUrl: './admin-dashboard.html',
  styleUrl: './admin-dashboard.scss'
})
export class AdminDashboardComponent implements OnInit {
  stats?: DashboardStats;
  isLoading = true;

  constructor(private statsService: DashboardStatsService) {}

  ngOnInit() {
    this.statsService.getStats().subscribe(data => {
      this.stats = data;
      this.isLoading = false;
    });
  }
}