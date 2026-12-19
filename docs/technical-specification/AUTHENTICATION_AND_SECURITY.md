# Authentication, Security & Environment Architecture

> **Project:** IronByte Engineering Platform  
> **Scope:** Frontend (`frontend/angular-app`) & Auth Service (`backend/auth-service`)  
> **Status Distinction:** Every section explicitly separates **Implemented** features from **Planned** features.

---

## 1. Environment Configuration (`development` / `testing` / `production`)

### Implemented
Angular builds explicitly select an environment file via `frontend/angular-app/angular.json`:

| Configuration | Environment File | `useApi` | `useAuthApi` | `enableDemoAuth` | `allowLocalFallback` |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `production` (default build) | `src/environments/environment.ts` | `true` | `true` | `false` | `false` |
| `development` (`ng serve`) | `src/environments/environment.development.ts` | `false` | `false` | `true` | `true` |
| `testing` (`ng test`) | `src/environments/environment.testing.ts` | `false` | `false` | `true` | `false` |

Startup validation (`validateEnvironment()` in `src/environments/environment.validator.ts`) runs inside `provideAppInitializer` in `app.config.ts` and throws immediately if a production configuration enables `enableDemoAuth`, `allowLocalFallback`, non-empty `demoProviders`, `useApi=false`, `useAuthApi=false`, or non-HTTPS URLs.

Backend Spring profiles (`backend/auth-service/src/main/resources/`):

| Spring Profile | Purpose | Database | RSA Keys | Swagger UI | Cookies |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `local` | Standalone local dev without Docker/Postgres | H2 (`MODE=PostgreSQL`) | Ephemeral dev RSA-2048 | Enabled | `Secure=false`, `SameSite=Lax` |
| `test` | Automated unit/integration tests | H2 (`auth_test_db`) | Ephemeral test RSA-2048 | Default | `Secure=false`, `SameSite=Lax` |
| *(default/`dev`)* | Local Postgres/Redis/Kafka | PostgreSQL (`localhost:5432`) | Ephemeral or PEM | Enabled | `Secure=false`, `SameSite=Strict` |
| `prod` | Production deployment (`application-prod.yml`) | External PostgreSQL (required) | External PEM keys (required) | Disabled | `Secure=true`, `SameSite=Strict` |

`ProductionSecurityValidator` runs on `@PostConstruct` when the `prod` profile is active and fails startup if database credentials are missing or equal to dev placeholders, if `auto-generate-dev-keys` is `true`, if PEM keys are absent, if `cookie.secure` is `false`, if `bootstrap-admin` is enabled, or if CORS origins contain `*` or non-HTTPS URLs.

---

## 2. Development & Demo Authentication Workflow (Implemented)

- Demo credentials and mock login/register logic are isolated in `src/app/core/auth/demo-auth.provider.ts` and seeded exclusively inside `environment.development.ts` (`admin@portfolio.com` / `Admin@123`) and `environment.testing.ts` (`test-admin@portfolio.local` / `TestAdmin@123`, `test-user@portfolio.local` / `TestUser@123`).
- `environment.ts` (production) sets `demoProviders: []` and does **not** import `demo-auth.provider.ts`, so demo credentials are excluded from production bundles.
- Registered demo profiles persist only non-sensitive metadata (`id`, `username`, `email`, `role`) in `localStorage`; password verifiers remain strictly in memory (`Map`), and **no plaintext passwords are ever stored in `localStorage` or `sessionStorage`**.
- The demo credentials hint in `login.html` / `register.html` renders only when `authService.isDemoModeEnabled` is `true`.

---

## 3. Real Backend Authentication Workflow & Token Lifecycle (Implemented)

### Token Lifecycle
1. **Login / Register (`POST /api/v1/auth/login`, `POST /api/v1/auth/register`):**
   - `AuthService` sends `{ withCredentials: true }`.
   - Backend hashes/verifies passwords with **BCrypt (cost 12)**, executes a dummy BCrypt comparison when an email does not exist (constant-time anti-enumeration), and always forces `Role.USER` on `/register`.
   - Backend returns `AuthResponse` (`user`, `accessToken`, `tokenType: "Bearer"`, `expiresIn: 900`) and sets an **`HttpOnly` `refresh_token` cookie** (`Path=/api/v1/auth`).
   - Angular stores `accessToken` **in memory only** (`AuthService.accessToken`), never in `localStorage` or `sessionStorage`.
2. **Session Restore on Reload:**
   - On browser startup, `provideAppInitializer` calls `authService.restoreSession()`, which sends `POST /api/v1/auth/refresh` with `withCredentials: true` and `SKIP_AUTH_INTERCEPTOR = true`.
3. **Protected API Calls (`authInterceptor`):**
   - `authInterceptor` (`src/app/core/interceptors/auth.interceptor.ts`) intercepts only requests targeting `environment.apiGatewayUrl` or `environment.authApiUrl` (local `./data/*.json` and `./i18n/*.json` are untouched).
   - Attaches `withCredentials: true` and `Authorization: Bearer <accessToken>` (skipped on `/auth/login`, `/auth/register`, `/auth/refresh`, `/auth/logout`).
