import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe } from '@ngx-translate/core';
import { ProfileService } from '../../../data-access/profile.service';
import { Profile } from '../../../models/profile.model';

@Component({
  selector: 'app-admin-profile',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, TranslatePipe],
  templateUrl: './profile.html',
  styleUrl: './profile.scss'
})
export class AdminProfileComponent implements OnInit {
  profileForm: FormGroup;
  isSuccess = false;

  constructor(
    private profileService: ProfileService,
    private fb: FormBuilder
  ) {
    this.profileForm = this.fb.group({
      firstName: ['', Validators.required],
      lastName: ['', Validators.required],
      email: ['', [Validators.required, Validators.email]],
      phone: ['', Validators.required],
      location: ['', Validators.required],
      github: [''],
      linkedin: ['']
    });
  }

  ngOnInit() {
    this.profileService.getProfile().subscribe(data => {
      this.profileForm.patchValue({
        firstName: data.firstName,
        lastName: data.lastName,
        email: data.email,
        phone: data.phone,
        location: data.location,
        github: data.github,
        linkedin: data.linkedin
      });
    });
  }

  saveProfile() {
    if (this.profileForm.invalid) return;

    this.profileService.getProfile().subscribe(currentProfile => {
      const updatedProfile: Profile = {
        ...currentProfile,
        ...this.profileForm.value
      };

      this.profileService.updateProfile(updatedProfile);
      
      // Remplacement de alert() par une bannière de succès
      this.isSuccess = true;
      setTimeout(() => this.isSuccess = false, 3000);
    });
  }
}