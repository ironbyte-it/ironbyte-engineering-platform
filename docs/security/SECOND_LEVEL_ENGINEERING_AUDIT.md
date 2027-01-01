# IRONBYTE — Second-Level Engineering Audit
## Security, Code Quality, Database, Configuration, Frontend, Infrastructure, CI/CD

| Field | Value |
| :--- | :--- |
| Audit date | 2027-01-01 |
| Repository | `C:\Users\stude\Desktop\Portfolio pro` |
| Branch / HEAD | `fix/auth-service-final-remediation` @ `004078c` |
| Change state | Audit fixes are **uncommitted and unpushed** (no PR opened) |
| Scope | `backend/auth-service`, `backend/api-gateway`, `frontend/angular-app`, `infrastructure/docker-compose.yml`, `.github/workflows/*.yml`, config/docs |
| Reference standards | OWASP ASVS / OWASP Top 10, CIS Docker Benchmark, SLSA-style CI hygiene |

> **Important:** All tests and checks below were run locally on the working tree after the audit changes.
> The fixes are not yet committed, pushed, or executed in GitHub Actions. Local tests passing does **not**
> by itself establish production security; see the final production-readiness assessment.

---

## 1. Executive Summary

### 1.1 Overall verdict

**NOT PRODUCTION-READY (conditional / staging-ready only after CI and production prerequisites).**

The implemented code-level fixes are verified locally (auth-service 121 tests, api-gateway 143 tests,
frontend 77 tests, build and compose/YAML parsing successful). However, the branch changes are
uncommitted/unpushed and have not run on GitHub Actions, Docker runtime validation is blocked because
the Docker daemon is unavailable, production infrastructure/secrets/TLS do not exist in this environment,
and downstream business services are README-only placeholders with no server-side authorization code to
audit. The remaining items in §8 must be closed before a production go-live.

### 1.2 Findings overview

| ID | Area | Severity | Status |
| :--- | :--- | :--- | :--- |
| SEC-2-01 | JWT `aud` (audience) claim absent from issuance and validation | Medium | **Fixed & locally verified** |
| SEC-2-02 | Expired refresh-token rows never purged | Medium | **Fixed & locally verified** |
| SEC-2-03 | JSON error responses built with string templates | Low | **Fixed & locally verified** |
| SEC-2-04 | No verification overlap during JWT signing-key rotation | Medium | **Fixed & locally verified** |
| SUP-2-01 | GitHub Actions use mutable tags; no SBOM artifacts | Medium | **Implemented; CI execution pending** |
| INF-2-01 | Local compose lacks privilege/resource/log hardening; Redis healthcheck passes password via argv | Low | **Implemented; compose syntax validated; runtime pending** |
| FE-2-01 | Frontend CSP/connect-src and `trust proxy` hardcoded; no validated override | Low | **Fixed & locally verified** |
| QA-2-01 | Angular SSR `allowedHosts` entry `localhost:4200/` cannot match hostname `localhost` | Low | **Fixed & locally verified** |
| RISK-2-01 | Authorization coverage gap for downstream REST admin operations | High potential / unverified | Open — downstream services are placeholders |
| RISK-2-02 | `isSafeHttpUrl` allows arbitrary `http:`/`https:` hosts | Low | Open — document/harden by product decision |
| RISK-2-03 | Frontend CSP remains Report-Only with `'unsafe-inline'` scripts | Medium | Open — requires nonce migration |
| RISK-2-04 | Production frontend API URLs / allowed hosts are build-time hardcoded | Low | Open — externalization recommended |
| RISK-2-05 | Registration 409 leak enables email enumeration (explicit API contract) | Low | Open — accepted/document or change contract |
| RISK-2-06 | Base Docker build/runtime image tags are mutable (not digest-pinned) | Low/Medium | Open — pin digests |
| RISK-2-07 | Local compose Redis server password still visible in container argv | Low (local only) | Open — documented |
| RISK-2-08 | Refresh-token cleanup deletes unbounded rows in one transaction; runs on every instance | Low | Open — monitor/batch if backlog grows |
| RISK-2-09 | No frontend SSR server integration test; helper unit tests only | Low | Open |
| RISK-2-10 | Demo auth credentials exist in development/testing bundles | Low (non-prod) | Verified guarded; keep out of prod builds |

Severity scale: **Critical** = immediate compromise; **High** = direct privilege/security impact; **Medium** =
meaningful security or availability weakness requiring realistic conditions; **Low** = hardening/correctness
issue with limited impact; **Info** = observation.

---

## 2. Confirmed Findings & Implemented Fixes

### SEC-2-01 — JWT audience (`aud`) not issued or validated

- **Original location / evidence**
  - `backend/auth-service/src/main/java/com/engineeringportfolio/auth/security/JwtService.java`:
    `generateAccessToken` (originally lines 33–45) set `iss`, `sub`, `jti`, `exp`, `iat` but no `aud`;
    `parseAndValidate` (originally lines 49–53) called `.requireIssuer(...)` only.
  - `backend/api-gateway/src/main/java/com/engineeringportfolio/gateway/security/filter/JwtValidationFilter.java`:
    `validateToken` (originally lines 197–229) validated `iss` and required claims `jti, sub, exp, iat, iss`
    but not `aud`.
  - `AuthProperties.Jwt` (originally lines 16–26) and `GatewayProperties.SecurityConfig.JwtConfig`
    (originally line 39) had no `audience` field.
- **Severity:** Medium.
- **Realistic scenario:** A JWT issued by the same issuer/key material for a different relying party or
  client (e.g. a future internal service or tool sharing the same JWKS) would be accepted by the gateway and
  auth-service. Audience restriction (RFC 7519 §4.1.3, OWASP ASVS 3.5/7.2) was missing, so token
  confusion/cross-service replay could not be prevented by claim validation.
- **Minimal fix:** Add an expected audience property, emit `aud` on access tokens, require `aud` during
  verification (`Jwts.parser().requireAudience(...)`), and fail production startup when it is blank.
- **Implemented fix**
  - `backend/auth-service/src/main/java/com/engineeringportfolio/auth/config/AuthProperties.java:16-28` —
    `Jwt` record now carries `audience` and `retiredPublicKeys`.
  - `backend/auth-service/src/main/java/com/engineeringportfolio/auth/security/JwtService.java:39` —
    access tokens include `.audience().add(requiredAudience()).and()`.
  - `JwtService.java:61-62,102-111` — `.requireAudience(requiredAudience())`; fallback to trimmed issuer
    only when `audience` is null/blank in non-prod/mocked usage; throws if both are blank.
  - `backend/auth-service/src/main/java/com/engineeringportfolio/auth/config/ProductionSecurityValidator.java:96-98`
    — production rejects blank `APP_JWT_AUDIENCE`.
  - `backend/api-gateway/src/main/java/com/engineeringportfolio/gateway/config/GatewayProperties.java:38-39`
    — `JwtConfig(String issuer, String audience)`.
  - `backend/api-gateway/src/main/java/com/engineeringportfolio/gateway/security/filter/JwtValidationFilter.java:88,104-110,213,226`
    — `aud` added to `REQUIRED_CLAIMS`, `.requireAudience(audience)` applied; non-prod fallback to issuer;
    production validator rejects blank audience (`gateway/.../ProductionSecurityValidator.java:51-55`).
  - Config: `backend/auth-service/src/main/resources/application.yml:84-85` (dev default
    `engineering-portfolio-api`), `application-prod.yml:46` (`${APP_JWT_AUDIENCE:}` no default),
    `backend/api-gateway/src/main/resources/application.yml:54`, `application-prod.yml:33`.
  - Docs/templates: `.env.example`, `infrastructure/README.md`, `backend/api-gateway/README.md`.
