# IronByte Engineering Platform — Guide & Prompt IA (Reprise & Développement Manuel)

> Ce document contient :
> 1. **Le Prompt prêt à copier-coller** pour donner à une IA afin qu’elle connaisse **tout le projet, l’architecture, les règles strictes, l’avancement exact et comment vous guider manuellement étape par étape**.
> 2. **Le guide de lancement manuel local** (Frontend Angular + Backend `auth-service` + Swagger UI).

---

## 1. Prompt à copier-coller pour votre IA

```text
Tu es mon pair-programmer et architecte senior sur le projet **IronByte Engineering Platform** (monorepo : `ironbyte-engineering-platform`, GitHub : `https://github.com/ironbyte-it/ironbyte-engineering-platform.git`).

RÈGLE D'OR :
Je veux construire le reste du projet (notamment Docker, Kubernetes et les prochains microservices) **MANUELLEMENT étape par étape**. Ne crée pas tout d'un coup en arrière-plan sans m'expliquer : guide-moi pas à pas, explique chaque fichier et chaque décision technique, et écris un code propre conforme au Cahier Technique ci-dessous.

---
### 1. STRUCTURE DU MONOREPO
ironbyte-engineering-platform/
├── frontend/angular-app/                # Angular 21 + TypeScript 5.9 + SCSS + SSR (Express 5) + i18n (EN/FR) + Three.js + Vitest
├── backend/
│   ├── api-gateway/                     # [À FAIRE - Lot 1] Java 21 + Spring Cloud Gateway + Spring for GraphQL (:8080)
│   ├── auth-service/                    # [FAIT - Lot 1] Java 21 + Spring Boot 3.5 + PostgreSQL/H2 + Flyway + RS256 JWT + Redis + Kafka (:8081)
│   ├── portfolio-service/               # [À FAIRE - Lot 2] Python + FastAPI + Pydantic v2 + Alembic + PostgreSQL (:8001)
│   ├── blog-community-service/          # [À FAIRE - Lot 3] PHP 8.3 + Laravel 11 + PostgreSQL + Kafka (:8002)
│   ├── contact-notification-service/    # [À FAIRE - Lot 4] Java 21 + Spring Boot + PostgreSQL + Kafka (:8003)
│   ├── analytics-service/               # [À FAIRE - Lot 4] Python + FastAPI + PostgreSQL + Kafka (:8004)
│   └── media-service/                   # [À FAIRE - Lot 3] Python + FastAPI + MinIO / S3 (:8005)
├── infrastructure/
│   ├── docker-compose.yml               # [FAIT] Infra locale : PostgreSQL 17 (5433), Redis (6380), Kafka (9092), SILO (9000/9001)
│   ├── README.md                        # [FAIT] Documentation infra locale
│   ├── postgres/init/                   # [FAIT] Création des 6 bases + rôles
│   ├── kafka/                           # Conventions topics et DLT
│   └── kubernetes/                      # [À FAIRE - Lot 4] Manifests K8s
├── docs/
│   ├── architecture/                    # ARCHITECTURE.md, ADR, PROGRESS_REPORT.md
│   ├── security/                        # threat-model.md
│   ├── api/                             # Contrats REST/GraphQL & swagger-hub.html
│   └── technical-specification/         # Normes obligatoires
├── contracts/
│   └── events/                          # event-catalog.md
├── tests/
│   ├── integration/
│   └── e2e/
└── .github/workflows/frontend-ci.yml

---
### 2. ÉTAT ACTUEL DU PROJET (CE QUI EST DÉJÀ FAIT)
1. **Frontend (`frontend/angular-app/`)** :
   - Toutes les pages publiques (`/`, `/about`, `/skills`, `/projects`, `/projects/:slug`, `/blog`, `/blog/:slug`, `/community`, `/contact`, `/login`, `/register`) et l'espace Admin (`/admin/*` protégé par `AdminGuard`) existent et passent les tests Vitest.
   - Dettes Lot 0 déjà corrigées : page 404 (`NotFoundComponent`), validation stricte URL YouTube (`url-security.ts`), `ForumService` pour `/community`, endpoints `community` et `graphql` déclarés dans `environment*.ts`.
   - **Important :** `useApi` est encore à `false` dans `environment*.ts` (le frontend tourne encore en mode mock `localStorage` + `public/data/*.json`).

