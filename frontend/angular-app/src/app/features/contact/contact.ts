import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { ProfileService } from '../../data-access/profile.service';
import { ContactService } from '../../data-access/contact.service';
import { Profile } from '../../models/profile.model';
import { Translatable } from '../../models/translatable.model';

@Component({
  selector: 'app-contact',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, TranslatePipe],
  templateUrl: './contact.html',
  styleUrl: './contact.scss'
})
export class ContactComponent implements OnInit {
  profile?: Profile;
  contactForm: FormGroup;
  isSubmitting = false;
  isSuccess = false;
  errorKey = '';

  constructor(
    private fb: FormBuilder,
    private profileService: ProfileService,
    private contactService: ContactService,
    public translate: TranslateService
  ) {
    this.contactForm = this.fb.group({
      name: ['', Validators.required],
      email: ['', [Validators.required, Validators.email]],
      subject: ['', Validators.required],
      message: ['', [Validators.required, Validators.minLength(10)]]
    });
  }

  ngOnInit() {
    this.profileService.getProfile().subscribe(data => this.profile = data);
  }

  // --- FONCTION DE TRADUCTION (Manquante précédemment) ---
  getTranslated(text: Translatable | undefined): string {
    if (!text) return '';
    if (typeof text === 'string') return text;
    const lang = this.translate.currentLang() || 'en';
    return text[lang as 'en' | 'fr'] || text['en'];
  }
  // --------------------------------------------------------

  onSubmit() {
    if (this.contactForm.invalid || this.isSubmitting) return;

    this.errorKey = '';
    this.isSuccess = false;
    this.isSubmitting = true;

    this.contactService.sendMessage(this.contactForm.value).subscribe({
      next: success => {
        this.isSubmitting = false;
        if (success) {
          this.isSuccess = true;
          this.contactForm.reset();
          setTimeout(() => (this.isSuccess = false), 5000);
        }
      },
      error: err => {
        this.isSubmitting = false;
        this.isSuccess = false;
        this.errorKey = err?.messageKey || 'API.ERRORS.SERVER_ERROR';
      }
    });
  }
}