- **Regression tests**
  - Auth: `JwtServiceSecurityTest.java:73` (`acceptsValidTokenWithExpectedIssuerAndAudience`), `:90`
    (`rejectsTokenWithMissingAudience`), `:97` (`rejectsTokenWithWrongAudience`);
    `JwtServiceTest` asserts `claims.getAudience()` contains the configured audience;
    `ProductionSecurityValidatorTest.java:145` (`rejectsMissingJwtAudienceInProduction`).
  - Gateway: `JwtValidationFilterTest.java:193` (`tokenWithMissingAudienceIsRejectedWith401`), `:209`
    (`tokenWithWrongAudienceIsRejectedWith401`); `ProductionSecurityValidatorTest.java:189`
    (`prodRejectsMissingJwtAudience`); `GatewayPropertiesTest` binds `audience`.
  - Integration/E2E token helpers updated with `aud`: `GraphQlBffIntegrationTest`, `ApiGatewayE2ETest`.
- **Actual result:** all auth/gateway tests pass (see §7). No test was disabled.

### SEC-2-02 — Expired refresh tokens never cleaned up

- **Original location / evidence**
  - `backend/auth-service/src/main/java/com/engineeringportfolio/auth/repository/RefreshTokenRepository.java:28-30`
    defined `deleteExpiredBefore(Instant)` but nothing called it.
  - `AuthServiceApplication` had no `@EnableScheduling`.
- **Severity:** Medium (availability/storage exhaustion; expired tokens were still rejected at refresh, so not
  a direct authentication bypass).
- **Realistic scenario:** With normal login/refresh traffic (7-day refresh tokens), expired rows accumulate
  indefinitely in `refresh_tokens`; over time the table, indexes, backups and vacuum work grow without bound,
  degrading auth-service performance and eventually exhausting database storage.
- **Minimal fix:** Scheduled transactional cleanup calling the existing delete query, with configurable
  schedule; enable scheduling.
- **Implemented fix**
  - New `backend/auth-service/src/main/java/com/engineeringportfolio/auth/service/RefreshTokenCleanupService.java:29-36`
    — `@Scheduled(fixedDelayString = "${app.jwt.refresh-token-cleanup-interval-ms:3600000}", initialDelayString = "${app.jwt.refresh-token-cleanup-initial-delay-ms:60000}")`,
    `@Transactional`, calls `refreshTokenRepository.deleteExpiredBefore(Instant.now())` and logs count.
  - `backend/auth-service/src/main/java/com/engineeringportfolio/auth/AuthServiceApplication.java:8,13`
    — `@EnableScheduling`.
  - `backend/auth-service/src/main/resources/application.yml:98-100` — configurable interval/initial delay;
    documented in `.env.example` and `infrastructure/README.md`.
- **Regression tests**
  - `RefreshTokenCleanupServiceTest.java:20` (`deletesTokensExpiredBeforeNow` — cutoff between before/after
    `Instant.now()`), `:35` (`cleanupIsScheduledAndTransactional` — verifies annotations).
  - `AuthSecurityIntegrationTest.java:459` (`refreshTokenCleanupDeletesExpiredRowsAndKeepsActiveOnes` —
    persisted expired row deleted, active row retained on H2/Spring context).
- **Actual result:** auth-service 121 tests pass, including all 3 new cleanup tests.

### SEC-2-03 — JSON error responses built with string templates

- **Original location / evidence**
  - `backend/api-gateway/src/main/java/com/engineeringportfolio/gateway/security/filter/JwtValidationFilter.java`
    `reject(...)` (originally lines 240–255) interpolated `message`/`path`/`status` into a text block.
  - `backend/auth-service/src/main/java/com/engineeringportfolio/auth/security/JwtAuthenticationFilter.java`
    `writeServiceUnavailable(...)` (originally lines 131–150) did the same.
- **Severity:** Low (response integrity/client robustness; not a direct auth bypass).
- **Realistic scenario:** A request URI/query containing `"` or `\` (e.g. `/api/v1/projects?search="quoted\value`)
  produced invalid JSON; clients/proxies/log parsers fail to parse the error body. If any consumer renders or
  logs the raw body into a script/HTML context, the unescaped payload could become an injection vector.
- **Minimal fix:** Serialize a `LinkedHashMap` payload with the Spring-managed Jackson `ObjectMapper`.
- **Implemented fix**
  - Gateway `JwtValidationFilter.java:252-271` — builds ordered map (`timestamp`, `status`, `error`, `code`,
    `message`, `path`), `objectMapper.writeValueAsBytes(payload)`, UTF-8 safe fallback on
    `JsonProcessingException`.
  - Auth `JwtAuthenticationFilter.java:41,49,56,138-156` — injects `ObjectMapper` (Spring bean) and calls
    `objectMapper.writeValue(response.getWriter(), payload)` with UTF-8 character encoding preserved.
- **Regression tests**
  - `backend/auth-service/src/test/java/com/engineeringportfolio/auth/security/JwtAuthenticationFilterTest.java:26`
    — hostile path with quotes, backslash, newline triggers `RevocationStoreUnavailableException`; response
    status 503, `application/problem+json`, parsed JSON fields match original path.
  - `backend/api-gateway/src/test/java/com/engineeringportfolio/gateway/security/filter/JwtValidationFilterTest.java:225`
    — pre-encoded quoted query URI; response body parses as JSON, status/code/path correct.
  - Existing gateway error-leak test updated to parse JSON and assert `"code":"INVALID_TOKEN"` and
    `"message":"Token invalide"` with no internal exception/JWT/signature text.
- **Actual result:** `JwtAuthenticationFilterTest` 1/1, `JwtValidationFilterTest` 21/21 pass.

### SEC-2-04 — JWT signing-key rotation had no verification overlap

- **Original location / evidence**
  - `backend/auth-service/src/main/java/com/engineeringportfolio/auth/security/JwtKeyProvider.java` held a
    single active `kid`/key and `getJwkSet()` published only that key.
  - `JwtService.parseAndValidate` required `kid` to equal the single active `keyProvider.getKeyId()`.
- **Severity:** Medium (availability/operational security; forced emergency rotation would invalidate all
  live sessions or require keeping a compromised key active).
