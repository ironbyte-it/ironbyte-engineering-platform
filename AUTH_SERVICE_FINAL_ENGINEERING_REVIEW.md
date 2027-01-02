# Auth Service — Final Engineering Remediation Review

- **Repository:** `ironbyte-it/ironbyte-engineering-platform`
- **Base inspected:** local `main` at commit `f25ad2546d491ae5802f8b49658527f30ec963e0`
- **Scope:** `backend/auth-service`, `backend/api-gateway`, `frontend/angular-app`, `.github/workflows`, PostgreSQL migrations
- **Change state:** remediation edits were committed and pushed on branch `fix/auth-service-final-remediation` (commit `8c42e9c`) after explicit user authorization. The pre-existing untracked file `audit-files-dump.txt` was not touched or committed.
- **Evidence basis:** actual local test/build runs, local Docker builds and probes, local PostgreSQL plans/migrations, local benchmark runs, local Trivy 0.77.0 scans, and GitHub Actions runs on `main`. Production infrastructure and credentials were not available and were not invented.

---

## 1. Issues discovered

### CI / delivery
- Feature/fix branch pushes triggered both `push` and `pull_request` CI runs for the same commit, producing duplicate executions.
- CI workflows had no concurrency group, so superseded pushes on the same PR could keep running.
- Workflows lacked explicit least-privilege `permissions`.
- The API Gateway `Dockerfile` had no `EXPOSE` and no `HEALTHCHECK`, although the gateway already exposes `/health/live` and `/health/ready`.

### Database
- `users` had a redundant ordinary index `idx_users_email` duplicating the unique constraint index `uq_users_email` (already removed by applied migration `V2`; left untouched).
- Repository lookups used case-insensitive JPQL (`findByEmailIgnoreCase` / `existsByEmailIgnoreCase`), which generates `upper(email) = upper(?)` in PostgreSQL and cannot use the unique index on `email`: `EXPLAIN (ANALYZE, BUFFERS)` showed a sequential scan over 50,000 rows (~65 ms).
- `refresh_tokens` revocation queries filter by `(user_id, revoked)` and `(family_id, revoked)`, while the existing indexes were single-column; plans scanned ~1,001 rows to update 1 row.
- Email normalization was not enforced in the database: an uppercase legacy row could bypass exact-match lookups if the application switched to normalized equality without data cleanup plus a constraint.

### Security / configuration
- `AuthService.enforceAccountLoginRateLimit()` parsed rate-limit configuration from raw strings and silently fell back to `10` on invalid values; values `<= 0` disabled the check. Invalid security configuration could therefore start silently.
- Forwarded-header proxy parsing could silently ignore malformed trusted-proxy entries; forwarded headers had to be explicitly distrusted unless the peer is a trusted proxy.
- `RateLimitService.tryConsume` did not reject non-positive limits/windows defensively and could treat a null Redis script result ambiguously; Redis failure behaviour needed explicit fail-closed coverage.
- `JwtService.parseAndValidate` did not require the JWT `kid` header to match the active key id.
- Disabled-account login did not always spend the same BCrypt work as an unknown-account login, and registration/rate-limit logs could include the email address (or an exception stack trace on account rate-limit store failure).
- Production configuration/validator gaps: `baseline-on-migrate` was not explicitly disabled in both base and prod configuration; prod actuator exposure/Swagger disabling, health-detail hiding, Flyway/DDL safeguards, and cookie `SameSite=Strict` were not all enforced by `ProductionSecurityValidator`.

### Performance
- The JWT filter already used a Caffeine user-state cache, but Caffeine statistics were not enabled (`recordStats()` missing), so hit/miss metrics could not be observed.
- Even with the auth cache hit, `GET /api/v1/auth/me` called `userRepository.findById()` on every request just to build the profile DTO, adding one DB query per authenticated profile request.

### Frontend authentication review
- No application-code vulnerability was found requiring a change: access token is held in memory only, refresh token is in an HttpOnly cookie, CSRF header is sent on refresh/logout/restore, refresh is deduplicated, the interceptor does not loop on external origins or failed refresh, logout clears state even on failure, production environment URLs are HTTPS and `validateEnvironment` enforces prod rules.
- Regression tests covering those behaviours were missing and were added.

### Dependencies / supply chain
- Latest `main` CI scans were green, but the local working tree needed its own dependency and image scan evidence.
- 19 Dependabot PRs are open on the repository, mostly major-version upgrades (Angular 22, TypeScript 7, jjwt 0.13, Node 26, Temurin 25, Maven wrapper/actions bumps); none were merged automatically because major upgrades require compatibility validation.

---

## 2. Root cause of each issue

