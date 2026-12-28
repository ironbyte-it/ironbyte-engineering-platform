# Rapport d'Avancement — Engineering Portfolio Platform

> **Date :** 28 décembre 2026  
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
| **API Gateway + BFF GraphQL** | Java 21, Spring Cloud Gateway, Spring for GraphQL | ✅ Implémenté & Testé (Phases A–F) | Point d'entrée `:8080`, routage `/api/v1/*`, `/graphql`, JWKS RS256, Rate Limiting Redis, CORS, E2E + CI dédiée — **132/132 tests passants** |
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
  - `.github/workflows/backend-ci.yml` : Maven `verify` (JDK 21) + Trivy FS scan (`aquasecurity/trivy-action@v0.36.0`) pour `auth-service`.
  - `.github/workflows/api-gateway-ci.yml` : Maven `verify` (JDK 21) + upload des rapports Surefire + Trivy FS scan HIGH/CRITICAL pour `api-gateway`.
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

### 2.5 API Gateway + BFF GraphQL (`backend/api-gateway/`) — Lot 1 (Phases A–F)
- **Socle :** Java 21, Spring Boot `3.5.16`, Spring Cloud Gateway `2025.0.0`, Spring for GraphQL, WebFlux, Redis, Actuator/Micrometer Prometheus (`:8080`).
- **Routage REST (`GatewayConfig`) :**
  - `/api/v1/auth/**` → `auth-service` (`:8081`) ; `/api/v1/portfolio/**` et `/api/v1/projects/**` → `portfolio-service` (`:8082`) ; `/api/v1/blog/**` et `/api/v1/community/**` → `blog-community-service` (`:8083`) ; `/api/v1/media/**` → `media-service` (`:8084`) ; `/api/v1/contact/**` → `contact-service` (`:8085`) ; `/api/v1/analytics/**` → `analytics-service` (`:8086`).
  - `/graphql` n'est pas routé : il est servi localement par le BFF.
