export interface ForumPost {
  id: number;
  authorName: string;
  title: string;
  content: string;
  createdAt: Date;
  upvotes: number;
  replies: number;
}