| Issue | Root cause |
|---|---|
| Duplicate CI runs | Every branch push matched `on.push` without branch filtering, in addition to the `pull_request` trigger. |
| Queued/in-progress concern on latest `main` | Runner scheduling latency, not a failing job. Latest `main` runs for all inspected workflows are completed with conclusion `success`. |
| Redundant email index | `V1` created both `CONSTRAINT uq_users_email UNIQUE (email)` and `idx_users_email`; `V2` dropped the ordinary index. |
| Sequential scan on email lookup | `IgnoreCase` JPQL translated to `upper(email) = upper(?)`, a non-sargable expression for the plain `email` unique index. |
| Broadcast index scans on revocation | `revokeAllForUser` / `revokeFamily` filter on a second column (`revoked = false`) not present in the single-column indexes. |
| Silent rate-limit fallback / disablement | Configuration was read as strings inside the service with `try/catch` defaulting to 10 and `<= 0` treated as disabled instead of rejected at startup. |
| Proxy spoofing surface | Trusted-proxy configuration was parsed leniently and invalid values could be ignored rather than failing startup. |
| JWT key confusion | Token validation verified signature/issuer/expiry but did not assert the header `kid` equals the active provider key id. |
| Timing / log leakage | Disabled-user path returned before BCrypt comparison; registration and account-limit failure logs included email / stack trace. |
| Missing DB query on `/me` | Profile endpoint used repository lookup independently of the JWT user-state cache, even though the cached state was already loaded on every authenticated request. |
| Missing cache metrics | `CacheConfig` built Caffeine without `.recordStats()`. |
| Gateway container operability | `Dockerfile` omitted `EXPOSE`/`HEALTHCHECK` despite existing health endpoints. |

---

## 3. Files changed

All paths below are relative to the repository root. 30 modified files + 4 new files = 34 remediation files, plus this review document (35 files in commit `8c42e9c`).

### GitHub Actions (5 modified)
- `.github/workflows/backend-ci.yml`
- `.github/workflows/api-gateway-ci.yml`
- `.github/workflows/frontend-ci.yml`
- `.github/workflows/security-scan.yml`
- `.github/workflows/codeql.yml`

Changes: `push` limited to `[main, develop]` (feature branches validated via `pull_request`), concurrency group added (cancel superseded PR runs), explicit `permissions: contents: read` on CI/security workflows.

### Docker (1 modified)
- `backend/api-gateway/Dockerfile` — added `EXPOSE 8080` and `/health/live` `HEALTHCHECK`.

### Auth service main code (11 modified + 2 new)
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/config/AdminBootstrapInitializer.java`
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/config/CacheConfig.java`
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/config/ProductionSecurityValidator.java`
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/config/RateLimitProperties.java` **(new)**
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/config/SecurityConfig.java`
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/repository/UserRepository.java`
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/security/AuthRateLimitFilter.java`
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/security/ClientIpResolver.java`
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/security/JwtService.java`
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/security/RateLimitService.java`
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/security/TrustedProxy.java` **(new)**
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/service/AuthService.java`
- `backend/auth-service/src/main/java/com/engineeringportfolio/auth/service/UserCacheService.java`

### Auth service configuration / migration (2 modified + 1 new)
- `backend/auth-service/src/main/resources/application.yml`
- `backend/auth-service/src/main/resources/application-prod.yml`
- `backend/auth-service/src/main/resources/db/migration/V3__optimize_auth_lookup_indexes.sql` **(new; V1/V2 untouched)**

### Auth service tests (9 modified + 1 new)
- `backend/auth-service/src/test/java/com/engineeringportfolio/auth/AuthSecurityIntegrationTest.java`
- `backend/auth-service/src/test/java/com/engineeringportfolio/auth/config/AdminBootstrapInitializerTest.java`
- `backend/auth-service/src/test/java/com/engineeringportfolio/auth/config/ProductionSecurityValidatorTest.java`
- `backend/auth-service/src/test/java/com/engineeringportfolio/auth/config/RateLimitPropertiesTest.java` **(new)**
- `backend/auth-service/src/test/java/com/engineeringportfolio/auth/controller/AuthControllerTest.java`
- `backend/auth-service/src/test/java/com/engineeringportfolio/auth/security/AuthRateLimitFilterTest.java`
- `backend/auth-service/src/test/java/com/engineeringportfolio/auth/security/ClientIpResolverTest.java`
- `backend/auth-service/src/test/java/com/engineeringportfolio/auth/security/JwtServiceSecurityTest.java`
- `backend/auth-service/src/test/java/com/engineeringportfolio/auth/security/RateLimitServiceTest.java`
- `backend/auth-service/src/test/java/com/engineeringportfolio/auth/service/AuthServiceTest.java`

### Frontend tests (2 modified)
- `frontend/angular-app/src/app/core/interceptors/auth.interceptor.spec.ts`
- `frontend/angular-app/src/app/data-access/auth.service.spec.ts`

---

## 4. Security improvements

