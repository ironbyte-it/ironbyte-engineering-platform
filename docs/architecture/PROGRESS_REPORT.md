# Rapport d'Avancement — Engineering Portfolio Platform

> **Date :** 22 décembre 2026  
> **Référentiel :** Cahier Technique — Engineering Portfolio Platform (Phases 0 à 3)  
> **Objectif :** Synthèse factuelle de ce qui est implémenté, testé et validé, et feuille de route du reste à développer.

---

## 1. État d'avancement global

| Lot / Brique | Stack / Périmètre | Statut | Détails |
| :--- | :--- | :--- | :--- |
| **Phase 0 — Architecture & Docs** | `ARCHITECTURE.md`, ADR-001..005, `event-catalog.md`, `threat-model.md` | ✅ Terminé | Décisions formalisées : Database-per-Service, JWT RS256, BFF GraphQL, Kafka, ports locaux 5433/6380 et MinIO/SILO |
| **Phase 1 — Infra locale & CI** | Docker Compose (`ironbyte-local-infrastructure`), PostgreSQL 17, Redis 7.4, Kafka 4.1.1, MinIO/SILO, GitHub Actions | ✅ Terminé & validé (`4/4 healthy`) | 6 bases créées (`auth_db`, `portfolio_db`, `blog_db`, `contact_db`, `media_db`, `analytics_db`), `validate-infrastructure.ps1`, `backend-ci.yml`, `security-scan.yml` |
| **Phase 2 — Auth Service (SEC-001 à 006)** | Java 21, Spring Boot 3.5.16, Flyway, RS256, Redis, Kafka | ✅ Implémenté & Testé | **30/30 tests passants**, SEC-001 à SEC-006 corrigés, CVE-2026-54291 & CVE-2026-41731 corrigées, CI Maven + Trivy vertes |
| **Frontend Angular (`frontend/angular-app`)** | Angular 21, SSR, i18n, SCSS, Vitest | ✅ Opérationnel (mode mock + Auth réelle prête) | Pages publiques + Admin, `AuthInterceptor`, `AuthService`, `validateEnvironment()`, SVG sanitisés, 404 |
| **API Gateway + BFF GraphQL** | Java 21, Spring Cloud Gateway, Spring for GraphQL | ⏳ Phase 3 (Lot 1) | Point d'entrée `:8080`, routage `/api/v1/*`, `/graphql`, JWKS, Rate Limiting |
| **Portfolio Service** | Python, FastAPI, Alembic, `portfolio_db` | ⏳ Phase 4 (Lot 2) | Profile, Skills, Experiences, Certifications, Values, Projects |
| **Blog & Community Service** | PHP, Laravel 11, `blog_db`, Kafka | ⏳ Phase 5 (Lot 3) | Articles, commentaires, réactions, forum communautaire |
| **Media Service** | Python, FastAPI, MinIO / SILO, `media_db` | ⏳ Phase 5 (Lot 3) | Upload sécurisé, contrôle MIME, URLs signées |
| **Contact & Notification Service** | Java 21, Spring Boot, `contact_db`, Kafka | ⏳ Phase 6 (Lot 4) | Messages de contact, consumer Kafka, SMTP/webhooks, `.dlq` |
| **Analytics Service** | Python, FastAPI, `analytics_db`, Kafka | ⏳ Phase 6 (Lot 4) | Métriques dashboard Admin, événements, anonymisation IP/RGPD |
| **Kubernetes & Production** | K8s manifests, Cloudflare WAF, monitoring | ⏳ Phase 7 | Manifests et durcissement final après complétion des services |

---

## 2. Ce qui est DÉJÀ FAIT (vérifié dans le dépôt)

### 2.1 Phase 0 — Architecture & documentation
- `docs/architecture/ARCHITECTURE.md` : vue d'ensemble, responsabilités des services, règles Database-per-Service, communication synchrone/asynchrone, environnements.
- `docs/architecture/adr/` :
  - `ADR-001-database-per-service.md`
  - `ADR-002-auth-jwt-rs256.md`
  - `ADR-003-api-gateway-bff.md`
  - `ADR-004-events-kafka.md`
  - `ADR-005-local-infra-ports.md`
- `contracts/events/event-catalog.md` : catalogue des événements Kafka versionnés (`auth.user.registered.v1`, `blog.post.published.v1`, `contact.message.submitted.v1`, etc.).
- `docs/security/threat-model.md` : modèle de menaces et suivi SEC-001 à SEC-006 + risques infra.

