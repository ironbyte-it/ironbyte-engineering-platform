# Rapport d'Avancement — Engineering Portfolio Platform

> **Date :** 16 décembre 2026  
> **Référentiel :** Cahier Technique — Engineering Portfolio Platform (Lots 0 à 4)  
> **Objectif :** Synthèse factuelle de ce qui est implémenté et vérifié, et feuille de route détaillée de ce qu'il reste à développer.

---

## 1. État d'avancement global

| Lot / Brique | Stack / Périmètre | Statut | Détails |
| :--- | :--- | :--- | :--- |
| **Frontend Angular (`frontend/angular-app`)** | Angular 21, SSR, i18n, SCSS | ✅ Opérationnel (mode mock) | Pages publiques + Admin prêtes ; dettes Lot 0 partiellement résolues |
| **Infra Docker & Scripts 1-Clic** | Docker Compose, Postgres 16, Redis 7, Kafka 3.8.1, MinIO | ✅ Opérationnel (`6/6 healthy`) | Lancement unitaire ou complet via `Run-Portfolio.bat`, PowerShell, Bash et VS Code |
| **Auth Service (`backend/auth-service`)** | Java 21, Spring Boot 3.5, Flyway, RS256, Redis, Kafka | ✅ Implémenté & Testé | 10 tests unitaires passants + validation end-to-end en conteneur |
| **Liaison Frontend ↔ Auth réelle** | `AuthInterceptor`, `auth.service.ts`, Client GraphQL | ⏳ À faire (Fin Lot 0 / Lot 1) | `useApi` est encore à `false` dans `environment*.ts` |
| **API Gateway + BFF GraphQL** | Java, Spring Cloud Gateway, Spring for GraphQL | ⏳ À faire (Lot 1) | Point d'entrée `:8080`, routage `/api/v1/*`, `/graphql`, JWKS, Rate Limiting |
| **Portfolio Service** | Python, FastAPI, Alembic, `portfolio_db` | ⏳ À faire (Lot 2) | Profile, Skills, Experiences, Certifications, Values, Projects |
| **Blog & Community Service** | PHP, Laravel 11, `blog_db`, Kafka | ⏳ À faire (Lot 3) | Articles, commentaires, réactions, forum communautaire |
| **Media Service** | Python, FastAPI, MinIO / S3 | ⏳ À faire (Lot 3) | Upload sécurisé, contrôle MIME, URLs signées |
| **Contact & Notification Service** | Java, Spring Boot, `notification_db`, Kafka | ⏳ À faire (Lot 4) | Messages de contact, consumer Kafka, SMTP/webhooks, `.dlq` |
| **Analytics Service** | Python, FastAPI, `analytics_db`, Kafka | ⏳ À faire (Lot 4) | Métriques dashboard Admin, événements, anonymisation IP/RGPD |
| **Kubernetes, CI Backend & Production** | K8s manifests, GitHub Actions, Cloudflare WAF | ⏳ À faire (Lot 4) | Seul `infrastructure/kubernetes/frontend` et `frontend-ci.yml` existent actuellement |

---

## 2. Ce qui est DÉJÀ FAIT (vérifié dans le dépôt)

### 2.1 Frontend Angular (`frontend/angular-app/`)
- **Application complète :** Angular 21 (`^21.2.0`) + `@angular/ssr` (Express 5) + `@ngx-translate/core` (`en`/`fr`) + Three.js + routes Admin protégées par `AdminGuard` (`src/app/core/guards/admin-guard.ts`).
- **Corrections Lot 0 déjà présentes dans le code :**
  - Page 404 dédiée (`NotFoundComponent`) câblée sur la route `**` (`src/app/app.routes.ts`).
  - Validation sécurisée des URLs YouTube (`youtube-nocookie.com/embed/...`) et HTTP dans `src/app/core/utils/url-security.ts`.
  - Forum communautaire découplé via `ForumService` (`src/app/data-access/forum.service.ts`) dans `CommunityComponent`.
  - Préfixes `community` et `graphql` déclarés dans `src/environments/environment.ts` et `environment.development.ts`.
  - Suite de tests unitaires Vitest (`*.spec.ts`) sur la couche `data-access`, `AdminGuard` et `url-security`.