- **Validated typed rate-limit configuration:** `RateLimitProperties` (`@ConfigurationProperties(prefix="app.rate-limit")`, `@Validated`) rejects zero/negative/non-numeric limits, blank/invalid/wildcard `/0` trusted proxies, and `trust-forwarded-headers=true` with an empty trusted-proxy list at startup. Existing YAML/env property names were preserved.
- **Strict trusted-proxy handling:** `TrustedProxy` parses CIDRs strictly and rejects malformed entries; `ClientIpResolver` only trusts forwarded headers when the peer is in the trusted proxy list, walks the trusted chain, rejects spoofed/oversized/malformed headers, and falls back safely. 9 tests cover spoofing, multi-proxy, invalid CIDR, oversized header, and untrusted-peer cases.
- **Fail-closed rate limiting:** `RateLimitService` rejects non-positive limits/windows, fails closed when Redis errors or returns null, and `AuthService` propagates `RateLimitStoreUnavailableException` rather than disabling protection. Shared Redis Lua counter namespace is tested across two service instances using a shared counter; see remaining risks for real two-instance infrastructure validation.
- **JWT hardening:** tokens must carry a `kid` matching the active key provider key id; signature, RS256 algorithm, issuer, expiry, and `jti` remain enforced.
- **Timing and logging:** BCrypt `matches` always runs for disabled accounts (same work as unknown accounts); registration log no longer contains email; account rate-limit failure log no longer includes email or exception stack trace.
- **Production config enforcement:** `application.yml` sets `spring.flyway.baseline-on-migrate: false`; `application-prod.yml` explicitly enables Flyway, disables baseline, forces `ddl-auto: validate`, disables Swagger/OpenAPI, exposes only actuator `health,info`, sets health `show-details: never`, and requires externally supplied datasource/Redis/Kafka/JWT/CORS values. `ProductionSecurityValidator` rejects incomplete/insecure production config (auto-generated JWT keys, dev DB credentials, non-HTTPS/loopback issuer or Kafka, insecure/wildcard CORS, insecure/non-Strict cookies, Flyway disabled/baseline-on-migrate, non-validate DDL, Swagger enabled, health details exposed, wildcard actuator exposure).
- **Cookies/CORS/Swagger/actuator:** prod cookies `Secure`, `HttpOnly`, `SameSite=Strict`; explicit trusted CORS origins; Swagger disabled in prod; actuator reduced in prod.
- **Cache eviction preserved:** role changes and disablement still revoke refresh tokens and evict the user cache; access-token revocation remains Redis-backed and fail-closed (not cached).

---

## 5. Database indexing decisions

### Existing schema before remediation (from `V1` + applied `V2`)
- `users`: primary key, unique constraint/index `uq_users_email` on `email`, check `chk_users_role`; `V1` also created redundant `idx_users_email`, dropped by already-applied `V2`.
- `refresh_tokens`: primary key, unique constraint/index `uq_refresh_tokens_hash` on `token_hash`, `idx_refresh_tokens_user_id`, `idx_refresh_tokens_family_id`, `idx_refresh_tokens_expires_at`.

### Migration `V3__optimize_auth_lookup_indexes.sql` (new; V1/V2 unmodified)
1. Normalizes legacy uppercase emails: `UPDATE users SET email = lower(email) WHERE email <> lower(email);`
2. Adds `CHECK (email = lower(email))` (`chk_users_email_normalized`) so exact-match lookups and DB uniqueness stay case-insensitive.
3. Drops redundant single-column indexes `idx_refresh_tokens_user_id` and `idx_refresh_tokens_family_id`.
4. Creates composite indexes:
   - `idx_refresh_tokens_user_revoked (user_id, revoked)` for user token revocation / active token queries.
   - `idx_refresh_tokens_family_revoked (family_id, revoked)` for family revocation.
5. Keeps `uq_refresh_tokens_hash` (token refresh lookup) and `idx_refresh_tokens_expires_at` (expired-token cleanup); plans confirm both are used and neither was changed.
6. H2 compatibility: plain composite indexes (no partial indexes); `V3` avoids PostgreSQL-only partial predicates because tests run on H2.

### Application lookup change
- `UserRepository` now uses exact `findByEmail` / `existsByEmail` instead of `*IgnoreCase`.
- `AuthService` normalizes registration/login emails with `trim().toLowerCase()` before lookup and storage; `AdminBootstrapInitializer` does the same. This keeps case-insensitive uniqueness while allowing the unique index to be used.
- Legacy rows that differ only by case cause `V3` to fail loudly on `uq_users_email` rather than silently deleting/merging accounts.

### Real PostgreSQL migration verification (local PostgreSQL 17.12)
- **Fresh database:** `V1 → V2 → V3` applied successfully; expected indexes present (`users`: pkey + `uq_users_email`; `refresh_tokens`: pkey, `uq_refresh_tokens_hash`, `idx_refresh_tokens_expires_at`, `idx_refresh_tokens_family_revoked`, `idx_refresh_tokens_user_revoked`).
- **Previous schema (V1+V2) with legacy row `Legacy.User@Example.com`:** `V3` normalized it to `legacy.user@example.com`; uppercase insert rejected by `chk_users_email_normalized`; data preserved.
- **Legacy case-duplicate rows:** migration fails loudly on `uq_users_email` (intentional; manual reconciliation required).
- **Real auth-service container:** started from previous schema state and Flyway migrated `1 → 2 → 3` successfully; container now runs with Flyway at v3.

---

## 6. Before/after query plans