4. **Refresh Token Rotation & Concurrency Safety:**
   - On `401 Unauthorized` from a non-auth endpoint, `authInterceptor` calls `authService.refreshAccessToken()`, which uses a shared single-flight `refreshInFlight$` (`shareReplay(1)` + `finalize`) so concurrent `401` responses trigger only one `/auth/refresh` request, then retries the original request once with `SKIP_AUTH_INTERCEPTOR = true`.
   - Backend validates the SHA-256 hash of `refresh_token` in PostgreSQL, rotates the token, and **revokes the entire `familyId` if a previously rotated/revoked token is reused**.
5. **Logout & Revocation (`POST /api/v1/auth/logout`):**
   - Angular clears in-memory `accessToken` and `currentUser$`, and sends `POST /api/v1/auth/logout` with `withCredentials: true` and `Authorization: Bearer <token>`.
   - Backend revokes the refresh token in PostgreSQL, blacklists the access token's `jti` in Redis (with an in-memory fallback store in `local` profile), and clears the `refresh_token` cookie.

### CORS, Cookie & CSRF Considerations
- Stateless `Authorization: Bearer` headers are immune to CSRF.
- Cookie-authenticated endpoints (`/auth/refresh`, `/auth/logout`) rely on `HttpOnly`, `SameSite=Strict` (in `prod`; `Lax` in `local`), `Secure=true` (in `prod`), `Path=/api/v1/auth`, and explicit CORS origin allowlists (`allowCredentials: true`, never `*`).

---

## 4. Authorization & XSS Protection (Implemented vs Planned)

### Implemented
- **Frontend Guards (`AdminGuard`):** UX navigation convenience only (`src/app/core/guards/admin-guard.ts`).
- **Backend RBAC (`auth-service`):**
  - `SecurityConfig` restricts `/api/v1/auth/admin/**` and `/actuator/**` (other than `/actuator/health/**` and `/actuator/info`) to `hasRole("ADMIN")`.
  - `AdminUserController` (`/api/v1/auth/admin/users`, `/{id}/role`, `/{id}/status`) enforces `@PreAuthorize("hasRole('ADMIN')")`.
  - Unauthenticated requests receive `401 UNAUTHORIZED`; authenticated `ROLE_USER` requests to admin routes receive `403 ACCESS_DENIED`.
- **SVG & URL XSS Prevention:**
  - `bypassSecurityTrustHtml` was removed from `HomeComponent`, `SkillsComponent`, and `AdminHomeComponent`.
  - Dynamic SVG icons pass through `parseSafeSvg()` / `sanitizeSvgMarkup()` (`src/app/core/utils/svg-security.ts`) and render declaratively via `<app-safe-svg-icon>` (`SafeSvgIconComponent`) using strict allowlisted geometric SVG tags and attributes.
  - YouTube and external links remain validated via `src/app/core/utils/url-security.ts`.
- **API Error Handling (`DataAccessHelper` & `ProfileService` / sibling services):**
  - Failed API mutations (`PUT`/`POST`/`DELETE`) no longer write unsaved changes to `localStorage` or `BehaviorSubject` and surface normalized `ApiOperationError` states (`loading`, `success`, `error`).
  - `AdminLayoutComponent` displays a live indicator (`Live API`, `Mock Mode`, or `Mock Fallback`).

### Planned (Not Yet Implemented)
- `api-gateway` (`Spring Cloud Gateway` + `Spring for GraphQL`) to validate JWTs via `auth-service`'s `/.well-known/jwks.json`, enforce rate limiting, and route `/api/v1/*` + `/graphql`.
- Domain microservices (`portfolio-service`, `blog-community-service`, `media-service`, `contact-notification-service`, `analytics-service`) and server-side RBAC on their respective endpoints.

---

## 5. Local Development Setup

### Backend (`auth-service` on `:8081`)
```powershell
cd backend\auth-service
$env:JAVA_HOME = "C:\Program Files\Java\jdk-23"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```
- Swagger UI: `http://localhost:8081/swagger-ui.html`
- Swagger Multi-Service Hub: `http://localhost:8081/api-hub.html`
- To test real Auth from Angular dev without `api-gateway`, temporarily set `useAuthApi: true` in `environment.development.ts` (keep `useApi: false` until other microservices exist).

### Frontend (`angular-app` on `:4200`)
```powershell
cd frontend\angular-app
npm start
```

---

## 6. Production Preparation Checklist

- [ ] Supply `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD` via Kubernetes Secrets / Vault.
- [ ] Generate RSA-2048/4096 PKCS#8 private and X.509 public PEM keys and set `APP_JWT_PRIVATE_KEY_PEM` / `APP_JWT_PUBLIC_KEY_PEM` (or `*_PATH`).
- [ ] Start `auth-service` with `SPRING_PROFILES_ACTIVE=prod` (enforces `auto-generate-dev-keys=false`, `cookie.secure=true`, `SameSite=Strict`, disables Swagger UI and `bootstrap-admin`).
- [ ] Configure `APP_CORS_ALLOWED_ORIGINS` with exact `https://` frontend origins (no `*`, no `localhost`).
- [ ] Deploy Redis for `jti` token revocation and Kafka for `auth.user.registered.v1` events.
- [ ] Build Angular with `ng build --configuration production` (uses `environment.ts` with `useApi=true`, `useAuthApi=true`, `enableDemoAuth=false`, `demoProviders=[]`).
- [ ] Deploy `api-gateway` and remaining backend microservices before routing live traffic.
