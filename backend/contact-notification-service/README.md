# Contact & Notification Service (`contact-notification-service`)

> **Statut :** Planifié (Lot 4)  
> **Stack cible :** Java 21 + Spring Boot + Flyway + PostgreSQL (`notification_db`) + Kafka

## Responsabilités
- API `/api/v1/contact/messages` (envoi public anti-spam + gestion Admin).
- Consommation des événements Kafka (`auth.user.registered.v1`, `contact.message.submitted.v1`, `blog.post.published.v1`) avec idempotence et Dead Letter Topic (`.dlq`).