Environment: local Docker PostgreSQL **17.12**, synthetic `auth_perf` database: 50,000 users, ~61,000 refresh tokens (10,000 expired), user `123` with 1,001 tokens (1 active), family `fam-123` with 1,001 tokens. Plans captured with `EXPLAIN (ANALYZE, BUFFERS)`. These are local synthetic measurements, not production data.

| Query | Before | After | Notes |
|---|---|---|---|
| `upper(email) = upper(?)` (JPA IgnoreCase) | Seq Scan on `users`, 49,999 rows filtered out, Execution **64.826 ms**, Planning 5.211 ms | Seq Scan still (expression is non-sargable), Execution **58.189 ms**, Planning 4.008 ms | Reason to switch repository to exact normalized lookup. |
| Exact `email = ?` | Index Scan using `uq_users_email`, Execution **0.135 ms** | Index Scan using `uq_users_email`, Execution **0.495 ms** | Both use unique index; sub-millisecond local variance. |
| `token_hash = ?` | Index Scan using `uq_refresh_tokens_hash`, Execution **0.188 ms** | Index Scan using `uq_refresh_tokens_hash`, Execution **0.152 ms** | Unique hash index already appropriate. |
| `UPDATE refresh_tokens SET revoked=true WHERE user_id=123 AND revoked=false` | Bitmap Index Scan on `idx_refresh_tokens_user_id` scanning 1,002 index rows / 1,001 heap rows; Execution **2.806 ms**; 1,001 rows removed | Bitmap Index Scan on `idx_refresh_tokens_user_revoked`; index condition uses both columns, returns 1 row; Execution **1.309 ms** | Composite index removes wide scan of revoked rows. |
| `UPDATE refresh_tokens SET revoked=true WHERE family_id='fam-123' AND revoked=false` | Bitmap Index Scan on `idx_refresh_tokens_family_id` scanning 1,002 rows / 1,000 rows removed; Execution **0.785 ms** | Bitmap Index Scan on `idx_refresh_tokens_family_revoked`; returns 1 row; Execution **0.387 ms** | Composite index beneficial for family revocation. |
| `DELETE FROM refresh_tokens WHERE expires_at < NOW()` | Bitmap Index Scan on `idx_refresh_tokens_expires_at`, 10,000 rows; Execution **20.564 ms** | Same index and plan, 10,000 rows; Execution **18.230 ms** | No index change needed; batch cleanup still recommended for large deletes. |

Buffer evidence recorded in local plan logs: the `upper(email)` scan read on the order of ~1,020 shared buffers; exact email and token-hash index scans hit ~4 buffers. Plans are saved at `%TEMP%\opencode\explain-before.txt` and `explain-after.txt`.

---

## 7. Performance benchmarks

**Label: local/test environment only — not production measurements.** Auth-service JAR run on Windows JDK 21 against local Docker PostgreSQL 17.12 (`auth_db`), Docker Redis 7, Docker Kafka; rate limits relaxed to large values for the disposable benchmark instance; synthetic benchmark account created at runtime. Numbers are single-run local values and should not be treated as production SLOs. The benchmark script and raw JSON are local temp artifacts (`bench_auth.mjs`, `bench-results.json`, `bench-results-before-meopt.json`).

### Measured optimization: serve `/me` profile from the existing user cache
The JWT filter already loaded `CachedUserState` from Caffeine on every authenticated request. `GET /api/v1/auth/me` previously performed a second database `findById` per request. `UserCacheService` now caches the profile fields (`username`, `email`, `avatarUrl`) alongside id/role/enabled, and `AuthService.getCurrentUser` reads from that cache; role/status updates still evict the entry and redisable/role changes remain enforced by the filter.

| Metric (local/test) | `/me` concurrent before (500 requests, concurrency 10) | `/me` concurrent after (500 requests, concurrency 10) |
|---|---|---|
| Success | 500 / 500 | 500 / 500 |
| Average latency | 35.53 ms | **25.98 ms** |
| P50 latency | 32.65 ms | 24.58 ms |
| P95 latency | 59.19 ms | **41.88 ms** |
| P99 latency | 87.43 ms | 62.10 ms |
| Throughput | 274.06 req/s | **375.88 req/s** |
| DB table index scans delta | 322 | **0** |
| DB row inserts / updates delta | 0 / 0 | 0 / 0 |
| `xact_commit` delta | 375 | 7 |
| Cache lookup hits during 700 benchmark `/me` requests | 702 hits / 0 misses | **1,402 hits / 0 misses** |

Sequential `/me` run (200 requests): before avg 10.84 ms, P95 16.63 ms, throughput 92.21 req/s, `idx_scan` delta 194; after avg 11.62 ms, P95 22.00 ms, throughput 86.08 req/s, `idx_scan` delta 36. Sequential-phase PostgreSQL cumulative statistics showed residual delayed flush from the preceding refresh phase; the concurrent phase cleanly showed 0 scans and 0 row writes after the cache change. No claim is made that sequential latency improved; the measurable change is removal of the per-request profile DB query and lower latency/throughput gain under concurrency.

### Final benchmark summary (working tree, local/test, single run)

