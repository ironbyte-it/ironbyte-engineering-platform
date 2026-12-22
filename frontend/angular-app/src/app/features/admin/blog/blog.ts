import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { BlogService } from '../../../data-access/blog.service';
import { BlogPost } from '../../../models/blog-post.model';
import { ImageValidationError, readImageAsDataUrl, validateImageFile } from '../../../core/utils/image-upload';

@Component({
  selector: 'app-admin-blog',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, TranslatePipe],
  templateUrl: './blog.html',
  styleUrl: './blog.scss'
})
export class AdminBlogComponent implements OnInit {
  posts: BlogPost[] = [];
  postForm: FormGroup;
  isEditing = false;
  editingId: number | null = null;
  showForm = false;
  imageError: ImageValidationError | null = null;
  imagePreview: string | null = null;

  constructor(
    private blogService: BlogService,
    private fb: FormBuilder,
    public translate: TranslateService
  ) {
    this.postForm = this.fb.group({
      title: ['', Validators.required],
      slug: ['', Validators.required],
      excerpt: ['', Validators.required],
      content: ['', Validators.required],
      tags: ['', Validators.required],
      readingTime: [5, [Validators.required, Validators.min(1)]],
      author: ['Othmane Chaikhi', Validators.required],
      coverImage: [null]
    });
  }

  ngOnInit() {
    this.loadPosts();
  }

  loadPosts() {
    this.blogService.getPosts().subscribe(data => {
      this.posts = data;
    });
  }

  toggleForm() {
    this.showForm = !this.showForm;
    if (!this.showForm) this.resetForm();
  }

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
      this.postForm.patchValue({ coverImage: dataUrl });
    } catch {
      this.imageError = 'type';
    }
  }

  removeImage() {
    this.imagePreview = null;
    this.postForm.patchValue({ coverImage: null });
  }

  editPost(post: BlogPost) {
    this.isEditing = true;
    this.editingId = post.id;
    this.showForm = true;
    
    this.postForm.patchValue({
      title: typeof post.title === 'string' ? post.title : post.title.en,
      slug: post.slug,
      excerpt: typeof post.excerpt === 'string' ? post.excerpt : post.excerpt.en,
      content: typeof post.content === 'string' ? post.content : post.content.en,
      tags: post.tags.join(', '),
      readingTime: post.readingTime,
      author: post.author,
      coverImage: post.coverImage
    });

    this.imagePreview = post.coverImage || null;
  }

  deletePost(id: number) {
    if (confirm(this.translate.instant('ADMIN_BLOG.CONFIRM_DELETE'))) {
      this.blogService.deletePost(id).subscribe({
        next: () => this.loadPosts(),
        error: () => {}
      });
    }
  }

  onSubmit() {
    if (this.postForm.invalid) return;

    const formValue = this.postForm.value;
    const tagsArray = formValue.tags.split(',').map((t: string) => t.trim());

    const postData: BlogPost = {
      id: this.isEditing && this.editingId ? this.editingId : Date.now(),
      slug: formValue.slug,
      title: { en: formValue.title, fr: formValue.title },
      excerpt: { en: formValue.excerpt, fr: formValue.excerpt },
      content: { en: formValue.content, fr: formValue.content },
      author: formValue.author,
      publishedAt: new Date(),
      readingTime: formValue.readingTime,
      tags: tagsArray,
      coverImage: formValue.coverImage
    };

    const op$ = this.isEditing
      ? this.blogService.updatePost(postData)
      : this.blogService.addPost(postData);

    op$.subscribe({
      next: () => {
        this.loadPosts();
        this.resetForm();
      },
      error: () => {}
    });
  }

  resetForm() {
    this.postForm.reset({ readingTime: 5, author: 'Othmane Chaikhi' });
    this.isEditing = false;
    this.editingId = null;
    this.showForm = false;
    this.imagePreview = null;
  }

  getTitleString(title: any): string {
    if (typeof title === 'string') return title;
    const lang = this.translate.currentLang() || 'en';
    return title?.[lang] || title?.en || title?.fr || '';
  }
}