- **Realistic scenario:** Rotating `APP_JWT_KEY_ID` / RSA keys immediately invalidates every unexpired access
  token (up to 15 minutes of auth failures for all users) and any gateway/client holding a JWKS with only the
  new key rejects tokens signed by the previous key; operators cannot cleanly retire a key.
- **Minimal fix:** Support a bounded list of retired public keys published alongside the active key in JWKS;
  verify tokens by `kid` with a key locator; continue signing only with the active key.
- **Implemented fix**
  - `AuthProperties.java:27` — `List<String> retiredPublicKeys`.
  - `JwtKeyProvider.java:37,69-74,77-113,123-143` — immutable verification key map (active first + retired);
    parses `kid=<PEM file path or inline PEM>` entries (literal `\n` accepted in inline PEM); rejects blank
    kid, malformed entries, duplicate/active kid collisions, non-RSA or keys < 2048 bits; `getPublicKey(kid)`;
    `getJwkSet()` publishes all verification keys with their `kid`.
  - `JwtService.java:51-64,70-73,90-100` — JJWT `keyLocator` resolves the key by JWS header `kid`; still
    requires `RS256`, issuer, audience, and `jti/sub/exp/iat`.
  - `backend/auth-service/src/main/resources/application.yml:95-97` — `retired-public-keys` property
    (`APP_JWT_RETIRED_PUBLIC_KEYS`), documented in `.env.example` / `infrastructure/README.md`.
  - Gateway needs no code change: it already fetches the key by `kid` from JWKS.
- **Regression tests** (`backend/auth-service/src/test/java/com/engineeringportfolio/auth/security/JwtServiceTest.java`)
  - `:113` `acceptsUnexpiredTokenSignedByRetiredKeyAndPublishesBothKeysInJwks` — token signed by retired
    private key validates; JWKS contains active + retired `kid`s in order.
  - `:143` `rejectsTokenSignedWithKeyNotPresentInKeyRing` — unknown `kid` key rejected.
  - `:167` `rejectsRetiredKeyEntryConflictingWithActiveKid` — fail-fast configuration validation.
  - Existing tests verify wrong-issuer/audience, missing/wrong `kid`, missing `jti`, expired token, RS512
    rejection, tampered token.
- **Actual result:** `JwtServiceTest` 5/5 and `JwtServiceSecurityTest` 8/8 pass; auth-service 121/121.
- **Operational note (remaining):** Keep a retired key in `APP_JWT_RETIRED_PUBLIC_KEYS` until all tokens
  signed by it have expired **and** gateway JWKS caches have refreshed. Gateway caches known keys for
  3600 s (`JwksClient.java:33`) and unknown `kid`s negatively for 60 s (`JwksClient.java:34`); keep overlap
  at least `max(access token TTL, JWKS cache TTL)` plus clock skew (e.g. ≥ 2 h) and remove old keys only
  after the window. File-path loading of retired keys is implemented but only inline-PEM was exercised by
  the local test; validate file-path mounting in staging.

### SUP-2-01 — CI workflows used mutable action tags and produced no SBOM

- **Original location / evidence**
  - `.github/workflows/backend-ci.yml`, `api-gateway-ci.yml`, `frontend-ci.yml`, `security-scan.yml`,
    `codeql.yml` referenced `actions/checkout@v4`, `actions/setup-java@v4`, `actions/setup-node@v4`,
    `actions/upload-artifact@v4`, `aquasecurity/trivy-action@v0.36.0`, `github/codeql-action/init@v4`,
    `github/codeql-action/analyze@v4`. Mutable major tags let an upstream tag move run unreviewed code.
  - No SBOM was generated or retained for built container images.
- **Severity:** Medium (software supply-chain compromise / lack of component inventory).
- **Realistic scenario:** A compromised or repointed action tag (or upstream tag movement) executes arbitrary
  code with repository read token and build credentials; without SBOM artifacts, incident response cannot
  identify affected component versions.
- **Minimal fix:** Pin every third-party action to a full 40-char commit SHA, disable persisted checkout
  credentials, generate CycloneDX SBOMs for built images and upload them as workflow artifacts.
- **Implemented fix**
  - All 5 workflow files now use full commit SHAs (verified via `git ls-remote` / peeled annotated tags):
    - `actions/checkout@11d5960a326750d5838078e36cf38b85af677262` (v4.4.0)
    - `actions/setup-java@cf277c60eb25467037889841efdb72551f06f6c3` (v4.9.1)
    - `actions/setup-node@49933ea5288caeca8642d1e84afbd3f7d6820020` (v4.4.0)
    - `actions/upload-artifact@ea165f8d65b6e75b540449e92b4886f43607fa02` (v4.6.2)
    - `aquasecurity/trivy-action@ed142fd0673e97e23eac54620cfb913e5ce36c25` (v0.36.0 peeled commit)
    - `github/codeql-action/init@536ab0cf61cdc964bbc218ac93b5274e7c297b2c` and
      `github/codeql-action/analyze@...` (v4 peeled commit)
  - Every `actions/checkout` has `with: persist-credentials: false`
    (`backend-ci.yml:36,68,89`; `api-gateway-ci.yml:36,68,89`; `frontend-ci.yml:36,73`;
    `security-scan.yml:28,47,70`; `codeql.yml:39,77`).
  - SBOM steps (CycloneDX to JSON via Trivy, then `actions/upload-artifact` with
    `if-no-files-found: error`) added before the vulnerability scan in each image-scan job:
    `backend-ci.yml:94-107`, `api-gateway-ci.yml:108-121`, `frontend-ci.yml:78-91`.
  - Trivy action inputs verified from raw `action.yaml` at the pinned SHA: `format` and `output` are passed
    through as `TRIVY_FORMAT` / `TRIVY_OUTPUT` (`action.yaml` “Set Trivy environment variables”); no input
    mismatch found. Note the input description only lists table/json/template, but the action forwards the
    value to the Trivy CLI, which supports `cyclonedx`.
- **Local verification evidence**
  - Python/PyYAML parse of all 5 workflows + `infrastructure/docker-compose.yml`: `YAML_OK 6`.
  - Grep audit of `uses:` lines: **0** references remain on mutable tags; all 39 `uses:` refs are 40-char SHAs.
- **Not yet verified (CI execution pending):** workflow run on GitHub Actions, SBOM download/contents, Trivy
  Action execution and CodeQL behavior. They cannot run until changes are committed/pushed and a PR/workflow
  is triggered; GitHub alert APIs were unavailable without credentials.

### INF-2-01 — Local compose hardening gaps

- **Original location / evidence**
  - `infrastructure/docker-compose.yml` defined 5 long-running services with no `security_opt`, no CPU/memory/
    PID limits and no log rotation. Redis healthcheck used `redis-cli --no-auth-warning -a "$REDIS_PASSWORD"`
    (password in healthcheck command arguments).
  - Redis server startup still uses `--requirepass "$REDIS_PASSWORD"` in the `command` (see remaining risks).
- **Severity:** Low (local development stack; ports are already bound to `127.0.0.1` and credentials come from
  required env substitution).
