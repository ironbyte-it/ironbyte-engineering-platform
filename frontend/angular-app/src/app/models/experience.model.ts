import { Translatable } from './translatable.model';

export interface Experience {
  id: number;
  type: 'work' | 'education';
  role: Translatable;
  company: string;
  period: string;
  description: Translatable;
  technologies?: string[];
  isCurrent?: boolean;
}

export interface Certification {
  id: number;
  name: string;
  issuer: string;
  date: string;
  link?: string;
}