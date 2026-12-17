import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { FormsModule } from '@angular/forms';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { BlogService } from '../../data-access/blog.service';
import { BlogPost } from '../../models/blog-post.model';
import { Translatable } from '../../models/translatable.model';
import { ScrollRevealDirective } from '../../shared/directives/scroll-reveal.directive'; // <-- AJOUT

@Component({
  selector: 'app-blog',
  standalone: true,
  imports: [
    CommonModule, 
    RouterLink, 
    FormsModule, 
    TranslatePipe,
    ScrollRevealDirective // <-- AJOUT ICI
  ],
  templateUrl: './blog.html',
  styleUrl: './blog.scss'
})
export class BlogComponent implements OnInit {
  posts: BlogPost[] = [];
  filteredPosts: BlogPost[] = [];
  tags: string[] = [];
  selectedTag: string = 'All';
  searchQuery: string = '';

  constructor(
    private blogService: BlogService,
    public translate: TranslateService
  ) {}

  ngOnInit() {
    this.blogService.getPosts().subscribe(data => {
      this.posts = data;
      this.filteredPosts = data;
      const allTags = data.flatMap(p => p.tags);
      this.tags = ['All', ...new Set(allTags)];
    });
  }

  getTranslated(text: Translatable | undefined): string {
    if (!text) return '';
    if (typeof text === 'string') return text;
    const lang = this.translate.currentLang() || 'en';
    return text[lang as 'en' | 'fr'] || text['en'];
  }

  filterPosts() {
    this.filteredPosts = this.posts.filter(post => {
      const matchTag = this.selectedTag === 'All' || post.tags.includes(this.selectedTag);
      const matchSearch = this.getTranslated(post.title).toLowerCase().includes(this.searchQuery.toLowerCase());
      return matchTag && matchSearch;
    });
  }
}