### 2.2 Infrastructure Docker & Gestion Multi-Conteneurs
- **Conteneurisation Frontend & CI/CD :**
  - `frontend/angular-app/Dockerfile` (multi-stage Node 24 Alpine, non-root, probe `/health`).
  - Manifests `infrastructure/kubernetes/frontend/` (`deployment.yaml`, `service.yaml`, `ingress.yaml`, `kustomization.yaml`).
  - Workflow `.github/workflows/frontend-ci.yml` (Vitest, build SSR, `npm audit`, build Docker).
- **Architecture Docker modulaire (Single Service / All en 1 clic) :**
  - Orchestrateur racine `docker-compose.yml` utilisant `include:` + profils Docker Compose.
  - Modules dédiés dans `infrastructure/docker/` :
    - `compose.infra.yml` : PostgreSQL 16 (initialisé avec `infrastructure/docker/postgres/init-databases.sql` pour `auth_db`, `portfolio_db`, `blog_db`, `analytics_db`, `notification_db`), Redis 7, Apache Kafka 3.8.1 (listeners `INTERNAL://kafka:29092` + `PLAINTEXT://localhost:9092`), MinIO (`cgr.dev/chainguard/minio:latest`).
    - `compose.auth.yml` : `auth-service` (`:8081`).
    - `compose.frontend.yml` : `frontend` (`:4000`).
    - `compose.tools.yml` : Adminer (`:8088`) et Kafka UI (`:8089`) sous le profil `tools`.
  - Outils de lancement 1-clic :
    - `Run-Portfolio.bat` (double-clic Windows, menu interactif).
    - `scripts/docker-manager.ps1` et `scripts/docker-manager.sh` (`up`, `rebuild`, `stop`, `down`, `status`, `logs`, `clean`).
    - `.vscode/tasks.json` (tâches IDE 1-clic).
  - Template `.env.example` et `.gitignore` racine (protection des secrets `.env`, `*.pem`, `*.key`).

### 2.3 Microservice `auth-service` (`backend/auth-service/`)
- **Socle & Base de données :**
  - Spring Boot `3.5.16`, Java 21, `AuthProperties` typées (`application.yml`), `ddl-auto: validate`.
  - Migration Flyway `V1__init_auth_schema.sql` (`users`, `refresh_tokens` avec `token_hash` SHA-256 et `family_id`).
- **Sécurité conforme au Cahier Technique (§3.6) :**
  - Hachage `BCryptPasswordEncoder(12)`.
  - Signature JWT **RS256** (`JwtKeyProvider`, `JwtService`) + exposition de la clé publique via `/.well-known/jwks.json`.
  - Refresh Token opaque en cookie `HttpOnly` (`SameSite=Strict`, `Secure` configurable) avec rotation et **détection de réutilisation** (révocation de toute la famille `familyId`).
  - Révocation immédiate des Access Tokens (`jti`) dans **Redis** lors du `/logout` (`TokenRevocationService`).
  - Réponse d'authentification unifiée (`401 INVALID_CREDENTIALS`) sur `/login` sans exposition d'ID interne, et gestion d'erreurs normalisée **RFC 7807** (`GlobalExceptionHandler`).
  - Propagation `X-Correlation-ID` (`CorrelationIdFilter`), publication événementielle Kafka `auth.user.registered.v1` (`AuthEventPublisher`), probes `/health/live` & `/health/ready` (`HealthController`), bootstrap admin optionnel par variables d'environnement (`AdminBootstrapInitializer`).
- **Tests & Build vérifiés :**
  - 10 tests unitaires passants (`JwtServiceTest`, `AuthServiceTest`, `AuthControllerTest`).
  - `backend/auth-service/Dockerfile` multi-stage (Maven Java 21 → JRE 21 Alpine non-root).
  - Tests HTTP en direct validés (`/health/ready`, `/.well-known/jwks.json`, `/register`, `/login`, `/me`, `/refresh`, `/logout`, rejet `401` après révocation Redis) et stack complète vérifiée (`6/6` conteneurs `healthy`).

