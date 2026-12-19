import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';
import { AuthService } from '../../data-access/auth.service';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, RouterLink, TranslatePipe],
  templateUrl: './login.html',
  styleUrl: './login.scss'
})
export class LoginComponent {
  loginForm: FormGroup;
  errorKey = '';
  showPassword = false;
  isSubmitting = false;

  constructor(
    private fb: FormBuilder,
    public authService: AuthService,
    private router: Router
  ) {
    if (this.authService.isAuthenticated()) {
      const user = this.authService.getCurrentUser();
      this.router.navigate([user?.role === 'admin' ? '/admin/dashboard' : '/']);
    }

    this.loginForm = this.fb.group({
      email: ['', [Validators.required, Validators.email]],
      password: ['', Validators.required]
    });
  }

  togglePassword() {
    this.showPassword = !this.showPassword;
  }

  onSubmit() {
    this.errorKey = '';
    if (this.loginForm.invalid || this.isSubmitting) {
      this.loginForm.markAllAsTouched();
      return;
    }

    this.isSubmitting = true;
    const { email, password } = this.loginForm.value;
    this.authService.login(email, password).subscribe({
      next: result => {
        this.isSubmitting = false;
        if (result.success && result.user) {
          this.router.navigate([result.user.role === 'admin' ? '/admin/dashboard' : '/']);
        } else {
          this.errorKey = result.errorKey || 'AUTH.ERRORS.INVALID_CREDENTIALS';
        }
      },
      error: () => {
        this.isSubmitting = false;
        this.errorKey = 'AUTH.ERRORS.SERVICE_UNAVAILABLE';
      }
    });
  }
}