- **Realistic scenario:** A runaway container (Kafka/Postgres/auth-service) can exhaust host memory/disk or
  fork bomb the developer workstation; unbounded json-file logs fill the disk; `-a` exposes the Redis password
  in the process list / healthcheck inspection output.
- **Minimal fix:** Add `no-new-privileges`, conservative memory/CPU/PID limits, log rotation, and use
  `REDISCLI_AUTH` env var in the Redis healthcheck.
- **Implemented fix**
  - `infrastructure/docker-compose.yml:4-8` — `x-logging` anchor (`json-file`, `max-size: 10m`, `max-file: 3`).
  - Applied `logging`, `security_opt: [no-new-privileges:true]`, `mem_limit`, `cpus`, `pids_limit` to all five
    services (`postgres:15-20`, `redis:47-52`, `kafka:72-77`, `minio:109-114`, `auth-service:137-142`).
  - `docker-compose.yml:61-62` — Redis healthcheck now runs
    `REDISCLI_AUTH="$$REDIS_PASSWORD" redis-cli ping | grep -q PONG` (no password in `redis-cli` arguments).
  - Explicit local-only default `APP_JWT_AUDIENCE: ${APP_JWT_AUDIENCE:-engineering-portfolio-api}` on
    auth-service (`docker-compose.yml:151`).
  - `infrastructure/README.md` documents the local-compose limitations (tag-pinned images, env-based secrets,
    Redis argv caveat) and updated Redis connectivity command to use `REDISCLI_AUTH`.
- **Verification evidence**
  - `docker compose -f infrastructure\docker-compose.yml --env-file .env.infrastructure config --quiet`
    → exit code **0** (compose v5.8.1 parses and renders successfully).
  - **Not verified at runtime:** Docker daemon unavailable (`docker info` → failed to connect to
    `npipe:////./pipe/dockerDesktopLinuxEngine`, exit 1). No container was started/rebuilt during this audit;
    runtime behavior of limits/healthcheck must be checked when Docker Desktop is running.
- **Remaining local-compose risks:** image tags not digest-pinned (`postgres:17-alpine`, `redis:7.4-alpine`,
  `apache/kafka:4.1.1`, `docker.io/pgsty/silo:RELEASE.2026-12-16T00-00-00Z`), containers not read-only, no
  Docker secrets, Kafka PLAINTEXT/no auth (loopback only), Redis server password still on `redis-server`
  argv inside container, and auth-service runs with `APP_JWT_AUTO_GENERATE_DEV_KEYS=true`. This file is a
  local development composition — not a production deployment manifest.

### FE-2-01 — Frontend CSP and `trust proxy` hardcoded, no validated configuration

- **Original location / evidence**
  - `frontend/angular-app/src/server.ts` originally set `app.set('trust proxy', 1)` unconditionally (line 18)
    and hardcoded the full CSP in lines 26–49, including production API/Umami origins in `connect-src` and
    `'unsafe-inline'` in `script-src`.
- **Severity:** Low (hardening/configuration robustness; CSP was Report-Only, so not a direct bypass, and
  unconditional `trust proxy: 1` is only wrong if proxy topology changes).
- **Realistic scenario:** Deploying behind a different number of proxies or directly internet-facing makes
  Express trust spoofed `X-Forwarded-For`/`X-Forwarded-Proto`, affecting `req.ip`/`req.protocol`; changing
  analytics/API origins requires code edits, and a naive env-var override could inject extra CSP directives
  or weaken script policy (`'unsafe-eval'`, `http:`, wildcards).
- **Minimal fix:** Extract a tested security-headers helper that builds headers from validated environment
  overrides, rejects unsafe CSP tokens, resolves `TRUST_PROXY` to a bounded hop count (or false), and keep
  the current defaults/Report-Only behavior.
- **Implemented fix**
  - New `frontend/angular-app/src/security-headers.ts`
    - `CSP_REPORT_ONLY_HEADER` (line 8), default connect/script lists (lines 10–21).
    - `buildContentSecurityPolicy(env)` (line 88): supports `CSP_CONNECT_SRC` and `CSP_SCRIPT_SRC`;
      validates every token (allows `'self'`/`'none'`, `https://`/`wss://`, `http://localhost` for connect;
      allows `'self'`, `'unsafe-inline'`, `'strict-dynamic'`, `'none'`, `https://` for script); rejects
      `'unsafe-eval'`, `http:` script origins, wildcards, paths, ports > 65535, semicolons/directive
      injection, and `'none'` mixed with other sources; blank values fall back to defaults.
    - `buildSecurityHeaders(env)` (line 119) returns HSTS, nosniff, `X-Frame-Options: DENY`,
      Referrer-Policy, Permissions-Policy, COOP and `Content-Security-Policy-Report-Only`.
    - `resolveTrustProxy(raw)` (line 141): defaults to `1`; accepts `false`/`0` or hop counts 1–10; rejects
      `true`, CIDRs, hostnames and malformed values with fail-fast error.
  - `frontend/angular-app/src/server.ts:15,21,33-38` — builds headers once from `process.env`, applies
    `resolveTrustProxy(process.env['TRUST_PROXY'])`, sets all headers through a loop; comments explain
    Report-Only/nonce path.
  - `frontend/angular-app/README.md` documents `TRUST_PROXY`, `CSP_CONNECT_SRC`, `CSP_SCRIPT_SRC` and
    SSR host validation.
- **Regression tests** — new `frontend/angular-app/src/security-headers.spec.ts` (8 tests):
  - lines 10, 24, 36: default policy in Report-Only mode, validated overrides, blank override fallback;
  - lines 46, 60: rejection of malformed/unsafe connect-src and script-src overrides;
  - lines 75, 81, 89: trust proxy defaults, explicit hop/false, rejection of trust-all/non-numeric.
- **Actual result:** frontend test suite `40 passed (40)` files, `77 passed (77)` tests; production build
  succeeds (exit 0).
- **Not changed:** Header remains `Content-Security-Policy-Report-Only` with `'unsafe-inline'` in `script-src`
  because Angular SSR/hydration inline scripts and the Umami snippet require it today. Enforcing CSP requires
  nonce/hash migration first (remaining risk RISK-2-03). No runtime SSR server integration test exists.

### QA-2-01 — Angular SSR `allowedHosts` value `localhost:4200/` could never match

- **Location / evidence:** `frontend/angular-app/angular.json:44` previously contained
  `"allowedHosts": ["localhost:4200/","othmanechaikhi.cv", "www.othmanechaikhi.cv"]`.
  Angular SSR validates `new URL(request.url).hostname` and `Host` headers with
  `isHostAllowed(hostname, allowedHosts)` which does `allowedHosts.has(hostname)` on the bare hostname
  (`frontend/angular-app/node_modules/@angular/ssr/fesm2022/_validation-chunk.mjs:72-86`); a value containing
  port and trailing slash never equals `localhost`, so local SSR requests were rejected/forced to CSR fallback.
