import { Translatable } from './translatable.model';

export interface ValueCard {
  id: number;
  title: Translatable;
  description: Translatable;
  svgIcon: string;
  tags: string[];
}