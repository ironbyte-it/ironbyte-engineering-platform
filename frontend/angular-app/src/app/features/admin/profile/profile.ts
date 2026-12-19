import { ChangeDetectorRef, Component, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe } from '@ngx-translate/core';
import { Subject, take, takeUntil } from 'rxjs';
import { DataAccessHelper, DataSourceOrigin } from '../../../data-access/data-access.helper';
import { ProfileService } from '../../../data-access/profile.service';
import { Profile } from '../../../models/profile.model';

@Component({
  selector: 'app-admin-profile',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, TranslatePipe],
  templateUrl: './profile.html',
  styleUrl: './profile.scss'
})
export class AdminProfileComponent implements OnInit, OnDestroy {
  profileForm: FormGroup;
  isLoading = false;
  isSaving = false;
  isSuccess = false;
  errorKey = '';
  dataSource: DataSourceOrigin = 'mock';
  private destroy$ = new Subject<void>();

  constructor(
    private profileService: ProfileService,
    private helper: DataAccessHelper,
    private fb: FormBuilder,
    private cdr: ChangeDetectorRef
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
    this.helper.dataSource$.pipe(takeUntil(this.destroy$)).subscribe(origin => {
      this.dataSource = origin;
    });

    this.profileService.loading$.pipe(takeUntil(this.destroy$)).subscribe(loading => {
      this.isLoading = loading;
    });

    this.profileService.error$.pipe(takeUntil(this.destroy$)).subscribe(err => {
      if (err) {
        this.errorKey = err.messageKey;
      }
    });

    this.profileService
      .getProfile()
      .pipe(takeUntil(this.destroy$))
      .subscribe(data => {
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

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  saveProfile() {
    if (this.profileForm.invalid || this.isSaving) return;

    this.errorKey = '';
    this.isSuccess = false;
    this.isSaving = true;

    this.profileService
      .getProfile()
      .pipe(take(1))
      .subscribe({
        next: currentProfile => {
          const updatedProfile: Profile = {
            ...currentProfile,
            ...this.profileForm.value
          };

          this.profileService.updateProfile(updatedProfile).subscribe({
            next: () => {
              this.isSaving = false;
              this.isSuccess = true;
              this.cdr.markForCheck();
              setTimeout(() => {
                this.isSuccess = false;
                this.cdr.markForCheck();
              }, 3000);
            },
            error: err => {
              this.isSaving = false;
              this.isSuccess = false;
              this.errorKey = err?.messageKey || 'API.ERRORS.SERVER_ERROR';
              this.cdr.markForCheck();
            }
          });
        },
        error: err => {
          this.isSaving = false;
          this.errorKey = err?.messageKey || 'API.ERRORS.SERVER_ERROR';
          this.cdr.markForCheck();
        }
      });
  }
}