- **Severity:** Low (configuration/correctness bug, not a vulnerability).
- **Minimal fix:** Use hostname `localhost` without port or trailing slash.
- **Implemented fix:** `frontend/angular-app/angular.json:44` →
  `["localhost", "othmanechaikhi.cv", "www.othmanechaikhi.cv"]`; README notes Angular's `NG_ALLOWED_HOSTS`
  runtime variable can add hosts.
- **Verification:** production build manifest
  `dist/engineering-portfolio/server/angular-app-engine-manifest.mjs` now contains
  `allowedHosts: ["localhost", "othmanechaikhi.cv", "www.othmanechaikhi.cv"]`; frontend tests 40/77 and build
  exit 0.

---

## 3. Potential Risks Requiring Verification (Not Confirmed Vulnerabilities)

### RISK-2-01 — Authorization coverage gaps (High potential, currently unverifiable)

- **Evidence**
  - Gateway `backend/api-gateway/src/main/java/com/engineeringportfolio/gateway/security/SecurityConfig.java:45-47`
    sets `anyExchange().permitAll()`, delegating to custom filters. `JwtValidationFilter` (public exact paths
    at lines 72–83) requires JWT authentication for non-public REST/GraphQL paths, but does not enforce
    per-route roles for REST endpoints.
  - GraphQL admin enforcement exists for `dashboardStats`:
    `backend/api-gateway/src/main/java/com/engineeringportfolio/gateway/bff/resolver/DashboardQuery.java:32-33`
    (`!user.isAdmin()` → `FORBIDDEN`); `GraphQlUser.java:12-13`.
  - Auth-service admin routes enforce `hasRole("ADMIN")`/`@PreAuthorize`:
    `backend/auth-service/src/main/java/com/engineeringportfolio/auth/config/SecurityConfig.java:124` and
    `backend/auth-service/src/main/java/com/engineeringportfolio/auth/controller/AdminUserController.java:31`.
  - Downstream backend services contain only `README.md` placeholders in this repository
    (`backend/portfolio-service`, `blog-community-service`, `media-service`, `contact-notification-service`,
    `analytics-service`) — no server-side authorization code exists to audit yet.
  - Angular `AdminGuard` (`frontend/angular-app/src/app/core/guards/admin-guard.ts:9-29`) and route config
    `admin-guard.ts`/`app.routes.ts:58` are **client-side UX only** and provide no server-side protection.
- **Scenario:** When downstream write endpoints (projects, blog, media, contact submissions, analytics
  dashboards) are implemented, any authenticated `USER` token could call admin mutations through the gateway
  if each service trusts GATEWAY authentication without checking `role`/`authorities`, or if the gateway only
  authenticates rather than authorizes per route/method.
- **Required verification:** For every downstream endpoint, define and test role/permission matrix
  (public read, authenticated self-service, admin write), enforce server-side at both gateway route policy
  and service layer, and add integration tests with USER vs ADMIN tokens. Until then this gap is **not**
  exploitable in-repo only because the services are not implemented; treat as a release blocker for those
  services.

### RISK-2-02 — `isSafeHttpUrl` permits any HTTP/HTTPS host

- **Evidence:** `frontend/angular-app/src/app/core/utils/url-security.ts:55-65` returns true for any
  `http:` or `https:` URL; used for project live/demo links in
  `frontend/angular-app/src/app/features/project-details/project-details.ts:47`; tests intentionally accept
  `http://localhost:4200` (`url-security.spec.ts:35`).
- **Assessment:** Blocks `javascript:`/`data:` schemes, but allows mixed-content `http:` and arbitrary external
  hosts controlled via admin-entered project data (phishing/mixed-content/tracking risk). Low severity given
  admin-only input and URL binding; tightening to HTTPS (with localhost exception) requires product/contract
  decision and link-data audit. Not confirmed exploitable as script injection.

### RISK-2-03 — CSP still Report-Only and `'unsafe-inline'`

- **Evidence:** `frontend/angular-app/src/security-headers.ts:8,17-21,88-116`; default script-src includes
  `'unsafe-inline'`, header sent as `Content-Security-Policy-Report-Only` (`security-headers.ts:119-131`).
- **Assessment:** CSP provides monitoring value only; XSS exploitation is constrained by Angular escaping and
  the SVG sanitizer but not by CSP enforcement. Requires moving SSR/hydration/analytics to nonce/hash-based
  script sources, observing reports, then switching header to enforcing `Content-Security-Policy`. Tracked as
  release-hardening task; not a confirmed vulnerability.

### RISK-2-04 — Production frontend endpoints and allowed hosts are build-time hardcoded

- **Evidence:** `frontend/angular-app/src/environments/environment.ts:10-11` hardcodes
  `https://api.othmanechaikhi.cv/api/v1`; `angular.json:44` hardcodes `othmanechaikhi.cv` and
  `www.othmanechaikhi.cv`; no `environment.prod.ts`/`fileReplacements` for production in `angular.json:53-92`
  (default production config uses `environment.ts`).
- **Assessment:** Not a secret and HTTPS-validated at startup by `validateEnvironment`
  (`environment.validator.ts`), but deployment to another domain/staging requires source/config edits and
  rebuilds. Angular SSR `NG_ALLOWED_HOSTS` can add allowed hosts at runtime, but the hardcoded domains remain
  baked into the manifest. Recommend build-time injection/parameterized environment generation and
  documenting allowed-host configuration.

### RISK-2-05 — Email enumeration through registration 409 (explicit API contract)

- **Evidence:** `backend/auth-service/src/main/java/com/engineeringportfolio/auth/service/AuthService.java:94-96`
  throws `EmailAlreadyExistsException` with message `An account already exists with email: <email>`
  (`EmailAlreadyExistsException.java:7-8`); frontend/API contract documents 409
  (`AuthController.java:72`). Login mitigates timing enumeration with dummy BCrypt
  (`AuthService.java:57,83,126-134`) and account rate limiting.
- **Assessment:** Unauthenticated attacker can probe registered emails via distinct 409 response. This is a
  known accepted contract (frontend expects it) and rate-limited; changing to generic registration responses
  would alter API/UX contract. Document as accepted low risk or change contract + add email-verification flow
  if enumeration is unacceptable.

### RISK-2-06 — Mutable base image tags in Dockerfiles

- **Evidence:**
  - `backend/auth-service/Dockerfile:1` — `FROM maven:3.9-eclipse-temurin-21 AS build`;
    `:9` — `FROM eclipse-temurin:21-jre-alpine`.
  - `backend/api-gateway/Dockerfile:1` — `FROM eclipse-temurin:21-jre-alpine AS runner`.
  - `frontend/angular-app/Dockerfile:3,11` — `FROM node:22-alpine`.
  - Runtime stages do run `apk upgrade --no-cache` and switch to non-root users (`auth-service/Dockerfile:11-12,18`;
    `api-gateway/Dockerfile:6-12`; `frontend/angular-app/Dockerfile:15-21`), and `build` stages only build.
