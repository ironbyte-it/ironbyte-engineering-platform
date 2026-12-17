import { Translatable } from './translatable.model';

export interface BlogPost {
  id: number;
  slug: string;
  title: Translatable;
  excerpt: Translatable;
  content: Translatable; // Le contenu complet (on pourra utiliser du Markdown plus tard)
  author: string;
  publishedAt: Date;
  readingTime: number; // en minutes
  tags: string[];
  coverImage?: string;
}