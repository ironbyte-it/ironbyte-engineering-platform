import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { ProfileService } from '../../../data-access/profile.service';
import { ValueService } from '../../../data-access/value.service';
import { Profile } from '../../../models/profile.model';
import { ValueCard } from '../../../models/value-card.model';

@Component({
  selector: 'app-admin-home',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, TranslatePipe],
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

  constructor(
    private profileService: ProfileService,
    private valueService: ValueService,
    private fb: FormBuilder,
    private sanitizer: DomSanitizer,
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
    if (this.profileForm.invalid) return;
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
    this.profileService.updateProfile(updatedProfile);
    alert(this.translate.instant('ADMIN_HOME.PROFILE_UPDATED'));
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
    this.iconPreview = card.svgIcon;
  }

  deleteValue(id: number) {
    if (confirm(this.translate.instant('ADMIN_HOME.CONFIRM_DELETE_CARD'))) {
      this.valueService.deleteValue(id);
    }
  }

  saveValue() {
    if (this.valueForm.invalid) return;
    const form = this.valueForm.value;
    const tagsArray = form.tags.split(',').map((t: string) => t.trim());

    const cardData: ValueCard = {
      id: this.isEditingValue && this.editingValueId ? this.editingValueId : Date.now(),
      title: { en: form.titleEn, fr: form.titleFr },
      description: { en: form.descriptionEn, fr: form.descriptionFr },
      svgIcon: form.svgIcon,
      tags: tagsArray
    };

    if (this.isEditingValue) {
      this.valueService.updateValue(cardData);
    } else {
      this.valueService.addValue(cardData);
    }
    this.resetValueForm();
  }

  resetValueForm() {
    this.valueForm.reset();
    this.isEditingValue = false;
    this.editingValueId = null;
    this.showValueForm = false;
    this.iconPreview = null;
  }

  // --- GESTION SVG ---
  onSvgFileSelected(event: any) {
    const file = event.target.files[0];
    if (file && file.type === 'image/svg+xml') {
      const reader = new FileReader();
      reader.onload = () => {
        const svgContent = this.cleanSvg(reader.result as string);
        this.iconPreview = svgContent;
        this.valueForm.patchValue({ svgIcon: svgContent });
      };
      reader.readAsText(file);
    } else {
      alert(this.translate.instant('ADMIN_HOME.INVALID_SVG'));
    }
  }

  onSvgCodeChange(event: any) {
    const rawSvg = event.target.value;
    const cleanedSvg = this.cleanSvg(rawSvg);
    this.iconPreview = cleanedSvg;
    this.valueForm.patchValue({ svgIcon: cleanedSvg }, { emitEvent: false });
  }

  // --- FONCTION POUR NETTOYER LE SVG (Supprime width/height en dur) ---
  cleanSvg(svgString: string): string {
    if (!svgString) return '';
    // On remplace la balise <svg ...> pour forcer width/height à 100% et garder le viewBox
    return svgString.replace(/<svg([^>]*)>/, (match, attributes) => {
      const newAttributes = attributes
        .replace(/width="[^"]*"/g, '')
        .replace(/height="[^"]*"/g, '')
        .replace(/style="[^"]*"/g, ''); // Supprime aussi les styles inline
      return `<svg ${newAttributes} width="100%" height="100%" preserveAspectRatio="xMidYMid meet">`;
    });
  }

  // --- UTILITAIRES ---
  getTranslatedText(text: any): string {
    if (!text) return '';
    if (typeof text === 'string') return text;
    const lang = this.translate.currentLang() || 'en';
    return text[lang] || text.en || text.fr || '';
  }

  getSafeHtml(svg: string): SafeHtml {
    return this.sanitizer.bypassSecurityTrustHtml(svg);
  }
}