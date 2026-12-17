import { Translatable } from './translatable.model';

export interface Profile {
  firstName: string;
  lastName: string;
  title: Translatable;
  description: Translatable;
  techStack: string[];
  email: string;
  phone: string;
  location: string;
  linkedin: string;
  github: string;
}