2. **Backend `auth-service` (`backend/auth-service/`)** :
   - Microservice Spring Boot 3.5 complet avec Maven Wrapper (`mvnw` / `mvnw.cmd`).
   - Flyway `V1__init_auth_schema.sql` (`users`, `refresh_tokens` hashés SHA-256).
   - Endpoints :
     - `POST /api/v1/auth/register` (201, rôle `USER` forcé, publie `auth.user.registered.v1` sur Kafka)
     - `POST /api/v1/auth/login` (200, BCrypt(12), JWT RS256 + cookie `HttpOnly` `refresh_token`, erreur générique `401 INVALID_CREDENTIALS` anti-énumération)
     - `POST /api/v1/auth/refresh` (200, rotation du refresh token + détection de réutilisation révoquant toute la `familyId`)
     - `POST /api/v1/auth/logout` (204, révocation Redis du `jti` + suppression cookie)
     - `GET /api/v1/auth/me` (200, ou 404 si absent)
     - `GET /api/v1/auth/.well-known/jwks.json` & `GET /.well-known/jwks.json`
     - `GET /health/live` & `GET /health/ready`
   - Swagger UI / OpenAPI 3 intégré (`OpenApiConfig.java`) :
     - Swagger `auth-service` : `http://localhost:8081/swagger-ui.html`
     - Hub multi-services Swagger : `http://localhost:8081/api-hub.html`
   - Profil `local` (`application-local.yml`) : permet de lancer sans Docker avec H2 (`MODE=PostgreSQL`), Kafka désactivé et un admin dev (`admin@portfolio.com` / `Admin@123`).
   - 10 tests unitaires passants (`JwtServiceTest`, `AuthServiceTest`, `AuthControllerTest`).

3. **Infrastructure locale (`infrastructure/`)** :
   - Docker Compose (`infrastructure/docker-compose.yml`, projet `ironbyte-local-infrastructure`) : PostgreSQL 17 (`localhost:5433`, 6 bases `auth_db`, `portfolio_db`, `blog_db`, `contact_db`, `analytics_db`, `media_db` + 6 rôles distincts), Redis 7 (`localhost:6380`), Kafka 4.1.1 KRaft (`localhost:9092`), MinIO/SILO (`http://localhost:9000` API / `http://localhost:9001` Console).
   - Documentation : `infrastructure/README.md` + `.env.example`.
   - `infrastructure/kubernetes/` reste à créer (Lot 4).

---
### 3. NORMES OBLIGATOIRES (CAHIER TECHNIQUE)
- **Database-per-Service strict :** chaque service a sa propre base (`auth_db`, `portfolio_db`, `blog_db`, `contact_db`, `analytics_db`, `media_db`). Zéro jointure inter-services. Migrations obligatoires (Flyway / Alembic / Laravel Migrations).
- **Contrats Frontend :** respecter exactement `frontend/angular-app/src/app/models/*.ts` (`Translatable = string | { fr, en }` stocké en JSONB).
- **Format d'erreur unifié (RFC 7807) :** `{ timestamp, status, error, code, message, path, details }`.
- **Sécurité :** JWT RS256 vérifiés via JWKS, Access Token 15 min, Refresh Token en cookie `HttpOnly; SameSite=Strict`, RBAC côté serveur, sanitization HTML/Markdown, zéro secret dans Git, ne jamais exposer d'ID internes ni révéler l'existence d'un email sur `/login` (toujours `401` générique sur login, `404` uniquement sur ressources authentifiées introuvables).
- **GraphQL BFF (sur `api-gateway`) :** Schema-First (`.graphqls`), `DataLoader` (anti-N+1), cache Redis, `maxQueryDepth = 6`, `maxQueryComplexity = 150`, introspection désactivée en prod.
- **Kafka :** topics `<domaine>.<entite>.<evenement>.v1`, enveloppe `{ eventId, eventType, occurredAt, correlationId, payload }`, consommateurs idempotents + Dead Letter Topic `.dlq`.
- **Qualité & DevOps :** `X-Correlation-ID` propagé partout, probes `/health/live` & `/health/ready`, tests unitaires + Testcontainers + Playwright.

