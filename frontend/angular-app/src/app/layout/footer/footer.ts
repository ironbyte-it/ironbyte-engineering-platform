import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { ProfileService } from '../../data-access/profile.service';
import { Profile } from '../../models/profile.model';

@Component({
  selector: 'app-footer',
  standalone: true,
  imports: [CommonModule, RouterLink],
  templateUrl: './footer.html',
  styleUrl: './footer.scss'
})
export class Footer {
  profile$: Observable<Profile>;
  currentYear = new Date().getFullYear();

  constructor(private profileService: ProfileService) {
    this.profile$ = this.profileService.getProfile();
  }
}