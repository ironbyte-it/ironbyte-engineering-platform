# Blog & Community Service (`blog-community-service`)

> **Statut :** Planifié (Lot 3)  
> **Stack cible :** PHP 8.3 + Laravel 11 + Laravel Migrations + PostgreSQL (`blog_db`) + Kafka

## Responsabilités
- CRUD `/api/v1/blog/posts`, `/comments`, `/reactions` et `/api/v1/community/posts`.
- Sanitization HTML/Markdown côté serveur (protection XSS).
- Publication d'événements Kafka (`blog.post.published.v1`).
