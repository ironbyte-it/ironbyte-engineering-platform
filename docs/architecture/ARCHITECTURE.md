# IronByte Engineering Platform — Architecture Overview

> **Statut :** Baseline d'architecture (Phase 0) — document de référence pour toutes les phases de développement.
> **Voir aussi :** [PROGRESS_REPORT.md](./PROGRESS_REPORT.md) · [ADR index](./adr/) · [Threat Model](../security/threat-model.md) · [Cahier Technique](../technical-specification/)

---

## 1. Vue d'ensemble

IronByte Engineering Platform est une plateforme de portfolio d'ingénierie distribuée, organisée en **6 microservices métier** derrière une **API Gateway + BFF GraphQL**, avec un frontend **Angular 21 + SSR**.

```mermaid
flowchart LR
    FE["Frontend Angular 21 + SSR\n(frontend/angular-app)"] -->|"HTTPS REST + GraphQL"| GW["API Gateway + BFF GraphQL\n(backend/api-gateway :8080)"]

    GW -->|REST| AUTH["auth-service\n(Java / Spring Boot :8081)"]
    GW -->|REST| PORT["portfolio-service\n(Python / FastAPI :8001)"]
    GW -->|REST| BLOG["blog-community-service\n(PHP / Laravel :8002)"]
    GW -->|REST| CONTACT["contact-notification-service\n(Java / Spring Boot :8003)"]
    GW -->|REST| ANALYTICS["analytics-service\n(Python / FastAPI :8004)"]
    GW -->|REST| MEDIA["media-service\n(Python / FastAPI :8005)"]

    AUTH --- DB_AUTH[("auth_db")]
    PORT --- DB_PORT[("portfolio_db")]
    BLOG --- DB_BLOG[("blog_db")]
    CONTACT --- DB_CONTACT[("contact_db")]
    ANALYTICS --- DB_ANALYTICS[("analytics_db")]
    MEDIA --- DB_MEDIA[("media_db")]

    AUTH -.-> REDIS[("Redis")]
    GW -.-> REDIS
    PORT -.-> REDIS
    ANALYTICS -.-> REDIS

    AUTH -.->|"auth.user.registered.v1"| KAFKA[("Kafka")]
    BLOG -.->|"blog.post.published.v1"| KAFKA
    CONTACT -.->|"contact.message.submitted.v1"| KAFKA
    ANALYTICS -.->|consume| KAFKA
    CONTACT -.->|consume| KAFKA

    MEDIA --- S3[("MinIO / SILO\nironbyte-media-local")]
```

---

## 2. Responsabilités des services

| Service | Stack | Port local | Propriétaire des données | Responsabilités |
| :--- | :--- | :--- | :--- | :--- |
| **frontend/angular-app** | Angular 21, SSR, i18n, SCSS, Three.js | `4200` (dev) / `4000` (Docker) | Aucune | UI publique + Admin, AuthInterceptor, client GraphQL |
| **backend/api-gateway** | Java 21, Spring Cloud Gateway, Spring for GraphQL | `8080` | Cache Redis (rate limit, cache public) | Point d'entrée unique `/api/v1/*` + `/graphql`, validation JWKS, CORS, headers sécurité, corrélation |
| **backend/auth-service** | Java 21, Spring Boot 3.5, Flyway, RS256, Redis, Kafka | `8081` | `auth_db` (`users`, `refresh_tokens`) | Register/Login/Refresh/Logout, JWKS, RBAC admin, révocation JTI Redis, événement `auth.user.registered.v1` |
| **backend/portfolio-service** | Python, FastAPI, Pydantic v2, Alembic | `8001` | `portfolio_db` | Profile, Skills, Experiences, Certifications, Values, Projects (champs `Translatable` JSONB) |
| **backend/blog-community-service** | PHP 8.3, Laravel 11, Migrations | `8002` | `blog_db` | Articles, catégories, commentaires, réactions, forum communautaire |
| **backend/contact-notification-service** | Java 21, Spring Boot, Flyway, Kafka | `8003` | `contact_db` | Formulaire contact, notifications email/webhooks, consumer Kafka, DLT |
| **backend/analytics-service** | Python, FastAPI, Alembic, Kafka | `8004` | `analytics_db` | Événements de trafic, KPIs dashboard admin, anonymisation IP (RGPD) |
| **backend/media-service** | Python, FastAPI, MinIO/SILO | `8005` | `media_db` + bucket `ironbyte-media-local` | Upload sécurisé, validation MIME/taille, URLs signées, suppression |

---

## 3. Règles d'architecture obligatoires

### 3.1 Database-per-Service (strict)
- Chaque microservice possède **sa propre base PostgreSQL** (`auth_db`, `portfolio_db`, `blog_db`, `contact_db`, `analytics_db`, `media_db`).
- **Aucune jointure SQL inter-services.** Un service ne lit jamais la table d'un autre service.
- **Aucune clé étrangère inter-bases.** Les références croisées se font par identifiants logiques + événements Kafka.
- **Migrations versionnées obligatoires** : Flyway (Java), Alembic (Python), Laravel Migrations (PHP).
- En local, un seul serveur PostgreSQL héberge les 6 bases avec **6 rôles distincts** (voir `infrastructure/README.md` §5).