### 2.2 Phase 1 — Infrastructure locale & CI/CD
- **Compose stack active :** `infrastructure/docker-compose.yml`, projet `ironbyte-local-infrastructure`.
  - **PostgreSQL 17** — `127.0.0.1:5433 -> 5432` (5432 occupé sur Windows), 6 bases isolées (`auth_db`, `portfolio_db`, `blog_db`, `contact_db`, `media_db`, `analytics_db`) + 6 rôles distincts créés par `infrastructure/postgres/init/01-create-service-databases.sh`.
  - **Redis 7.4** — `127.0.0.1:6380 -> 6380` (6379 occupé sur Windows), protégé par mot de passe.
  - **Kafka 4.1.1 (KRaft, single broker)** — `127.0.0.1:9092`, développement uniquement.
  - **MinIO / SILO** — `docker.io/pgsty/silo:RELEASE.2026-12-16T00-00-00Z`, API `http://localhost:9000`, Console `http://localhost:9001`, bucket dev `ironbyte-media-local`.
- **Validation :** script `scripts/validate-infrastructure.ps1` exécuté avec succès (`ALL CHECKS PASSED`).
- **Secrets locaux :** `.env.infrastructure` ignoré par Git, template `.env.infrastructure.example` + `.env.example` à la racine.
- **Documentation :** `infrastructure/README.md`.
- **GitHub Actions :**
  - `.github/workflows/frontend-ci.yml` : Vitest, build SSR, `npm audit --omit=dev --audit-level=high` bloquant, build Docker.
  - `.github/workflows/backend-ci.yml` : Maven `verify` (JDK 21) + Trivy FS scan (`aquasecurity/trivy-action@v0.36.0`).
  - `.github/workflows/security-scan.yml` : Trivy secret scan + Trivy backend dependency scan.

### 2.3 Phase 2 — Microservice `auth-service` (`backend/auth-service/`)
- **Socle & Base de données :**
  - Spring Boot `3.5.16`, Java 21, `AuthProperties` typées (`application.yml`), `ddl-auto: validate`.
  - Migration Flyway `V1__init_auth_schema.sql` (`users`, `refresh_tokens` avec `token_hash` SHA-256 et `family_id`).
- **Sécurité de base conforme au Cahier Technique :**
  - Hachage `BCryptPasswordEncoder(12)` + comparaison factice sur `/login` (anti-énumération temporelle).
  - Signature JWT **RS256** (`JwtKeyProvider`, `JwtService`) + JWKS `/.well-known/jwks.json`.
  - Refresh Token opaque en cookie `HttpOnly` (`SameSite=Strict`, `Secure` configurable) avec rotation et détection de réutilisation (`familyId`).
  - Erreurs normalisées **RFC 7807** (`GlobalExceptionHandler`), propagation `X-Correlation-ID`, publication Kafka `auth.user.registered.v1`.
  - `AdminUserController` (`/api/v1/auth/admin/users`) protégé par `ROLE_ADMIN`, `ProductionSecurityValidator` actif en profil `prod`.
- **Durcissement Phase 2 (SEC-001 à SEC-006) :**
  - **SEC-001** : `TokenRevocationService` fail-closed en production si Redis indisponible (`RevocationStoreUnavailableException`), fallback mémoire uniquement en `local`/`test`, `/health/ready` vérifie PostgreSQL + Redis.
  - **SEC-002** : `CsrfOriginFilter` vérifie `Origin`/`Referer` sur `/refresh` et `/logout` (403 si absent/invalide en prod).
  - **SEC-003** : verrou pessimiste `@Lock(LockModeType.PESSIMISTIC_WRITE)` sur `RefreshTokenRepository.findByTokenHash`.
  - **SEC-004** : `JwtService.parseAndValidate` exige issuer, algorithme `RS256`, et claims `jti`, `sub`, `exp`, `iat`.
  - **SEC-005** : `RateLimitService` + `AuthRateLimitFilter` sur `/login`, `/register`, `/refresh` (Redis, 429 + `Retry-After`, fail-closed en prod).
  - **SEC-006** : `AuthService.updateUserRole` révoque les refresh tokens ; `JwtAuthenticationFilter` vérifie `enabled` et le rôle courant en base.
- **Dépendances corrigées (Trivy) :**
  - `org.postgresql:postgresql` `42.7.12` (CVE-2026-54291).
  - `org.springframework.kafka:spring-kafka` `3.3.16` (CVE-2026-41731).
- **Tests & Build vérifiés :**
  - **30 tests passants** (`BUILD SUCCESS`) : `AuthSecurityIntegrationTest`, `AuthControllerTest`, `AuthServiceTest`, `JwtServiceTest`, `JwtServiceSecurityTest`, `TokenRevocationServiceTest`, `CsrfOriginFilterTest`, `RefreshTokenRepositoryLockTest`, `ProductionSecurityValidatorTest`.

