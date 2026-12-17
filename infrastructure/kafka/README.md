# Apache Kafka Configuration & Topics

Conventions événementielles de la plateforme (`<domaine>.<entite>.<evenement>.v1`) :

| Topic | Producteur | Consommateurs | Dead Letter Topic |
| :--- | :--- | :--- | :--- |
| `auth.user.registered.v1` | `auth-service` | `contact-notification-service`, `analytics-service` | `auth.user.registered.v1.dlq` |
| `blog.post.published.v1` | `blog-community-service` | `contact-notification-service`, `analytics-service` | `blog.post.published.v1.dlq` |
| `contact.message.submitted.v1` | `contact-notification-service` | `contact-notification-service`, `analytics-service` | `contact.message.submitted.v1.dlq` |

Enveloppe standard :
```json
{
  "eventId": "uuid",
  "eventType": "<topic>",
  "occurredAt": "2026-12-17T00:00:00Z",
  "correlationId": "uuid",
  "payload": {}
}
```
