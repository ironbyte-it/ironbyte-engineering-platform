import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { DashboardStatsService } from './dashboard-stats.service';

describe('DashboardStatsService', () => {
  let service: DashboardStatsService;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(DashboardStatsService);
  });

  it('should be created', () => {
    expect(service).toBeTruthy();
  });
});
