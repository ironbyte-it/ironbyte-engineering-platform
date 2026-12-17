import { Translatable } from './translatable.model';

export interface Project {
  id: number;
  slug: string;
  title: Translatable;
  shortDescription: Translatable;
  description: Translatable;
  technologies: string[];
  category: string;
  featured: boolean;
  imageUrl?: string; // <-- Présent
  githubUrl?: string;
  demoUrl?: string;
  youtubeUrl?: string;
  architecture?: Translatable;
  challenges?: Translatable;
}