---

## 3. Ce qu'il RESTE à faire (Roadmap Cahier Technique)

### 3.1 Fin du Lot 0 & Lot 1 — Connexion Frontend + API Gateway / BFF GraphQL

#### Côté Frontend (`frontend/angular-app/`)
- [ ] **Authentification réelle sans mock (`auth.service.ts` + `app.config.ts`) :**
  - Créer un `AuthInterceptor` (`Authorization: Bearer <token>`, `withCredentials: true`, gestion `401` + appel automatique à `/api/v1/auth/refresh`).
  - Stocker l'Access Token en mémoire uniquement (ne plus stocker de session en clair dans `localStorage`, supprimer les identifiants démo en mode API/prod).
  - Câbler `logout()` sur `POST /api/v1/auth/logout`.
- [ ] **Durcissement DataAccess & Sanitization :**
  - Restreindre `DataAccessHelper.loadWithFallback` pour ne plus masquer les erreurs HTTP derrière les JSON locaux lorsque `environment.production === true`.
  - Remplacer/sécuriser `bypassSecurityTrustHtml` sur les SVG `ValueCard` (`HomeComponent`).
  - Ajouter les opérations CRUD Admin dans `SkillService` et `ExperienceService` (actuellement lecture seule).
- [ ] **Client GraphQL & Outillage QA :**
  - Configurer un client GraphQL (Apollo Angular ou service GraphQL typé ciblant `/graphql`).
  - Configurer ESLint et les tests E2E Playwright sur les parcours critiques.

#### Côté `auth-service` (`backend/auth-service/`)
- [ ] **Durcissement timing attack sur `/login` :** exécuter un `passwordEncoder.matches` sur un hash BCrypt factice lorsque l'email est introuvable afin de garantir un temps de réponse constant (anti-énumération).
- [ ] **Tests d'intégration & CI :** ajouter des tests **Testcontainers** (PostgreSQL + Redis + Kafka réels) et un workflow `.github/workflows/auth-service-ci.yml` (tests, Trivy / OWASP Dependency-Check, build image).

#### Nouveau service : `api-gateway` (`backend/api-gateway/`) — Lot 1
- [ ] **Stack :** Java 21 + Spring Cloud Gateway + Spring for GraphQL (`:8080`).
- [ ] **Responsabilités REST & Sécurité :**
  - Point d'entrée unique `/api/v1/*` vers tous les microservices.
  - Validation des JWT entrants via le endpoint JWKS d'`auth-service`.
  - Configuration CORS centralisée, headers de sécurité (`CSP`, `X-Frame-Options: DENY`, `nosniff`, `HSTS`), Rate Limiting via Redis, propagation `X-Correlation-ID`.
- [ ] **Responsabilités BFF GraphQL (`/graphql`) :**
  - Approche *Schema-First* (`.graphqls`) : requêtes agrégées (`GetHomePage`, `projects`, `blogPosts`, `dashboardStats`) et mutations Admin sécurisées par `@PreAuthorize("hasRole('ADMIN')")`.
  - Protection DoS (`maxQueryDepth = 6`, `maxQueryComplexity = 150`, introspection désactivée en prod).
  - `BatchLoader` / `DataLoader` (anti-N+1) et cache Redis sur les requêtes publiques.

---

### 3.2 Lot 2 — Cœur Portfolio (`backend/portfolio-service/`)
- [ ] **Stack :** Python + FastAPI + Pydantic v2 + Alembic + PostgreSQL (`portfolio_db`).
- [ ] **Logique métier & Endpoints REST (`/api/v1/portfolio/*`, `/api/v1/projects/*`) :**
  - Gestion `Profile`, `Skill`, `SoftSkill`, `Language`, `Hobby`, `Experience`, `Certification`, `ValueCard`, `Project`.
  - Champs `Translatable` (`{"en": "...", "fr": "..."}`) stockés en `JSONB`, slugs uniques indexés, suppression logique (`deleted_at`) sur `Project`, pagination `{ items, total, page, size, totalPages }`.
  - Invalidation du cache Redis lors des mutations Admin.
  - Validation OpenAPI + Pytest + Testcontainers + `infrastructure/docker/compose.portfolio.yml`.