### 3.2 Authentification & autorisation
- **JWT RS256** signé par `auth-service`, clé publique exposée via `/.well-known/jwks.json`.
- **Access Token** court (`15 min`), jamais stocké dans `localStorage`/`sessionStorage` côté Angular (mémoire uniquement).
- **Refresh Token** opaque en cookie `HttpOnly; Secure; SameSite=Strict`, rotation à chaque usage, détection de réutilisation (révocation de toute la `familyId`).
- **RBAC backend obligatoire** sur chaque service (`@PreAuthorize("hasRole('ADMIN')")`, dépendances FastAPI, middlewares Laravel). Le `AdminGuard` Angular est uniquement UX.
- **Révocation JTI dans Redis** : en production, Redis est obligatoire (pas de fallback mémoire silencieux).

### 3.3 API & contrats
- **REST** : préfixe `/api/v1/...` via `api-gateway`. Erreurs normalisées **RFC 7807** (`{ timestamp, status, error, code, message, path, details }`).
- **GraphQL BFF** : endpoint `/graphql` sur `api-gateway`. Approche Schema-First (`.graphqls`), `maxQueryDepth = 6`, `maxQueryComplexity = 150`, introspection désactivée en production, `DataLoader` anti-N+1, cache Redis pour requêtes publiques.
- **Pagination standard** : `{ items, total, page, size, totalPages }`.
- **Champs multilingues** : `Translatable = string | { fr, en }` stockés en `JSONB` PostgreSQL.

### 3.4 Événements Kafka
- Naming : `<domaine>.<entite>.<evenement>.v1` (ex. `auth.user.registered.v1`, `blog.post.published.v1`, `contact.message.submitted.v1`).
- Enveloppe standard : `{ eventId, eventType, occurredAt, correlationId, payload }`.
- **Consommateurs idempotents**, 3 retries, puis **Dead Letter Topic (`.dlq`)**.
- Pattern **Transactional Outbox** recommandé lorsque la publication doit être atomique avec la transaction DB.

### 3.5 Observabilité
- Propagation **`X-Correlation-ID`** depuis l'API Gateway vers tous les services.
- Probes `/health/live` et `/health/ready` sur chaque service.
- Logs structurés JSON sur stdout.

### 3.6 Sécurité globale
- Zéro secret dans Git. Secrets locaux dans `.env.infrastructure` (ignoré), production via Kubernetes Secrets / Vault.
- CORS configuré uniquement sur `api-gateway` (origines exactes, `allowCredentials: true`, jamais `*`).
- Headers : `Content-Security-Policy`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Strict-Transport-Security`.
- Sanitization HTML/Markdown côté serveur pour `BlogPost.content` ; validation stricte des URLs (YouTube `youtube-nocookie.com/embed/...` uniquement).

---

## 4. Matrice de communication

| Source | Destination | Protocole | Contrat |
| :--- | :--- | :--- | :--- |
| Frontend | API Gateway | HTTPS REST + GraphQL | `/api/v1/*`, `/graphql` |
| API Gateway | auth-service | REST | `/api/v1/auth/*`, `/.well-known/jwks.json` |
| API Gateway | portfolio-service | REST | `/api/v1/portfolio/*`, `/api/v1/projects/*` |
| API Gateway | blog-community-service | REST | `/api/v1/blog/*`, `/api/v1/community/*` |
| API Gateway | contact-notification-service | REST | `/api/v1/contact/*` |
| API Gateway | analytics-service | REST | `/api/v1/analytics/*` |
| API Gateway | media-service | REST (multipart) | `/api/v1/media/*` |
| auth-service | Kafka | Publish | `auth.user.registered.v1` |
| blog-community-service | Kafka | Publish | `blog.post.published.v1` |
| contact-notification-service | Kafka | Publish + Consume | `contact.message.submitted.v1`, `auth.user.registered.v1`, `blog.post.published.v1` |
| analytics-service | Kafka | Consume | Tous les événements métier |
| Tous services | Redis | Client | Cache, rate limit, révocation JTI |
| media-service | MinIO/SILO | S3 API | Bucket `ironbyte-media-local` |

---

## 5. Environnements

| Environnement | Infra | Base de données | Clés JWT | Notes |
| :--- | :--- | :--- | :--- | :--- |
| **Local dev** (machine Windows) | Docker Compose `ironbyte-local-infrastructure` | PostgreSQL 17 (port hôte `5433`), Redis (`6380`), Kafka (`9092`), MinIO/SILO (`9000`/`9001`) | RSA-2048 éphémère ou PEM fichier | Voir `infrastructure/README.md` |
| **Testing** (CI) | Testcontainers ou H2/embedded | H2 / Testcontainers | Éphémère | `application-test.yml` |
| **Production** | Kubernetes + Cloudflare WAF | PostgreSQL managé externe | PEM externe obligatoire | `SPRING_PROFILES_ACTIVE=prod`, `ProductionSecurityValidator` actif |

---

## 6. Documents liés

- [PROGRESS_REPORT.md](./PROGRESS_REPORT.md) — Avancement détaillé et roadmap
- [ADR index](./adr/) — Décisions d'architecture
- [event-catalog.md](../../contracts/events/event-catalog.md) — Catalogue des événements Kafka
- [threat-model.md](../security/threat-model.md) — Modèle de menaces et suivi SEC-001 à SEC-006
- [AUTHENTICATION_AND_SECURITY.md](../technical-specification/AUTHENTICATION_AND_SECURITY.md) — Sécurité auth en détail
- [infrastructure/README.md](../../infrastructure/README.md) — Infra locale Docker
- [AI_HANDOFF_PROMPT.md](../AI_HANDOFF_PROMPT.md) — Prompt de reprise IA