| Endpoint / scenario | Requests | Avg ms | P95 ms | P99 ms | Throughput req/s | DB deltas (idx scans / inserts / updates) |
|---|---:|---:|---:|---:|---:|---|
| Login sequential | 30 | 499.79 | 740.10 | 772.15 | 2.00 | 56 / 28 / 0 |
| Login concurrency 4 | 40 | 445.10 | 597.64 | 604.45 | 8.98 | 76 / 38 / 0 |
| Refresh sequential | 40 | 50.48 | 85.05 | 102.57 | 19.81 | 122 / 32 / 29 |
| Refresh concurrency 12 | 12 | 130.96 | 190.75 | 190.75 | 61.79 | 50 / 10 / 10 |
| `/me` sequential | 200 | 11.62 | 22.00 | 50.88 | 86.08 | 36 / 12 / 12 (stats lag noted above) |
| `/me` concurrency 10 | 500 | 25.98 | 41.88 | 62.10 | 375.88 | 0 / 0 / 0 |
| Logout sequential | 20 | 50.67 | 81.58 | 112.86 | 19.74 | 10 / 0 / 4 |

- All responses in phases returned expected status (`200` login/refresh/`/me`, `204` logout); access token after logout returned `401`.
- **CPU / memory:** JVM heap from Actuator after run: 76,532,200 bytes (~73.0 MiB), max heap 2,105,540,606 bytes; `process.cpu.usage` after run ≈ 0.137 (Actuator ratio). `process.memory.rss`/`vss` were not exposed by this Spring Boot Actuator metric set locally, so OS RSS is not claimed.
- **HikariCP:** max 10, active 0, idle 7, pending 0, acquire count 881 (total acquire time 0.875 s, max 0.088 s), connection timeout count 0.
- **Cache:** `cache.gets` hit 1,457 / miss 1 for the benchmark run; 700 `/me` requests produced 1,402 hits / 0 misses; cache size 1 at end. `cache.puts` reports 0 because Caffeine's stats do not expose put count; hits/misses/size are the authoritative indicators.
- **Timing uniformity (local, 10 samples each):** known account + wrong password avg 364.52 ms (P50 335.86, P95 464.53); unknown account avg 396.36 ms (P50 360.85, P95 615.43). Both paths spend BCrypt work; local sample size is small/noisy and strict timing equivalence is not claimed — production measurement under stable hardware is required.
- **Login/refresh/logout before/after:** no code optimization was applied to those paths in this remediation beyond prior cache/index work; single-run local values vary run-to-run (for example the earlier run measured login sequential avg 531.25 ms / P95 792.72 ms, refresh sequential avg 48.36 ms), so no before/after improvement is claimed for them. Database index improvements for revocation/token lookup are evidenced by the query plans in section 6.

---

## 8. Test results

All commands below were run locally and produced the stated results.

| Component | Command | Actual result |
|---|---|---|
| Auth service | `backend/auth-service: .\mvnw.cmd -B verify` (JDK 21) | **BUILD SUCCESS**; **111 tests, 0 failures, 0 errors, 0 skipped** (17 test source files); jar built |
| API Gateway | `backend/api-gateway: .\mvnw.cmd -B verify` (JDK 21) | **BUILD SUCCESS**; **139 tests, 0 failures, 0 errors, 0 skipped** (17 test source files) |
| Frontend tests | `frontend/angular-app: npx ng test --watch=false` | **39 test files passed (39), 69 tests passed (69)** |
| Frontend build | `frontend/angular-app: npm run build` | **Success**, SSR bundle generated; one non-fatal style budget warning: `home.scss` 8.90 kB exceeds 6.00 kB budget by 2.90 kB |
| Frontend production audit | `frontend/angular-app: npm audit --omit=dev --audit-level=high` | **found 0 vulnerabilities** |
| Migrations | Local PostgreSQL 17.12 fresh + previous-schema tests; real auth container restart | Fresh `V1→V2→V3` OK; legacy mixed-case normalized with constraint; case-duplicate fails loudly; container migrated `1→2→3` |