- [ ] **Branchement GraphQL :** implémenter les premiers resolvers dans `api-gateway` pour la page d'accueil et le catalogue projets.

---

### 3.3 Lot 3 — Contenu, Forum & Médias

#### `blog-community-service` (`backend/blog-community-service/`)
- [ ] **Stack :** PHP + Laravel 11 + Migrations Laravel + PostgreSQL (`blog_db`).
- [ ] **Logique métier :**
  - `CRUD /api/v1/blog/posts`, `GET /api/v1/blog/posts/{slug}`, `GET/POST /api/v1/blog/posts/{id}/comments`, `POST /api/v1/blog/posts/{id}/reactions`, `CRUD /api/v1/community/posts`.
  - Sanitization stricte HTML/Markdown (HTML Purifier) contre XSS.
  - Publication d'événements Kafka (`blog.post.published.v1`).
  - Pest/PHPUnit + `infrastructure/docker/compose.blog.yml`.

#### `media-service` (`backend/media-service/`)
- [ ] **Stack :** Python + FastAPI + MinIO / S3 (`portfolio-minio`).
- [ ] **Logique métier :**
  - `POST /api/v1/media/upload` (Admin), `GET /api/v1/media/{key}`, `DELETE /api/v1/media/{key}`.
  - Validation stricte MIME/taille des fichiers (images + CV PDF) et génération d'URLs signées.
  - `infrastructure/docker/compose.media.yml`.

---

### 3.4 Lot 4 — Événementiel, Observabilité & Production

#### `contact-notification-service` (`backend/contact-notification-service/`)
- [ ] **Stack :** Java 21 + Spring Boot + Flyway + PostgreSQL (`notification_db`) + Kafka.
- [ ] **Logique métier :**
  - `POST /api/v1/contact/messages` (avec rate limiting / anti-spam), `GET /api/v1/contact/messages` (Admin), `PATCH .../read`, `DELETE ...`.
  - Consommateur Kafka (`auth.user.registered.v1`, `contact.message.submitted.v1`, `blog.post.published.v1`) avec **idempotence**, 3 retries et **Dead Letter Topic (`.dlq`)**, envoi SMTP/webhooks.

#### `analytics-service` (`backend/analytics-service/`)
- [ ] **Stack :** Python + FastAPI + Alembic + PostgreSQL (`analytics_db`) + Kafka.
- [ ] **Logique métier :**
  - `GET /api/v1/analytics/dashboard` (Admin → `DashboardStats`), `POST /api/v1/analytics/events`.
  - Consommation des événements Kafka + anonymisation IP (conformité RGPD).

#### Infra Kubernetes, CI/CD & Bascule Production
- [ ] Pipelines GitHub Actions pour chaque microservice (`Lint` → `Unit + Testcontainers` → `Trivy / Audit` → `Docker Build & Push` → `Deploy Staging`).
- [ ] Manifests Kubernetes (`infrastructure/kubernetes/gateway/`, `auth/`, `portfolio/`, `blog/`, `contact/`, `analytics/`, `media/`, Secrets / Vault, Network Policies, Ingress TLS).
- [ ] Activation Cloudflare (CDN + WAF + DDoS) et bascule finale du frontend (`useApi: true` vers `https://api.othmanechaikhi.cv/api/v1`).

---

## 4. Prochaines étapes recommandées (ordre d'exécution)

1. **Relier Angular ↔ `auth-service`** (`AuthInterceptor`, `auth.service.ts` sans mock, protection timing sur `/login`).
2. **Créer `api-gateway` (Spring Cloud Gateway + Spring for GraphQL)** sur `:8080` avec validation JWKS.
3. **Développer `portfolio-service` (FastAPI)** puis `blog-service` (Laravel) et `media-service` (FastAPI + MinIO).
4. **Développer `contact-service` et `analytics-service`** autour de Kafka, puis finaliser **K8s + CI/CD**.
