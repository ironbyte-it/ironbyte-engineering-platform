import { Component, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { FormsModule, ReactiveFormsModule, FormBuilder, FormGroup, Validators } from '@angular/forms';
import { TranslatePipe } from '@ngx-translate/core';
import { Subject, takeUntil } from 'rxjs';
import { AuthService } from '../../data-access/auth.service';
import { ForumService } from '../../data-access/forum.service';
import { ForumPost } from '../../models/forum-post.model';

@Component({
  selector: 'app-community',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, FormsModule, RouterLink, TranslatePipe],
  templateUrl: './community.html',
  styleUrl: './community.scss'
})
export class CommunityComponent implements OnInit, OnDestroy {
  posts: ForumPost[] = [];
  filteredPosts: ForumPost[] = [];
  searchQuery = '';
  postForm: FormGroup;
  isLoggedIn = false;
  currentUsername = '';
  submitSuccess = false;
  errorKey = '';
  private destroy$ = new Subject<void>();

  constructor(
    private authService: AuthService,
    private forumService: ForumService,
    private fb: FormBuilder
  ) {
    this.postForm = this.fb.group({
      title: ['', [Validators.required, Validators.minLength(5), Validators.maxLength(140)]],
      content: ['', [Validators.required, Validators.minLength(10), Validators.maxLength(2000)]]
    });
  }

  ngOnInit(): void {
    this.authService.currentUser$
      .pipe(takeUntil(this.destroy$))
      .subscribe(user => {
        this.isLoggedIn = !!user;
        this.currentUsername = user ? user.username : '';
      });

    this.forumService
      .getPosts()
      .pipe(takeUntil(this.destroy$))
      .subscribe(posts => {
        this.posts = posts;
        this.applyFilter();
      });
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  applyFilter(): void {
    const query = this.searchQuery.trim().toLowerCase();
    if (!query) {
      this.filteredPosts = this.posts;
      return;
    }

    this.filteredPosts = this.posts.filter(
      post =>
        post.title.toLowerCase().includes(query) ||
        post.content.toLowerCase().includes(query) ||
        post.authorName.toLowerCase().includes(query)
    );
  }

  createPost(): void {
    if (!this.isLoggedIn) {
      return;
    }
    if (this.postForm.invalid) {
      this.postForm.markAllAsTouched();
      return;
    }

    const { title, content } = this.postForm.value;
    this.errorKey = '';
    this.forumService
      .createPost({
        authorName: this.currentUsername || 'Member',
        title,
        content
      })
      .subscribe({
        next: () => {
          this.postForm.reset();
          this.submitSuccess = true;
          setTimeout(() => (this.submitSuccess = false), 3000);
        },
        error: err => {
          this.errorKey = err?.messageKey || 'API.ERRORS.SERVER_ERROR';
        }
      });
  }

  upvote(postId: number): void {
    this.forumService.upvotePost(postId).subscribe({ error: () => {} });
  }
}
