# Event Catalog — IronByte Engineering Platform

> Enveloppe standard : `{ eventId, eventType, occurredAt, correlationId, payload }`
> Naming : `<domaine>.<entite>.<evenement>.v1`

| Topic | Producteur | Consommateurs | Payload (résumé) | Statut |
| :--- | :--- | :--- | :--- | :--- |
| `auth.user.registered.v1` | auth-service | contact-notification-service, analytics-service | `{ userId, username, email, role, registeredAt }` | Implémenté côté producteur (auth-service) |
| `contact.message.submitted.v1` | contact-notification-service | analytics-service | `{ messageId, name, email, subject, submittedAt }` | Planifié (Lot 4) |
| `blog.post.published.v1` | blog-community-service | contact-notification-service, analytics-service | `{ postId, slug, title, authorId, publishedAt }` | Planifié (Lot 3) |
| `portfolio.project.updated.v1` | portfolio-service | analytics-service | `{ projectId, slug, updatedAt }` | Planifié (Lot 2) |
| `media.upload.completed.v1` | media-service | analytics-service | `{ mediaId, key, mimeType, sizeBytes, uploadedAt }` | Planifié (Lot 3) |
| `analytics.event.received.v1` | analytics-service | (interne) | `{ eventId, type, timestamp, anonymizedIp }` | Planifié (Lot 4) |

## Règles

- Chaque événement possède un `eventId` UUID unique.
- Les consommateurs doivent être idempotents (déduplication par `eventId`).
- En cas d'échec après 3 retries, l'événement est publié dans `<topic>.dlq`.
- Les schémas sont versionnés (suffixe `.v1`, `.v2` en cas de rupture).