Logs saved locally under `%TEMP%\opencode\` (`auth-mvn-verify.log`, `gateway-mvn-verify.log`, `frontend-test-final.log`, `frontend-build.log`, `npm-audit-prod.log`).

### Regression coverage added/expanded (Task 6)
- Duplicate email rejection; case-insensitive uniqueness with normalized exact lookup.
- Invalid credentials generic 401; disabled account login encrypted-work parity and generic failure.
- Login rate limit by IP across accounts; login rate limit by account; 429 after configured attempts.
- Redis outage / missing template / null script result fail-closed; non-positive limit fails closed; shared Redis counter across two service instances (shared counter test).
- Refresh token rotation; reuse detection revokes family; expired token rejected/marked revoked.
- Logout revokes refresh token and access token (`jti`); access token rejected afterwards.
- Role change revokes refresh tokens, evicts cache, invalidates old access token; account disablement revokes refresh tokens and blocks login/access.
- CSRF token required and Origin validation on refresh; cookie attributes (`HttpOnly`, `Path=/api/v1/auth`, same-site configuration) checked.
- JWT signature, RS256 algorithm, issuer, expiration, missing `jti`, missing/wrong `kid` validation.
- Admin endpoint authorization: unauthenticated 401, ordinary user denied, admin allowed.
- RateLimitProperties binding/startup rejection tests; TrustedProxy/ClientIpResolver spoofing tests; ProductionSecurityValidator tests.
- Frontend auth specs expanded for CSRF headers, no token in `sessionStorage`, logout failure clears state, external-origin/lifecycle header stripping, refresh failure redirect, single refresh deduplication/retry behavior, cookie/refresh restore handling.

---

## 9. CI workflow results

### Latest `main` workflow runs (commit `f25ad25`)

Verified through GitHub REST API on 2027-01-01; all runs completed with `success` and all listed jobs concluded `success`:

| Workflow | Run ID | Jobs | Conclusion |
|---|---:|---|---|
| Backend CI (auth-service) | 53047341193 | Maven Test, Package & Security Audit; Trivy Filesystem & Dependency Scan; Docker Build & Trivy Image Scan | success |
| API Gateway CI | 53047341184 | Maven Test, Package & Security Audit; Trivy Filesystem & Dependency Scan; Docker Build & Trivy Image Scan | success |
| Frontend CI | 53047341205 | Test, Build & Docker Check; Docker Build & Trivy Image Scan | success |
| Security Scan | 53047341209 | Trivy Backend Dependency Scan; Trivy Secret Scan (Repository); Frontend Dependency Scan (npm audit + Trivy) | success |
| CodeQL | 53047341263 | CodeQL Java (auth-service); CodeQL Java (api-gateway); CodeQL JavaScript/TypeScript | success |

- The earlier "queued/in-progress" observation was runner scheduling latency, not a failure. A fresh listing of recent `main` runs showed no non-completed runs at inspection time.
- Dependabot dynamic workflow runs on `main` for gits (Maven/npm/Docker/actions updates) also completed `success`.

### Workflow remediation applied (branch `fix/auth-service-final-remediation`)
- `push` triggers restricted to `[main, develop]`; `pull_request` triggers remain for PR validation, eliminating push+PR duplicates on feature branches.
- Concurrency groups added to all five workflows; superseded PR runs are cancelled, non-PR runs are not cancelled.
- Explicit least-privilege `permissions` added to CI and security workflows; CodeQL keeps its required `security-events: write` only at job level.
- Existing blocking security scans were not disabled or made non-blocking. Frontend CI keeps `npm audit --omit=dev --audit-level=high` blocking and the full dev dependency audit informational by design.
- **The changes have been pushed to `origin/fix/auth-service-final-remediation`, but no pull request has been opened yet.** Because feature-branch `push` triggers were restricted to `main`/`develop`, CI will run on the pull request once opened. Local equivalents (tests, builds, Trivy scans, Docker probes) were executed; post-change CI on the PR is still required.

---

## 10. Trivy and CodeQL results

### Local Trivy 0.77.0 scans (performed on working tree/images, 2027-01-01)
Filter: `HIGH,CRITICAL`, `--ignore-unfixed` (matching repository policy), exit code captured 0 for all runs; DB downloaded during first scan.

| Scan | Target | Result |
|---|---|---|
| Filesystem vulnerability (`trivy fs --scanners vuln`) | `backend/auth-service` (`pom.xml`) | **0 vulnerabilities** |
| Filesystem vulnerability | `backend/api-gateway` (`pom.xml`) | **0 vulnerabilities** |
| Filesystem vulnerability | `backend` (both services) | **0 vulnerabilities** |
| Filesystem vulnerability | `frontend/angular-app` (`package-lock.json`, production deps) | **0 vulnerabilities** |
| Secret scan (`trivy fs --scanners secret`) | `backend`, `frontend/angular-app`, `.github` | **No issues detected** |
| Image scan (`trivy image`) | `ironbyte-local-infrastructure-auth-service:latest` (rebuilt from working tree): Alpine 3.24.4 + `app/app.jar` | **0 vulnerabilities** |
| Image scan | `ironbyte/api-gateway:review` (rebuilt from working tree): Alpine 3.24.4 + `app/app.jar` | **0 vulnerabilities** |
| Image scan | `ironbyte/frontend:local` (existing local image): Alpine 3.25.1 | **0 vulnerabilities** |

Notes:
- Local Trivy version differs from CI `trivy-action@v0.36.0`; results are local evidence, not a substitute for the post-change CI run.
- Local image scans included secret scanner; no secrets were detected in image layers. `docker history` inspection of the auth image showed only JRE env/copy/user layers, no baked credentials; runtime secrets are injected via environment at container launch, not image layers.
- `npm audit --omit=dev --audit-level=high` locally returned `found 0 vulnerabilities` (matches CI frontend dependency scan success).

### CodeQL
- Latest `main` CodeQL run `53047341263` completed `success` for all three analyses (auth-service Java, api-gateway Java, JavaScript/TypeScript).
- GitHub's code-scanning alerts API and Dependabot alerts API returned HTTP 401 without authentication from this environment, so open alert counts could not be enumerated unauthenticated. This is a verification limitation, not evidence of zero alerts.
- No CodeQL scanning was disabled or suppressed; all workflow paths remain enabled.

### Dependency review observations
- Maven dependency trees resolved successfully for both services (`auth-dependency-tree.txt` 184 lines; `gateway-dependency-tree.txt` 176 lines) with Spring Boot 4.2.1, Spring 7.1.1, jjwt 0.12.6 (pom property), PostgreSQL JDBC, Caffeine, Flyway, Spring Security; gateway uses Spring Cloud 2026.0.1 / Netty 4.2.22.
- 19 open Dependabot PRs exist (public repository query) covering major updates: `typescript 5.9.3→7.1.2`, `jsdom 28.1.0→31.3.0`, `apache-maven 3.9.9→3.10.3` (wrapper), `@angular/compiler` and `compiler-cli 21.2.25→22.3.4`, `actions/upload-artifact 4→7`, `jjwt 0.12.6→0.13.0` (both services), `actions/setup-java 4→6`, `actions/setup-node 4→7`, `maven-wrapper 3.3.2→3.4.0`, `eclipse-temurin 21→25` (both services), `actions/checkout 4→7`, `tslib 2.8.1→2.9.1`, `node 22→26`, `maven 3.9-temurin-21→3.10.2-temurin-27`. These were not auto-merged; major upgrades require compatibility checks and are outside a minimal remediation change.
- No vulnerability exemptions or scan suppressions were added.

---

## 11. Remaining risks

1. **Post-change CI not yet run:** changes are committed and pushed to `origin/fix/auth-service-final-remediation` (commit `8c42e9c`), but no pull request has been opened yet. A PR is required to execute the updated workflows on this branch; until then, CI evidence is from `main` at `f25ad25` plus local verification.
2. **Production-scale performance not measured:** benchmarks are local/test single-run values on Windows JDK vs containerized production topology. Production load/soak, GC, CPU/RSS, Hikari saturation, and multi-instance behaviour remain to be validated.
3. **Cache coherence across instances:** the user-state/profile Caffeine cache is per-JVM with a 60 s TTL. Admin disablement/role change evicts only the handling instance; other instances can serve a stale enabled/role/profile state for up to 60 s. Refresh-token revocation is DB-backed immediately; access-token revocation is Redis-backed immediately. If immediate cross-instance user-state invalidation is required, add distributed invalidation/pubsub or shorten TTL after measuring.
4. **Redis availability dependency:** in production, rate limiting and access-token revocation fail closed (503) when Redis is unavailable. Redis HA, timeouts, monitoring, and incident runbooks are required; this is an intentional security availability tradeoff.
5. **Gateway readiness is static:** `/health/ready` returns `{"status":"UP"}` without checking Redis/JWKS/upstreams. Auth `/health/ready` checks DB and Redis. Gateway readiness semantics are a documented limitation.
6. **Custom health endpoints vs Actuator probes:** auth/gateway expose `/health/live` and `/health/ready` plus Actuator health probes; health details are restricted (`when_authorized` in non-prod, `never` in prod). No sensitive diagnostics are returned by the probes observed.
7. **Migration on large tables:** `V3` uses transactional `CREATE INDEX` because Flyway + H2 compatibility; on a large production `refresh_tokens` table this can block writes during index creation. Plan a maintenance window or use an out-of-band `CREATE INDEX CONCURRENTLY` procedure with Flyway baseline/reconciliation. Also duplicate legacy emails differing only by case will abort `V3` by design and require manual account reconciliation.
8. **Database cleanup query:** `DELETE FROM refresh_tokens WHERE expires_at < NOW()` still scans/deletes 10,000 rows in one statement locally (~18–20 ms); production cleanup should be batched to limit lock/WAL impact.
9. **Timing uniformity sample is small/noisy:** local measurements show similar BCrypt cost for known-wrong-password vs unknown-account paths, but 10 samples on a shared Windows host are not a statistical timing side-channel proof; repeat under production-like load if timing threat model is strict.
10. **Dependency/alert visibility:** Dependabot alerts and code-scanning alerts require authenticated GitHub API access; only public workflow runs/PRs and local Trivy/npm audit evidence were inspected. 19 open Dependabot major PRs remain pending compatibility validation.
11. **Frontend budget warning:** `home.scss` exceeds the style budget (warning only, build succeeds); unrelated to authentication.
12. **Image size:** auth image ~513 MB and gateway ~454 MB (JRE Alpine base). Non-root, minimal-ish runtime, healthchecks and graceful shutdown are verified, but distroless/smaller base is a future optimization not required for this remediation.
13. **Real two-instance distributed validation:** the shared Redis counter test simulates two `RateLimitService` instances against a shared mocked Redis counter; a real two-container auth-service load test was not run and requires deployment infrastructure.

---

## 12. Production deployment requirements

The `prod` profile (`SPRING_PROFILES_ACTIVE=prod`) is designed to fail startup via `ProductionSecurityValidator` unless the following are provided externally (no hardcoded production secrets exist in the repository):

- **Datasource:** `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` for a production PostgreSQL database (non-dev credentials); Flyway enabled with `baseline-on-migrate: false`; Hibernate `ddl-auto: validate`.
- **Redis:** `SPRING_DATA_REDIS_HOST`, `SPRING_DATA_REDIS_PORT` (default 6379), `SPRING_DATA_REDIS_PASSWORD` with HA/persistence appropriate to revocation and rate-limit availability; `APP_REDIS_ALLOW_LOCAL_FALLBACK=false` (prod enforced).
- **Kafka:** `SPRING_KAFKA_BOOTSTRAP_SERVERS` mandatory when `APP_KAFKA_ENABLED=true` (default), non-loopback production brokers; topic names as configured.
- **JWT:** `APP_JWT_ISSUER` (public HTTPS URL), `APP_JWT_KEY_ID`, RSA key material via `APP_JWT_PRIVATE_KEY_PEM` / `APP_JWT_PUBLIC_KEY_PEM` or `_PATH` variants; no auto-generated dev keys (`APP_JWT_AUTO_GENERATE_DEV_KEYS=false` enforced in prod).
- **Cookies/CORS:** prod profile enforces `Secure`, `HttpOnly`, `SameSite=Strict` on `/api/v1/auth`; `APP_CORS_ALLOWED_ORIGINS` must be explicit trusted HTTPS origins (no wildcard, no HTTP/loopback).
- **Proxy trust:** only set `APP_RATE_LIMIT_TRUST_FORWARDED_HEADERS=true` behind known reverse proxies, with `APP_RATE_LIMIT_TRUSTED_PROXIES` restricted to their exact CIDRs; never trust arbitrary forwarded headers from public clients.
- **Actuator/Swagger:** prod exposes only `health,info` with `show-details: never`; Swagger/OpenAPI disabled by profile and validated at startup.
- **Bootstrap admin:** disabled in prod (`APP_BOOTSTRAP_ADMIN_ENABLED=false` enforced); provision admin accounts through a controlled one-time process if needed.
- **Secrets management:** inject secrets at runtime from a secret manager / orchestrator secret store; do not commit `.env.infrastructure` or production env files (local `.env.infrastructure` is gitignored and contains local-only test credentials).
- **TLS / ingress:** terminate TLS at a trusted ingress/reverse proxy; configure trusted proxy CIDRs consistently for auth-service and gateway; ensure gateway `APP_JWKS_URI`, issuer and route URLs point to production HTTPS endpoints.
- **Container runtime:** run images as non-root (auth `ironbyte` uid 101, gateway `spring` uid 1000, frontend `node` uid 1000); probe `/health/ready` (auth) and `/health/live` (all) via configured healthchecks; graceful shutdown is configured (`server.shutdown: graceful`) and verified for auth; allow termination grace period.
- **Startup ordering:** dependencies (PostgreSQL, Redis, Kafka) healthy before auth-service per Compose/`depends_on` conditions; in orchestration use readiness/init checks; Flyway migrations must complete before serving traffic.
- **Database migration operations:** inspect existing schema/indexes, reconcile legacy case-duplicate emails before `V3`, and plan `CREATE INDEX` maintenance/locking on large production tables.
- **Observability:** scrape Actuator metrics via admin-protected endpoints/internal network; alert on Redis fail-closed errors, rate-limit store unavailability, DB pool saturation, JWT revocation failures, and health probe failures.

---

## 13. Tasks that require real infrastructure or credentials

The following could not be completed with real production resources and are explicitly deferred rather than invented:

1. **GitHub authenticated operations:** opening/merging the pull request, listing Dependabot alerts and CodeQL code-scanning alerts via authenticated API, and reviewing/merging Dependabot PRs require repository credentials/authorization.
2. **Production/staging PostgreSQL:** validating `V3` migration duration and lock impact on production-size `users`/`refresh_tokens`, deciding on `CREATE INDEX CONCURRENTLY` runbook, and reconciling any real case-duplicate emails require production/staging DB access (not provided).
3. **Production/staging full-stack load and soak tests:** multi-instance auth-service (real distributed rate limiting and cache coherence), Redis HA failover/fail-closed drills, Kafka broker auth/TLS, real network latency, CPU/RSS/GC and connection-pool saturation require deployed infrastructure and monitoring.
4. **Production secrets and certificates:** TLS certificates, public domain/DNS for JWT issuer/JWKS/CORS, RSA signing keys and key id, production database/Redis/Kafka credentials, and secret-manager configuration were not available and must be provisioned by the deployment team.
5. **Reverse proxy chain validation:** verifying forwarded-header trust and real client IP extraction behind the actual ingress/load balancer (trusted proxy CIDRs) requires the production network topology.
6. **Real two-instance rate-limit test:** requires running at least two auth-service instances against a shared production-like Redis and driving concurrent attempts; local unit simulation covers semantics only.
7. **Container/runtime hardening validation in production orchestrator:** Kubernetes/Compose deployment probes, resource limits, read-only root filesystem, termination grace period and secret mounts must be validated in the target environment.