- **Assessment:** Tags can move; pin to digest (`@sha256:...`) and automate updates (Renovate/Dependabot) after
  verifying images; not changed in this audit without Docker/registry verification.

### RISK-2-07 — Local compose Redis password still in server argv

- **Evidence:** `infrastructure/docker-compose.yml:55` — `command: ["sh", "-c", "exec redis-server --appendonly yes --requirepass \"$$REDIS_PASSWORD\""]`.
  The healthcheck argv issue was fixed (`:61-62`), but `redis-server` args still contain the password after
  shell expansion. Password is also present in container environment (normal for compose).
- **Assessment:** Local development only; not a production secret. Fixing requires a config-file/secrets
  approach that could not be runtime-validated because Docker daemon is unavailable; documented in
  `infrastructure/README.md`.

### RISK-2-08 — Refresh-token cleanup scale and multi-instance behavior

- **Evidence:** `RefreshTokenCleanupService.java:29-36` runs a single `DELETE FROM RefreshToken WHERE expiresAt < cutoff`
  per instance per hour; `RefreshTokenRepository.java:28-30`. Existing migration indexes support this query:
  `V1__init_auth_schema.sql:31` (`idx_refresh_tokens_expires_at`), and `V3__optimize_auth_lookup_indexes.sql:15-16`
  states the cleanup query already uses that index.
- **Assessment:** No new migration/index was added (correct: applied Flyway migrations must not be edited and
  no new query-plan evidence justified new indexes). If an outage accumulates a large backlog, an unbounded
  delete could hold locks/run long; multiple instances may issue concurrent deletes. Monitor table size and
  delete duration in staging/production; consider batched deletion (limit/loop) and lock timeouts if measured
  backlog warrants it. Not a confirmed vulnerability on current H2 tests.

### RISK-2-09 — Frontend server helper tests exist, but no SSR HTTP integration test

- **Evidence:** New `frontend/angular-app/src/security-headers.spec.ts` tests header/CSP/trust-proxy logic
  (8 tests); `npm run build` verifies SSR compilation. However no test starts `server.ts` / Express and
  asserts real response headers, Host validation and health endpoint behavior.
- **Assessment:** Wiring in `server.ts:15,21,33-38` is covered by typecheck/build but not runtime HTTP tests.
  Recommend a lightweight Express/Supertest or Node integration test in CI once package/test tooling is
  agreed.

### RISK-2-10 — Demo auth credentials in development/testing bundles

- **Evidence:** Plaintext demo credentials exist only in
  `frontend/angular-app/src/environments/environment.development.ts` and `environment.testing.ts`
  (documented as local disposable demo credentials); production `environment.ts:8-9` sets
  `enableDemoAuth: false`, `allowLocalFallback: false`; `environment.validator.ts` rejects production if
  demo auth/providers/fallback are enabled; `auth.service.ts:60` and `data-access.helper.ts:140-141` gate
  demo/fallback on `!environment.production`; `angular.json` production config has no fileReplacement to
  dev/testing files (only development/testing configurations replace `environment.ts`).
- **Assessment:** Verified not part of a production build under current `angular.json`; still avoid reusing
  those credentials anywhere real and keep production build verification in CI.

---

## 4. Hardcoded Configuration Findings

| Item | Location | Finding / Assessment | Action |
| :--- | :--- | :--- | :--- |
| Production API URLs | `frontend/angular-app/src/environments/environment.ts:10-11` | `https://api.othmanechaikhi.cv/api/v1` hardcoded at build time; HTTPS-validated at startup | Externalize build-time config (RISK-2-04); not a secret |
| SSR allowed hosts | `frontend/angular-app/angular.json:44` | Production domains `othmanechaikhi.cv`, `www.othmanechaikhi.cv` hardcoded; `localhost:4200/` bug fixed to `localhost`; `NG_ALLOWED_HOSTS` can add hosts at runtime | Keep domains configurable per deployment (RISK-2-04) |
| Frontend CSP defaults | `frontend/angular-app/src/security-headers.ts:10-21` | Production API and Umami origins are default `connect-src` values (previously hardcoded in `server.ts`); now overridable via validated `CSP_CONNECT_SRC`/`CSP_SCRIPT_SRC` | Env override available; update defaults only when domains change |
| Dev JWT defaults | `backend/auth-service/src/main/resources/application.yml:83-99`; `backend/api-gateway/src/main/resources/application.yml:51-54` | Dev profile defaults: issuer `http://localhost:8081`, audience `engineering-portfolio-api`, `auto-generate-dev-keys: true`; production profiles require explicit `${APP_JWT_ISSUER}`, `${APP_JWT_AUDIENCE}`, `${APP_JWT_KEY_ID}`, keys and validate at startup | Intended dev-only defaults; no production fallback |
| Prod JWT/route/CORS values | `backend/auth-service/src/main/resources/application-prod.yml:45-54`; `backend/api-gateway/src/main/resources/application-prod.yml:24-35` | Env placeholders with no defaults for issuer/audience/key-id/JWKS/routes/CORS; validated by `ProductionSecurityValidator` | Keep required; no hardcoded production secrets |
| Local compose | `infrastructure/docker-compose.yml` | Local dev values: `APP_JWT_AUTO_GENERATE_DEV_KEYS: "true"`, `APP_JWT_AUDIENCE` default `engineering-portfolio-api`, `APP_CORS_ALLOWED_ORIGINS: http://localhost:4200,http://localhost:4000`, loopback-bound ports; passwords via required `${VAR:?}` substitutions from gitignored `.env.infrastructure`; image tags not digests | Local-only; not production compose (see §8) |
| Dockerfiles | `backend/auth-service/Dockerfile:1,9`; `backend/api-gateway/Dockerfile:1`; `frontend/angular-app/Dockerfile:3,11` | Base image tags are mutable (e.g. `maven:3.9-eclipse-temurin-21`, `eclipse-temurin:21-jre-alpine`, `node:22-alpine`) | Pin digests (RISK-2-06) |
| SILO/MinIO image | `infrastructure/docker-compose.yml:106` | `docker.io/pgsty/silo:RELEASE.2026-12-16T00-00-00Z` is a local-only fork image documented in infra README; production should use managed S3/S3-compatible storage | Documented intentional local-only choice |
| `.env.example` / `.env.infrastructure.example` | repository root | Placeholders such as `REPLACE_WITH_...`, `CHANGE_ME_...`, example local usernames only — no real production credentials | Keep placeholders; never commit `.env*` |
| Gitignored local env | `.env.infrastructure` | Exists locally, ignored by `.gitignore:4` (`git check-ignore` confirms), never tracked (`git log --all -- .env.infrastructure` empty). Contains local dev passwords — values intentionally **not** reproduced here | Do not commit; rotate if shared |
| Test/demo credentials | `frontend/angular-app/src/environments/environment.development.ts`, `environment.testing.ts`; backend test resources | Test/demo-only values; production guarded as described in RISK-2-10 | Keep test-only; no real credentials |

---

## 5. Code Quality Findings

