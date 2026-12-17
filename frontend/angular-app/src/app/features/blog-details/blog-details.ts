import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { BlogService } from '../../data-access/blog.service';
import { AuthService } from '../../data-access/auth.service';
import { CommentService } from '../../data-access/comment.service'; // <-- Import ajouté
import { BlogPost } from '../../models/blog-post.model';
import { Comment } from '../../models/comment.model';
import { Translatable } from '../../models/translatable.model';

@Component({
  selector: 'app-blog-details',
  standalone: true,
  imports: [CommonModule, RouterLink, TranslatePipe, ReactiveFormsModule],
  templateUrl: './blog-details.html',
  styleUrl: './blog-details.scss'
})
export class BlogDetailsComponent implements OnInit {
  post?: BlogPost;
  comments: Comment[] = [];
  commentForm: FormGroup;
  isLoggedIn = false;
  currentUsername = '';

  constructor(
    private route: ActivatedRoute,
    private blogService: BlogService,
    private authService: AuthService,
    private commentService: CommentService, // <-- Injection ajoutée
    private fb: FormBuilder,
    public translate: TranslateService
  ) {
    this.commentForm = this.fb.group({
      content: ['', Validators.required]
    });
  }

  ngOnInit() {
    // Récupération de l'article et de ses commentaires
    this.route.paramMap.subscribe(params => {
      const slug = params.get('slug');
      if (slug) {
        this.blogService.getPostBySlug(slug).subscribe(data => {
          this.post = data;
          if (this.post) {
            this.loadComments(this.post.id); // <-- Charger les commentaires du bon article
          }
        });
      }
    });

    // Surveillance de l'état de connexion
    this.authService.currentUser$.subscribe(user => {
      this.isLoggedIn = !!user;
      this.currentUsername = user ? user.username : '';
    });
  }

  getTranslated(text: Translatable | undefined): string {
    if (!text) return '';
    if (typeof text === 'string') return text;
    const lang = this.translate.currentLang() || 'en';
    return text[lang as 'en' | 'fr'] || text['en'];
  }

  // --- NOUVELLE MÉTHODE POUR CHARGER LES COMMENTAIRES ---
  loadComments(postId: number) {
    this.commentService.getCommentsByPostId(postId).subscribe(data => {
      this.comments = data;
    });
  }

  addComment() {
    if (this.commentForm.invalid || !this.isLoggedIn || !this.post) return;

    // Création du nouveau commentaire
    const newComment: Comment = {
      id: Date.now(), // ID unique basé sur le timestamp
      postId: this.post.id,
      authorName: this.currentUsername,
      content: this.commentForm.value.content,
      createdAt: new Date()
    };

    // Ajout via le service
    this.commentService.addComment(newComment);
    
    // Recharger les commentaires pour afficher le nouveau
    this.loadComments(this.post.id);
    
    // Reset du formulaire
    this.commentForm.reset();
  }
}