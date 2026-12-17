export interface Comment {
  id: number;
  postId: number;
  authorName: string;
  content: string;
  createdAt: Date;
}