import { Translatable } from './translatable.model';

export interface Skill {
  id: number;
  name: string;
  category: 'Backend' | 'Frontend' | 'Database' | 'DevOps' | 'IA & Data';
  level: number;
}

export interface SoftSkill {
  id: number;
  title: Translatable;
  description: Translatable;
  icon: string;
}

export interface Language {
  id: number;
  name: Translatable;
  level: Translatable;
  percentage: number;
  flag: string;
}

export interface Hobby {
  id: number;
  name: Translatable;
  icon: string;
}