1. **String-formatted JSON error bodies (fixed):** See SEC-2-03; both auth and gateway now use Jackson
   serialization with tests for quotes/backslashes/newlines in paths/queries.
2. **Invalid `allowedHosts` entry (fixed):** See QA-2-01; `localhost:4200/` → `localhost`; verified in built
   SSR manifest.
3. **Duplicated security-header logic (fixed/extracted):** CSP and headers moved from inline `server.ts`
   constants into `src/security-headers.ts` with validation and unit tests; `server.ts` is shorter and
   environment-driven.
4. **Config binding backward compatibility:** `AuthProperties.Jwt` now has 11 components (`audience`,
   `retiredPublicKeys` added); `GatewayProperties.SecurityConfig.JwtConfig` now has
   `(issuer, audience)`. All repository constructors/tests/config were updated; production validators require
   explicit audience, while non-prod `JwtService`/`JwtValidationFilter` fall back to issuer when audience is
   blank to avoid breaking existing local/test setups. External code constructing these records directly
   would need updating (internal Spring config records only).
5. **Key-rotation parsing limitation:** `JwtKeyProvider.resolveRetiredPem` accepts inline SPKI PEM
   (`-----BEGIN PUBLIC KEY-----`) with literal `\n` or a file path; it does not parse X.509 certificate PEM
   or raw JWK entries for retired keys. Documented format in `application.yml:95-97` / `.env.example`.
   Keep active-key PEM support as before.
6. **No frontend HTTP/server integration test (open):** See RISK-2-09; only helper unit tests + build.
7. **Auth/gateway test hygiene:** Added tests use real RSA keypairs, real JSON parsing, H2 persistence, and
   annotation/behavior checks; no test was skipped or weakened (one gateway assertion changed from raw
   substring `"message": "Token invalide"` to parsed-JSON assertions because Jackson compact output differs
   in spacing while preserving the contract fields).
8. **Encoding/log hygiene:** New code keeps generic client error messages (no exception details leaked);
   admin/bootstrap logs do not log tokens or passwords.

---

## 6. Database Optimization Findings

- **Schema review (auth-service):**
  - `V1__init_auth_schema.sql:17-31` created `refresh_tokens` with unique `token_hash` and indexes
    `idx_refresh_tokens_user_id`, `idx_refresh_tokens_family_id`, `idx_refresh_tokens_expires_at`.
  - `V2__drop_redundant_email_index.sql:7` removed redundant `idx_users_email` (covered by `uq_users_email`).
  - `V3__optimize_auth_lookup_indexes.sql:25-32` replaced single-column user/family indexes with composite
    `(user_id, revoked)` / `(family_id, revoked)`; comment lines 15–16 explicitly note the cleanup query
    already uses `idx_refresh_tokens_expires_at`.
- **Cleanup query support:** `RefreshTokenRepository.deleteExpiredBefore` (`DELETE ... WHERE expiresAt < :cutoff`)
  is covered by `idx_refresh_tokens_expires_at` from V1. **No new Flyway migration or index was added** —
  applied migrations were not edited, and there is no production row-count/`EXPLAIN` evidence justifying new
  indexes beyond the existing ones.
- **Optimization risks to verify in staging/production:**
  - Single unbounded `DELETE` per scheduled run could delete a large backlog after downtime and hold locks;
    monitor row counts/lock waits and batch if evidence shows long transactions.
  - With multiple auth-service replicas, each instance runs the scheduled delete concurrently; the operation
    is idempotent but may contend. Consider ShedLock/leader election or jitter if production metrics show
    contention.
  - No production-scale migration timing or large-table benchmark was possible in this audit (previous
    baseline local PostgreSQL 17 verification remains in the prior report; not re-executed here and not reused
    as evidence for new cleanup behavior beyond H2 integration test).

---

## 7. Test & Verification Results (Actual Commands and Outputs)

Environment: Windows, JDK 21 (`C:\Users\stude\.jdks\openjdk-21.0.2`), Maven wrapper, Node/Angular CLI as in
`frontend/angular-app`, Docker CLI 29.10.1 / Compose v5.8.1, Python 3.14.2 (PyYAML), date 2027-01-01.

### 7.1 Auth Service

Command (`backend/auth-service`):
```powershell
$env:JAVA_HOME='C:\Users\stude\.jdks\openjdk-21.0.2'; .\mvnw.cmd -B verify
```
Actual result (exit 0):
- `Tests run: 121, Failures: 0, Errors: 0, Skipped: 0`
- `BUILD SUCCESS`
- `Building jar: ...\backend\auth-service\target\auth-service-0.0.1-SNAPSHOT.jar`

Relevant suites:
| Suite | Tests run | Failures/Errors |
| :--- | ---: | ---: |
| `AuthSecurityIntegrationTest` (incl. `refreshTokenCleanupDeletesExpiredRowsAndKeepsActiveOnes`) | 13 | 0 |
| `JwtServiceSecurityTest` | 8 | 0 |
| `JwtServiceTest` | 5 | 0 |
| `JwtAuthenticationFilterTest` (new) | 1 | 0 |
| `RefreshTokenCleanupServiceTest` (new) | 2 | 0 |
| `ProductionSecurityValidatorTest` | 10 | 0 |
| Other existing suites/benchmarks | 82 | 0 |

Previous baseline was 111 tests; net +10 tests (all passing).

### 7.2 API Gateway

Command (`backend/api-gateway`):
```powershell
$env:JAVA_HOME='C:\Users\stude\.jdks\openjdk-21.0.2'; .\mvnw.cmd -B verify
```
Actual result (exit 0):
- `Tests run: 143, Failures: 0, Errors: 0, Skipped: 0`
- `BUILD SUCCESS`
- `Building jar: ...\backend\api-gateway\target\api-gateway-0.0.1-SNAPSHOT.jar`

Relevant suites:
| Suite | Tests run | Failures/Errors |
| :--- | ---: | ---: |
| `JwtValidationFilterTest` (audience + JSON tests) | 21 | 0 |
| `ProductionSecurityValidatorTest` | 12 | 0 |
| `GatewayPropertiesTest` | 1 | 0 |
| `GraphQlBffIntegrationTest` (audience-aware tokens) | 18 | 0 |
| `ApiGatewayE2ETest` (audience-aware tokens) | 10 | 0 |
| Other existing suites | 81 | 0 |

Previous baseline was 139 tests; net +4 tests (all passing).

### 7.3 Frontend

Commands (`frontend/angular-app`):
```powershell
npx ng test --watch=false
npm run build
```
Actual results (both exit 0):
- `Test Files  40 passed (40)` (baseline 39 files)
- `Tests  77 passed (77)` (baseline 69 tests; +8 new CSP/trust-proxy tests)
- `Application bundle generation complete.` output location:
  `C:\Users\stude\Desktop\Portfolio pro\frontend\angular-app\dist\engineering-portfolio`
- Built manifest `dist/engineering-portfolio/server/angular-app-engine-manifest.mjs` shows
  `allowedHosts: ["localhost", "othmanechaikhi.cv", "www.othmanechaikhi.cv"]`.