---
### 4. CE QU'IL RESTE À FAIRE (PAR ORDRE DE PRIORITÉ)
1. **Fin Lot 0 (Frontend ↔ Auth réelle) :**
   - Créer `AuthInterceptor` Angular (`Authorization: Bearer <token>`, `withCredentials: true`, refresh auto sur `401`).
   - Mettre à jour `auth.service.ts` (Access Token en mémoire uniquement, appel réel `/login`, `/register`, `/refresh`, `/logout`, supprimer fallback admin local en prod).
   - Corriger `DataAccessHelper` (pas de fallback JSON silencieux en prod), CRUD Admin pour `SkillService`/`ExperienceService`, sécuriser SVG `ValueCard`, ajouter client GraphQL + ESLint + Playwright.
   - Ajouter protection timing attack (BCrypt factice si email absent) dans `auth-service`.
2. **Lot 1 : `backend/api-gateway`** (Spring Cloud Gateway + Spring for GraphQL `:8080`, validation JWKS, CORS, Rate Limiting Redis).
3. **Lot 2 : `backend/portfolio-service`** (FastAPI `:8001` + Alembic + `portfolio_db`) + premiers resolvers GraphQL.
4. **Lot 3 : `backend/blog-community-service`** (Laravel 11 `:8002` + `blog_db` + Kafka) et **`backend/media-service`** (FastAPI `:8005` + MinIO).
5. **Lot 4 : `backend/contact-notification-service`** (Spring Boot `:8003` + Kafka Consumer) et **`backend/analytics-service`** (FastAPI `:8004` + Kafka Consumer).
6. **Infra Manuelle :** écrire pas à pas `Dockerfile`s, `docker-compose.yml`, manifests `infrastructure/kubernetes/`, et pipelines `.github/workflows/`.

Quand je te demande de continuer, commence par m'expliquer le plan de l'étape suivante et guide-moi fichier par fichier.
```

---

## 2. Commandes pour lancer manuellement en local (sans Docker)

### Backend `auth-service` (`http://localhost:8081`)
> **Prérequis :** JDK 21 ou 23 (`C:\Program Files\Java\jdk-23`) — Maven Wrapper (`mvnw.cmd`) est inclus dans `backend/auth-service`.

#### Mode autonome rapide (base H2 en mémoire, zéro config externe)
```powershell
cd backend\auth-service
$env:JAVA_HOME = "C:\Program Files\Java\jdk-23"
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```

#### Mode PostgreSQL local (infra Docker active)
```powershell
cd backend\auth-service
$env:JAVA_HOME = "C:\Program Files\Java\jdk-23"
$env:SPRING_PROFILES_ACTIVE = "infra"
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5433/auth_db"
$env:SPRING_DATASOURCE_USERNAME = "auth_user"
$env:SPRING_DATASOURCE_PASSWORD = "<AUTH_DB_PASSWORD>"
$env:SPRING_DATA_REDIS_HOST = "localhost"
$env:SPRING_DATA_REDIS_PORT = "6380"
$env:SPRING_DATA_REDIS_PASSWORD = "<REDIS_PASSWORD>"
$env:SPRING_KAFKA_BOOTSTRAP_SERVERS = "localhost:9092"
$env:APP_KAFKA_ENABLED = "true"
.\mvnw.cmd spring-boot:run
```

### Frontend Angular (`http://localhost:4200`)
```powershell
cd frontend\angular-app
npm start
```

### Interfaces de test (Swagger UI)
- **Swagger UI `auth-service` :** http://localhost:8081/swagger-ui.html
- **Multi-Service Swagger Hub :** http://localhost:8081/api-hub.html
- **OpenAPI JSON :** http://localhost:8081/v3/api-docs
- **Health probes :** http://localhost:8081/health/live et http://localhost:8081/health/ready
- **Admin dev par défaut (profil `local`) :** `admin@portfolio.com` / `Admin@123`