import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { ProjectService } from '../../../data-access/project.service';
import { Project } from '../../../models/project.model';
import { ImageValidationError, readImageAsDataUrl, validateImageFile } from '../../../core/utils/image-upload';

@Component({
  selector: 'app-admin-projects',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, TranslatePipe],
  templateUrl: './projects.html',
  styleUrl: './projects.scss'
})
export class AdminProjectsComponent implements OnInit {
  projects: Project[] = [];
  projectForm: FormGroup;
  isEditing = false;
  editingId: number | null = null;
  showForm = false;
  imageError: ImageValidationError | null = null;
  imagePreview: string | null = null; // Variable pour l'aperçu

  constructor(
    private projectService: ProjectService,
    private fb: FormBuilder,
    public translate: TranslateService
  ) {
    this.projectForm = this.fb.group({
      title: ['', Validators.required],
      slug: ['', Validators.required],
      shortDescription: ['', Validators.required],
      description: ['', Validators.required],
      category: ['', Validators.required],
      technologies: ['', Validators.required],
      githubUrl: [''],
      demoUrl: [''],
      youtubeUrl: [''],
      featured: [false],
      imageUrl: [null] // Champ pour l'image
    });
  }

  ngOnInit() {
    this.loadProjects();
  }

  loadProjects() {
    this.projectService.getProjects().subscribe(data => {
      this.projects = data;
    });
  }

  toggleForm() {
    this.showForm = !this.showForm;
    if (!this.showForm) {
      this.resetForm();
    }
  }

  // --- GESTION DE L'IMAGE ---
  async onFileSelected(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;

    const error = validateImageFile(file);
    if (error) {
      this.imageError = error;
      input.value = '';
      return;
    }

    this.imageError = null;
    try {
      const dataUrl = await readImageAsDataUrl(file);
      this.imagePreview = dataUrl;
      this.projectForm.patchValue({ imageUrl: dataUrl });
    } catch {
      this.imageError = 'type';
    }
  }

  removeImage() {
    this.imagePreview = null;
    this.projectForm.patchValue({ imageUrl: null });
  }
  // ---------------------------

  editProject(project: Project) {
    this.isEditing = true;
    this.editingId = project.id;
    this.showForm = true;
    
    this.projectForm.patchValue({
      title: typeof project.title === 'string' ? project.title : project.title.en,
      slug: project.slug,
      shortDescription: typeof project.shortDescription === 'string' ? project.shortDescription : project.shortDescription.en,
      description: typeof project.description === 'string' ? project.description : project.description.en,
      category: project.category,
      technologies: project.technologies.join(', '),
      githubUrl: project.githubUrl,
      demoUrl: project.demoUrl,
      youtubeUrl: project.youtubeUrl,
      featured: project.featured,
      imageUrl: project.imageUrl
    });

    this.imagePreview = project.imageUrl || null;
  }

  deleteProject(id: number) {
    if (confirm(this.translate.instant('ADMIN_PROJECTS.CONFIRM_DELETE'))) {
      this.projectService.deleteProject(id).subscribe({
        next: () => this.loadProjects(),
        error: () => {}
      });
    }
  }

  onSubmit() {
    if (this.projectForm.invalid) return;

    const formValue = this.projectForm.value;
    const techArray = formValue.technologies.split(',').map((t: string) => t.trim());

    const projectData: Project = {
      id: this.isEditing && this.editingId ? this.editingId : Date.now(),
      slug: formValue.slug,
      title: { en: formValue.title, fr: formValue.title },
      shortDescription: { en: formValue.shortDescription, fr: formValue.shortDescription },
      description: { en: formValue.description, fr: formValue.description },
      category: formValue.category,
      technologies: techArray,
      featured: formValue.featured,
      githubUrl: formValue.githubUrl,
      demoUrl: formValue.demoUrl,
      youtubeUrl: formValue.youtubeUrl,
      imageUrl: formValue.imageUrl // On récupère l'image du formulaire
    };

    const op$ = this.isEditing
      ? this.projectService.updateProject(projectData)
      : this.projectService.addProject(projectData);

    op$.subscribe({
      next: () => {
        this.loadProjects();
        this.resetForm();
      },
      error: () => {}
    });
  }

  resetForm() {
    this.projectForm.reset({ featured: false });
    this.isEditing = false;
    this.editingId = null;
    this.showForm = false;
    this.imagePreview = null;
  }

  // Fonction utilitaire pour afficher le titre dans le tableau
  getTitleString(title: any): string {
    if (typeof title === 'string') return title;
    const lang = this.translate.currentLang() || 'en';
    return title?.[lang] || title?.en || title?.fr || '';
  }
}