- **Filtres WebFlux (ordre d'exécution) :**
  - `CorrelationIdFilter` (-1000) : génère un UUID si absent, n'accepte que `^[A-Za-z0-9._-]{1,64}$` (anti-injection logs/headers), propage et renvoie `X-Correlation-ID`.
  - `SecurityHeadersFilter` (-950) : `Content-Security-Policy`, `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, `Strict-Transport-Security` uniquement en HTTPS.
  - `RateLimitFilter` (-800) : Redis, limites par minute (`login` 20, `register` 10, `refresh` 30, défaut 100), `429` + `Retry-After: 60` + `application/problem+json` (`RATE_LIMIT_EXCEEDED`), fail-closed `503` (`RATE_LIMIT_STORE_UNAVAILABLE`) en prod.
  - `JwtValidationFilter` (-700) : RS256 uniquement via JWKS `auth-service`, issuer/claims `jti,sub,exp,iat,iss` vérifiés ; `OPTIONS` (preflight CORS) laissé passer ; `/graphql` accepte l'anonyme sans header `Authorization`, mais tout jeton fourni est validé ; `/actuator/health*` et `/health/**` publics ; le reste d'`/actuator/**` exige un jeton.
  - `TokenRevocationCheckFilter` (-600) : vérifie `auth:revoked:jti:<jti>` dans Redis sur `Schedulers.boundedElastic()`, `401 TOKEN_REVOKED`, fail-closed `503 REVOCATION_STORE_UNAVAILABLE` en prod.
  - `SecurityConfig` : CORS unique via `app.cors.allowed-origins` (origines exactes, wildcard interdit, credentials autorisés), CORS couvre `/**` dont `/graphql` ; API stateless (CSRF/Basic/form désactivés).
- **BFF GraphQL Schema-First (`schema.graphqls`) :**
  - Requêtes : `homePage`, `profile`, `skills`, `softSkills`, `languages`, `hobbies`, `experiences`, `certifications`, `values`, `projects`, `project`, `blogPosts`, `blogPost`, `dashboardStats`.
  - Clients REST dédiés (`PortfolioBffClient`, `BlogBffClient`, `AnalyticsBffClient`) sur contrats `/api/v1/portfolio/*`, `/api/v1/projects`, `/api/v1/blog/posts`, `/api/v1/blog/comments?postIds=`, `/api/v1/analytics/dashboard` ; aucune logique métier dans le gateway.
  - `BlogCommentsDataLoader` : un seul appel batch par requête pour tous les commentaires (anti-N+1), `commentCount` et `comments` partagent le même chargement.
  - Instrumentation : `maxQueryDepth = 6` (`QUERY_TOO_DEEP`), `maxQueryComplexity = 150` (`QUERY_TOO_COMPLEX`), introspection désactivée en prod (`INTROSPECTION_DISABLED`, `__typename` autorisé).
  - Erreurs typées via `BffExceptionResolver` : `BAD_USER_INPUT`, `FORBIDDEN`, `NOT_FOUND`, `UPSTREAM_UNAVAILABLE`, `UPSTREAM_ERROR`, `INTERNAL_ERROR` + extensions `code`, `service`, `status` ; aucun message interne ni URL amont.
  - Cache Redis `GraphQlQueryCacheInterceptor` : requêtes `query` publiques (sans `Authorization`, sans erreur) sous `gql:cache:public:<sha256>`, TTL 60 s par défaut, fail-open.
  - `dashboardStats` : rôle `admin` requis (`GraphQlUser` injecté depuis le JWT), sinon `FORBIDDEN`.
- **Durcissement production :** `ProductionSecurityValidator` (`prod` uniquement) impose introspection désactivée, profondeur ≤ 10, complexité ≤ 500, origines CORS exactes HTTPS sans wildcard/chemin, JWKS HTTPS, rate limits > 0 ; `application-prod.yml` force `introspection-enabled: false` et `health.show-details: never`.
- **Tests (132/132) :**
  - Unitaires / intégration : `GraphQlBffIntegrationTest` (18), `JwtValidationFilterTest` (15), `BffClientsTest` (13), `ClientIpResolverTest` (12), `RateLimitFilterTest` (10), `GraphQlQueryCacheInterceptorTest` (10), `TokenRevocationCheckFilterTest` (8), `IntrospectionGuardInstrumentationTest` (7), `JwksClientTest` (7), `ProductionSecurityValidatorTest` (7), `CorrelationIdFilterTest` (4), `BffInputsTest` (4), `SecurityConfigTest` (3), `SecurityHeadersFilterTest` (2), `GatewayPropertiesTest` (1), `GatewayApplicationTests` (1).
  - E2E : `ApiGatewayE2ETest` (10) — vrai serveur Netty, vrai routage vers un stub HTTP aval, JWT RS256 généré, preflight CORS, agrégation `homePage`, DataLoader commentaires, RBAC `dashboardStats`, proxying REST, introspection, rate limit 429, Actuator.
  - CI : `.github/workflows/api-gateway-ci.yml` (JDK 21, `./mvnw -B verify`, rapports Surefire, Trivy HIGH/CRITICAL).
- **Documentation :** `backend/api-gateway/README.md`, `docs/api/README.md`, `docs/security/api-gateway-security-review.md`, `ADR-003-api-gateway-bff.md`, `docs/security/threat-model.md`.

---

## 3. Ce qu'il RESTE à faire (Roadmap)

### 3.1 Phase 3 — API Gateway + BFF GraphQL (`backend/api-gateway/`) — Lot 1 ✅
- [x] **Stack :** Java 21 + Spring Cloud Gateway + Spring for GraphQL (`:8080`).
- [x] **REST & Sécurité :**
  - Routage `/api/v1/*` vers tous les microservices.
  - Validation des JWT via JWKS (`auth-service`).
  - CORS centralisé, headers sécurité (`CSP`, `X-Frame-Options: DENY`, `nosniff`, `HSTS`), Rate Limiting Redis, `X-Correlation-ID`.
- [x] **BFF GraphQL (`/graphql`) :**
  - Schema-First (`.graphqls`), requêtes agrégées (`homePage`, `projects`, `blogPosts`, `dashboardStats`).
  - `maxQueryDepth = 6`, `maxQueryComplexity = 150`, introspection désactivée en prod.
  - `DataLoader` anti-N+1 + cache Redis.
- [x] Tests d'intégration / E2E + workflow CI dédié `api-gateway-ci.yml` + revue de sécurité.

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

1. **Développer `backend/portfolio-service` (Phase 4)** sur les contrats `/api/v1/portfolio/*` et `/api/v1/projects` déjà consommés par le BFF (`PortfolioBffClient`).
2. **Développer `blog-community-service` et `media-service` (Phase 5)** sur `/api/v1/blog/*`, `/api/v1/community/*`, `/api/v1/media/*`.
3. **Développer `contact-notification-service` et `analytics-service` (Phase 6)** autour de Kafka, sur `/api/v1/contact/*` et `/api/v1/analytics/dashboard`.
4. **Brancher les services réels** : vérifier que chaque microservice valide aussi le JWT (le gateway n'est pas l'unique barrière) et exposer une métrique/collecte Prometheus authentifiée pour `/actuator/prometheus`.
5. **Finaliser Angular + Kubernetes + CI/CD (Phase 7)** avant mise en production.