### 2.4 Frontend Angular (`frontend/angular-app/`)
- Angular 21 (`^21.2.0`) + `@angular/ssr` (Express 5) + `@ngx-translate/core` (`en`/`fr`) + Three.js + routes Admin protégées par `AdminGuard`.
- **Corrections Lot 0 présentes :**
  - `NotFoundComponent` sur `**`.
  - Validation stricte URLs YouTube/HTTP (`url-security.ts`).
  - `ForumService` pour `/community`.
  - `authInterceptor` (Bearer en mémoire, refresh single-flight sur 401, `withCredentials`), `AuthService` sans stockage de token en `localStorage`.
  - `bypassSecurityTrustHtml` supprimé, remplacé par `svg-security.ts` + `<app-safe-svg-icon>`.
  - Environnements séparés (`development`, `testing`, `production`) et `validateEnvironment()`.
  - Suite Vitest sur `data-access`, guards et utils.

---

## 3. Ce qu'il RESTE à faire (Roadmap)

### 3.1 Phase 3 — API Gateway + BFF GraphQL (`backend/api-gateway/`) — Lot 1
- [ ] **Stack :** Java 21 + Spring Cloud Gateway + Spring for GraphQL (`:8080`).
- [ ] **REST & Sécurité :**
  - Routage `/api/v1/*` vers tous les microservices.
  - Validation des JWT via JWKS (`auth-service`).
  - CORS centralisé, headers sécurité (`CSP`, `X-Frame-Options: DENY`, `nosniff`, `HSTS`), Rate Limiting Redis, `X-Correlation-ID`.
- [ ] **BFF GraphQL (`/graphql`) :**
  - Schema-First (`.graphqls`), requêtes agrégées (`GetHomePage`, `projects`, `blogPosts`, `dashboardStats`).
  - `maxQueryDepth = 6`, `maxQueryComplexity = 150`, introspection désactivée en prod.
  - `DataLoader` anti-N+1 + cache Redis.
- [ ] Tests d'intégration / contrat + workflow CI dédié `api-gateway-ci.yml`.

### 3.2 Phase 4 — Portfolio Service (`backend/portfolio-service/`) — Lot 2
- [ ] **Stack :** Python + FastAPI + Pydantic v2 + Alembic + PostgreSQL (`portfolio_db`).
- [ ] Endpoints `/api/v1/portfolio/*`, `/api/v1/projects/*` : `Profile`, `Skill`, `SoftSkill`, `Language`, `Hobby`, `Experience`, `Certification`, `ValueCard`, `Project`.
- [ ] Champs `Translatable` en `JSONB`, slugs uniques, pagination `{ items, total, page, size, totalPages }`, invalidation cache Redis.
- [ ] Branchement des resolvers GraphQL dans `api-gateway`.
- [ ] Tests Pytest + Testcontainers + OpenAPI.

### 3.3 Phase 5 — Blog, Community & Media — Lot 3
- [ ] **`blog-community-service` (Laravel 11, `blog_db`) :** CRUD posts, commentaires, réactions, forum, sanitization HTML/Markdown, événement Kafka `blog.post.published.v1`.
- [ ] **`media-service` (FastAPI, `media_db`, MinIO/SILO) :** upload Admin sécurisé, validation MIME/taille, URLs signées.

### 3.4 Phase 6 — Contact, Analytics & Kafka — Lot 4
- [ ] **`contact-notification-service` (Spring Boot, `contact_db`) :** formulaire contact + rate limiting, consumer Kafka idempotent + `.dlq`, SMTP/webhooks.
- [ ] **`analytics-service` (FastAPI, `analytics_db`) :** dashboard Admin `DashboardStats`, ingestion événements, anonymisation IP RGPD.

### 3.5 Phase 7 — Frontend final, K8s & Production
- [ ] Finaliser CRUD Admin `SkillService` / `ExperienceService` et client GraphQL Angular.
- [ ] Ajouter ESLint + Playwright E2E.
- [ ] Pipelines CI/CD complets (Testcontainers, Trivy, build/push images) pour chaque service.
- [ ] Manifests Kubernetes (`infrastructure/kubernetes/*`), secrets/Vault, network policies, ingress TLS.
- [ ] Cloudflare WAF/CDN et bascule finale `useApi: true` vers `https://api.othmanechaikhi.cv/api/v1`.

---

## 4. Prochaines étapes recommandées (ordre d'exécution)

1. **Créer `backend/api-gateway` (Phase 3)** sur `:8080` avec routage REST `/api/v1/auth/**` vers `auth-service` et validation JWKS.
2. **Développer `backend/portfolio-service` (Phase 4)** puis brancher les premiers resolvers GraphQL.
3. **Développer `blog-community-service` et `media-service` (Phase 5)**.
4. **Développer `contact-notification-service` et `analytics-service` (Phase 6)** autour de Kafka.
5. **Finaliser Angular + Kubernetes + CI/CD (Phase 7)** avant mise en production.