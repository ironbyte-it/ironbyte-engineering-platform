import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { ProfileService } from '../../../data-access/profile.service';
import { ValueService } from '../../../data-access/value.service';
import { Profile } from '../../../models/profile.model';
import { ValueCard } from '../../../models/value-card.model';
import { isSafeSvg, sanitizeSvgMarkup } from '../../../core/utils/svg-security';
import { SafeSvgIconComponent } from '../../../shared/components/safe-svg-icon/safe-svg-icon';

@Component({
  selector: 'app-admin-home',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, TranslatePipe, SafeSvgIconComponent],
  templateUrl: './home.html',
  styleUrl: './home.scss'
})
export class AdminHomeComponent implements OnInit {
  profileForm: FormGroup;
  valueForm: FormGroup;
  currentProfile?: Profile;

  valueCards: ValueCard[] = [];
  isEditingValue = false;
  editingValueId: number | null = null;
  showValueForm = false;
  iconPreview: string | null = null;
  isSaving = false;
  statusMessageKey = '';
  errorKey = '';

  constructor(
    private profileService: ProfileService,
    private valueService: ValueService,
    private fb: FormBuilder,
    public translate: TranslateService
  ) {
    this.profileForm = this.fb.group({
      firstName: ['', Validators.required],
      lastName: ['', Validators.required],
      titleEn: ['', Validators.required],
      titleFr: ['', Validators.required],
      descriptionEn: ['', Validators.required],
      descriptionFr: ['', Validators.required]
    });

    this.valueForm = this.fb.group({
      titleEn: ['', Validators.required],
      titleFr: ['', Validators.required],
      descriptionEn: ['', Validators.required],
      descriptionFr: ['', Validators.required],
      svgIcon: ['', Validators.required],
      tags: ['', Validators.required]
    });
  }

  ngOnInit() {
    this.profileService.getProfile().subscribe(data => {
      this.currentProfile = data;
      this.profileForm.patchValue({
        firstName: data.firstName,
        lastName: data.lastName,
        titleEn: typeof data.title === 'string' ? data.title : data.title.en,
        titleFr: typeof data.title === 'string' ? data.title : data.title.fr,
        descriptionEn: typeof data.description === 'string' ? data.description : data.description.en,
        descriptionFr: typeof data.description === 'string' ? data.description : data.description.fr
      });
    });

    this.valueService.getValues().subscribe(data => {
      this.valueCards = data;
    });
  }

  saveProfile() {
    if (this.profileForm.invalid || this.isSaving) return;
    this.errorKey = '';
    this.statusMessageKey = '';
    this.isSaving = true;

    const form = this.profileForm.value;
    const updatedProfile: Profile = {
      ...(this.currentProfile ?? {
        techStack: [],
        email: '',
        phone: '',
        location: '',
        linkedin: '',
        github: ''
      }),
      firstName: form.firstName,
      lastName: form.lastName,
      title: { en: form.titleEn, fr: form.titleFr },
      description: { en: form.descriptionEn, fr: form.descriptionFr }
    };

    this.profileService.updateProfile(updatedProfile).subscribe({
      next: () => {
        this.isSaving = false;
        this.statusMessageKey = 'ADMIN_HOME.PROFILE_UPDATED';
        setTimeout(() => (this.statusMessageKey = ''), 3000);
      },
      error: err => {
        this.isSaving = false;
        this.errorKey = err?.messageKey || 'API.ERRORS.SERVER_ERROR';
      }
    });
  }

  // --- GESTION DES CARTES ---
  toggleValueForm() {
    this.showValueForm = !this.showValueForm;
    if (!this.showValueForm) this.resetValueForm();
  }

  editValue(card: ValueCard) {
    this.isEditingValue = true;
    this.editingValueId = card.id;
    this.showValueForm = true;
    this.valueForm.patchValue({
      titleEn: typeof card.title === 'string' ? card.title : card.title.en,
      titleFr: typeof card.title === 'string' ? card.title : card.title.fr,
      descriptionEn: typeof card.description === 'string' ? card.description : card.description.en,
      descriptionFr: typeof card.description === 'string' ? card.description : card.description.fr,
      svgIcon: card.svgIcon,
      tags: card.tags.join(', ')
    });
    this.iconPreview = sanitizeSvgMarkup(card.svgIcon);
  }

  deleteValue(id: number) {
    if (confirm(this.translate.instant('ADMIN_HOME.CONFIRM_DELETE_CARD'))) {
      this.errorKey = '';
      this.valueService.deleteValue(id).subscribe({
        error: err => {
          this.errorKey = err?.messageKey || 'API.ERRORS.SERVER_ERROR';
        }
      });
    }
  }

  saveValue() {
    if (this.valueForm.invalid || this.isSaving) return;
    this.errorKey = '';
    const form = this.valueForm.value;
    const safeSvg = sanitizeSvgMarkup(form.svgIcon);
    if (!safeSvg) {
      this.errorKey = 'ADMIN_HOME.INVALID_SVG';
      return;
    }

    const tagsArray = form.tags.split(',').map((t: string) => t.trim());
    const cardData: ValueCard = {
      id: this.isEditingValue && this.editingValueId ? this.editingValueId : Date.now(),
      title: { en: form.titleEn, fr: form.titleFr },
      description: { en: form.descriptionEn, fr: form.descriptionFr },
      svgIcon: safeSvg,
      tags: tagsArray
    };

    this.isSaving = true;
    const op$ = this.isEditingValue
      ? this.valueService.updateValue(cardData)
      : this.valueService.addValue(cardData);

    op$.subscribe({
      next: () => {
        this.isSaving = false;
        this.resetValueForm();
      },
      error: err => {
        this.isSaving = false;
        this.errorKey = err?.messageKey || 'API.ERRORS.SERVER_ERROR';
      }
    });
  }

  resetValueForm() {
    this.valueForm.reset();
    this.isEditingValue = false;
    this.editingValueId = null;
    this.showValueForm = false;
    this.iconPreview = null;
  }

  // --- GESTION SVG SÉCURISÉE ---
  onSvgFileSelected(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (file && file.type === 'image/svg+xml') {
      const reader = new FileReader();
      reader.onload = () => {
        const sanitized = this.cleanSvg(reader.result as string);
        if (!sanitized) {
          this.errorKey = 'ADMIN_HOME.INVALID_SVG';
          this.iconPreview = null;
          return;
        }
        this.errorKey = '';
        this.iconPreview = sanitized;
        this.valueForm.patchValue({ svgIcon: sanitized });
      };
      reader.readAsText(file);
    } else {
      this.errorKey = 'ADMIN_HOME.INVALID_SVG';
    }
  }

  onSvgCodeChange(event: Event) {
    const rawSvg = (event.target as HTMLTextAreaElement).value;
    const cleanedSvg = this.cleanSvg(rawSvg);
    this.iconPreview = cleanedSvg;
    if (cleanedSvg) {
      this.errorKey = '';
      this.valueForm.patchValue({ svgIcon: cleanedSvg }, { emitEvent: false });
    } else if (rawSvg.trim()) {
      this.errorKey = 'ADMIN_HOME.INVALID_SVG';
    }
  }

  cleanSvg(svgString: string): string | null {
    if (!isSafeSvg(svgString)) {
      return null;
    }
    return sanitizeSvgMarkup(svgString);
  }

  // --- UTILITAIRES ---
  getTranslatedText(text: unknown): string {
    if (!text) return '';
    if (typeof text === 'string') return text;
    const record = text as Record<string, string>;
    const lang = this.translate.currentLang() || 'en';
    return record[lang] || record['en'] || record['fr'] || '';
  }
}