### 7.4 Infrastructure / Workflow Static Validation

| Check | Command / method | Result |
| :--- | :--- | :--- |
| Compose syntax/render | `docker compose -f infrastructure\docker-compose.yml --env-file .env.infrastructure config --quiet` | exit **0** |
| YAML parse | Python PyYAML loading 5 workflows + compose | `YAML_OK 6` |
| Action pinning audit | grep `uses:` in `.github/workflows/*.yml` | 0 mutable refs; 39 pinned 40-char SHAs |
| Action SHAs | `git ls-remote --tags` for all 6 action repositories | matched peeled commits listed in SUP-2-01 |
| Trivy action inputs | fetched raw `action.yaml` at pinned SHA `ed142fd...` | `format`/`output` inputs present and forwarded |
| Git ignore check | `git check-ignore -v .env.infrastructure`; `git log --all -- .env.infrastructure` | ignored at `.gitignore:4`; no history |

### 7.5 Checks Not Performed / Blocked

- **Docker runtime validation:** `docker info` → `failed to connect to the docker API at npipe:////./pipe/dockerDesktopLinuxEngine ... The system cannot find the file specified.` (exit 1). Therefore compose-up tests, container rebuilds, healthchecks, Redis auth healthcheck, resource limits and non-root runtime checks were **not** executed in this audit.
- **GitHub Actions execution:** branch is uncommitted/unpushed; no PR opened, so pinned actions, SBOM generation/upload, Trivy and CodeQL workflows have not run with the new definitions.
- **Authenticated GitHub alert APIs:** Dependabot/code-scanning alert enumeration unavailable without credentials; no claim made about alert state.
- **Trivy local scans / production-scale benchmarks / real multi-instance tests:** not re-run in this audit; no production/staging infrastructure was available.
- The changes were **not committed or pushed** (working tree modified/untracked only, per instructions), so `audit-files-dump.txt` remains an unrelated pre-existing untracked file and was left untouched.

---

## 8. Remaining Tasks (Prioritized)

1. **Commit/push only after explicit authorization**, open a PR for `fix/auth-service-final-remediation`, and verify all GitHub Actions workflows (pinned actions, SBOM generation/upload, Trivy, CodeQL) pass on the branch.
2. **Docker runtime validation** when Docker Desktop daemon is available:
   - `docker compose -f infrastructure/docker-compose.yml --env-file .env.infrastructure up -d` healthcheck validation (especially Redis `REDISCLI_AUTH` healthcheck);
   - rebuild/run auth-service, gateway, frontend containers as non-root with `/health/live`, `/health/ready` probes;
   - confirm memory/CPU/PID limits and log rotation behave as intended; check Redis server argv exposure remains documented or moved to a secrets/config mechanism.
3. **Production deployment prerequisites (not available here):**
   - Provide production compose/Helm/Kubernetes manifests distinct from local `infrastructure/docker-compose.yml`;
   - digest-pin all images (`postgres`, `redis`, `kafka`, `silo`/S3, Maven/JRE/Node bases) and verify SBOM/signing/provenance (Cosign/attestations not yet implemented);
   - TLS termination at trusted ingress, restrict trusted proxy hops consistently (`TRUST_PROXY`, gateway/auth `trust-forwarded-headers`/trusted-proxies), secrets via vault/K8s Secrets (not env/argv), read-only root filesystems, Redis/Kafka auth/TLS, managed S3 instead of SILO;
   - production `APP_JWT_ISSUER`, `APP_JWT_AUDIENCE`, `APP_JWT_KEY_ID`, RSA key material and explicit `APP_JWT_AUTO_GENERATE_DEV_KEYS=false`; document key rotation runbook and test retired-key file-path loading in staging;
   - validate PostgreSQL production migration timing and refresh-token cleanup behavior/metrics at scale (consider batching/leader election if needed).
4. **Authorization completion (RISK-2-01):** implement server-side RBAC/ownership checks for every downstream REST/GraphQL mutation and query, with USER vs ADMIN integration tests; never rely on Angular `AdminGuard` for security. Treat as blocker before enabling admin write features.
5. **Frontend CSP enforcement (RISK-2-03):** migrate Angular SSR/hydration and analytics scripts to nonce/hash sources, collect Report-Only violations, then switch to enforcing `Content-Security-Policy`; add SSR HTTP integration test (RISK-2-09).
6. **Frontend build-time configuration (RISK-2-04):** externalize production API URLs and allowed hosts via build pipeline/config injection; document deployment-specific values.
7. **Product security decisions:** review `isSafeHttpUrl` HTTP/external-host allowance (RISK-2-02), decide whether to keep or change registration email enumeration contract (RISK-2-05), and monitor/maintain SVG sanitizer tests/fuzzing (no bypass found).
8. **Supply chain automation:** pin remaining unpinned registry artifacts (`node:22-alpine` etc.), add image signing/attestation and digest pinning, review Dependabot/CodeQL alerts with authenticated GitHub access.

---

## 9. Final Production-Readiness Assessment

**Status: NOT PRODUCTION-READY — local code hardening verified, production readiness blocked by CI/runtime/infrastructure/downstream gaps.**

What is demonstrably improved and locally verified:
- JWT audience claim is issued and enforced end-to-end (auth + gateway) with production fail-fast validation.
- Refresh-token cleanup is implemented, scheduled, transactional, and behavior-tested against H2 persistence.
- JSON security error responses are safely serialized and tested with hostile paths/queries.
- JWT key rotation supports retired verification keys and multi-key JWKS with fail-fast key validation and tests.
- CI workflows pin all actions to verified commit SHAs, drop persisted credentials, and generate/upload image SBOMs (syntax verified; execution pending).
- Frontend CSP/trust-proxy settings are externally configurable through validated helpers with unit tests, and SSR `allowedHosts` hostname matching was corrected.
- Local compose syntax validates and includes privilege, resource, log and Redis healthcheck hygiene.

Why it is still not production-ready:
- The audit changes are **uncommitted/unpushed** and have **not run on GitHub Actions**; the CI/security workflow assertions (including SBOM upload and pinned-action runs) are unproven in CI.
- **Docker daemon was unavailable**, so container builds/startup/healthchecks and compose hardening were not runtime-validated.
- **No production/staging infrastructure or credentials** exist here to validate TLS, ingress/proxy trust, secret management, key rotation, database scale/query plans, or backup/DR.
- **Downstream services are placeholders**; authorization/RBAC coverage cannot be verified and is a release blocker for admin/write features.
- CSP remains Report-Only with `'unsafe-inline'`; production API URLs/allowed hosts and image tags remain hardcoded/unpinned.
- Automated tests passing confirms the targeted regression fixes, not overall security of the full platform.

Recommended gate: merge after PR CI passes and Docker-compose runtime checks pass; promote to staging only after §8 items 2–6 are closed and verified; production go-live requires the full production deployment/configuration verification in §8.3.
