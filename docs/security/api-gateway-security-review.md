# Revue de sécurité — API Gateway & BFF GraphQL (`backend/api-gateway`)

> **Date :** 2026-12-28 (Phase F, Lot 1)  
> **Périmètre :** `backend/api-gateway` — filtres WebFlux, validation JWT/JWKS, révocation Redis, rate limiting, CORS, headers, BFF GraphQL, configuration des profils, CI.  
> **Références :** `ADR-003`, `docs/security/threat-model.md`, `backend/api-gateway/README.md`, `docs/api/README.md`.

## 1. Synthèse

La revue a couvert les surfaces exposées par le gateway (`:8080`) : routage REST `/api/v1/**`, endpoint GraphQL `/graphql`, endpoints Actuator, santé, ainsi que les interactions avec `auth-service` (JWKS) et Redis. Les faiblesses identifiées ont été corrigées dans la Phase F et couvertes par des tests (unitaires, intégration, E2E). Les risques résiduels concernent l'intégration future des services aval (Phases 4 à 7).

**État :** 12 constats corrigés, 0 vulnérabilité critique/élevée ouverte, 7 risques résiduels suivis.

## 2. Constats corrigés

| ID | Sévérité | Constat | Correction | Preuves |
| :--- | :--- | :--- | :--- | :--- |
| GW-SEC-001 | Moyen | Les preflight CORS (`OPTIONS`) sur routes protégées étaient rejetés `401 MISSING_TOKEN` avant d'atteindre le filtre CORS Spring Security. | `JwtValidationFilter` laisse passer `OPTIONS` (sans jeton) vers la chaîne Spring Security (-100) qui valide l'origine (200/403). | `JwtValidationFilterTest.corsPreflightOnProtectedRoutePassesWithoutToken`, `ApiGatewayE2ETest.corsPreflightOnProtectedRouteAndGraphqlUsesExactOriginWithCredentials` |
| GW-SEC-002 | Moyen | Le skip public `"/actuator/"` rendait publics `/actuator/metrics`, `/actuator/prometheus`, `/actuator/info` (reconnaissance, métriques internes). | Skip limité à `/actuator/health` (+ `/health/**`) ; tout autre endpoint Actuator exige un JWT valide. | `JwtValidationFilterTest.healthProbesArePublicButOtherActuatorEndpointsRequireToken`, `ApiGatewayE2ETest.actuatorHealthIsPublicButOtherActuatorEndpointsRequireAuthentication` |
| GW-SEC-003 | Moyen | Les erreurs de validation JWT renvoyaient `ex.getMessage()` (ex. « JWT signature does not match… »), divulguant des détails cryptographiques. | Message générique `Token invalide` ; `ExpiredJwtException` → `Token expiré` ; `MISSING_TOKEN`/`INVALID_TOKEN` dédiés. | `JwtValidationFilterTest.invalidSignatureErrorDoesNotLeakInternalExceptionMessage` |
| GW-SEC-004 | Moyen | Toute `IllegalStateException` (y compris une erreur aval) était convertie en `503 JWKS_UNAVAILABLE`, masquant les erreurs applicatives et faussant l'observabilité. | Conversion limitée strictement au `Mono` JWKS via `JwksUnavailableException` ; les erreurs aval remontent telles quelles. | `JwtValidationFilterTest.downstreamErrorsAreNotMaskedAsJwksUnavailable` |
| GW-SEC-005 | Moyen | `TokenRevocationCheckFilter` appelait Redis de façon bloquante sur la boucle événementielle et un `catch` large pouvait transformer une erreur aval en décision de révocation. | `Mono.fromCallable(...).subscribeOn(Schedulers.boundedElastic())` + décision explicite `ALLOWED`/`REVOKED`/`UNAVAILABLE` ; les erreurs de `chain.filter` se propagent. | `TokenRevocationCheckFilterTest` (8 tests dont `downstreamErrorsFromChainArePropagatedAndNotTurnedIntoRevocationFailures`) |
| GW-SEC-006 | Moyen | `X-Correlation-ID` accepté tel quel : injection de logs (CRLF, caractères de contrôle) et valeurs arbitrairement longues. | Validation `^[A-Za-z0-9._-]{1,64}$`, remplacement par un UUID sinon, valeur unique propagée en requête et réponse. | `CorrelationIdFilterTest` (4 tests), `ApiGatewayE2ETest.healthProbesArePublicWithSecurityHeadersAndCorrelationIdEcho` |
| GW-SEC-007 | Faible | Absence d'en-tête `Permissions-Policy`. | Ajout de `Permissions-Policy: camera=(), microphone=(), geolocation=()`. | `SecurityHeadersFilterTest` |
| GW-SEC-008 | Moyen | Un `kid` inconnu (JWT forgé) déclenchait un fetch JWKS à chaque requête → amplification / épuisement du `auth-service`. | Cache négatif des `kid` inconnus (TTL 60 s, max 1 024 entrées), vidé après résolution réussie ; cache positif 1 h. | `JwksClientTest` (7 tests) |
| GW-SEC-009 | Faible | Deux sources CORS (`spring.graphql.cors.*` et `app.cors.allowed-origins`) pouvaient dériver. | Suppression des blocs `spring.graphql.cors.*` ; source unique `app.cors.allowed-origins` appliquée à `/**` (dont `/graphql`). | `ApiGatewayE2ETest.corsPreflightOnProtectedRouteAndGraphqlUsesExactOriginWithCredentials`, `SecurityConfigTest` |
| GW-SEC-010 | Moyen | Aucun garde-fou au démarrage en profil `prod` : introspection activée, CORS wildcard/http, JWKS http ou rate limiting à 0 étaient acceptés silencieusement. | `ProductionSecurityValidator` (`@PostConstruct`, profil `prod`) fait échouer le démarrage : introspection `false`, profondeur ∈ [1,10], complexité ∈ [1,500], TTL cache > 0, origines exactes HTTPS sans wildcard/chemin, JWKS HTTPS sans credentials, limites > 0. `application-prod.yml` force `introspection-enabled: false` et `health.show-details: never`. | `ProductionSecurityValidatorTest` (7 tests) |
| GW-SEC-011 | Faible | Réponses d'erreur de révocation en `text/plain` sans charset explicite, chemin non échappé. | `application/json` UTF-8, `getRawPath()`, codes JSON `TOKEN_REVOKED`/`REVOCATION_STORE_UNAVAILABLE`. | `TokenRevocationCheckFilterTest` |
| GW-SEC-012 | Faible | En cas d'indisponibilité Redis, le fallback mémoire pouvait s'appliquer si `app.redis.allow-local-fallback=true` sans distinction de profil. | Profil `prod` toujours fail-closed (503) quel que soit le property ; fallback réservé à `local`/`test` ; rate limiting fail-closed par défaut (`allow-local-fallback=false`). | `TokenRevocationCheckFilterTest.prodProfileIsAlwaysFailClosedEvenWhenLocalFallbackPropertyIsTrue`, `RateLimitFilterTest` |

## 3. Contrôles vérifiés (déjà en place, reconfirmés)

| Domaine | Contrôle | Preuve |
| :--- | :--- | :--- |
| JWT | RS256 uniquement, `alg: none` rejeté, `iss` + `jti`/`sub`/`exp`/`iat` requis, clé publique via JWKS `auth-service` uniquement. | `JwtValidationFilterTest` (15 tests) |
| Révocation | Vérification `auth:revoked:jti:<jti>` à chaque requête authentifiée ; claim `jti` obligatoire. | `TokenRevocationCheckFilterTest` |
| Rate limiting | Compteurs Redis par minute et par IP (login 20, register 10, refresh 30, défaut 100) ; `429` + `Retry-After: 60` + `application/problem+json` ; `X-Forwarded-For` ignoré sauf proxy de confiance. | `RateLimitFilterTest` (10), `ClientIpResolverTest` (12), `ApiGatewayE2ETest.rateLimitedRequestReturnsProblemJsonWithRetryAfterAndSecurityHeaders` |
| CORS | Origines exactes, wildcard interdit avec credentials, méthodes/headers allowlistés, preflight 200 origine autorisée / 403 sinon. | `SecurityConfigTest`, `ApiGatewayE2ETest` |
| Headers | `Content-Security-Policy`, `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, `Strict-Transport-Security` (HTTPS uniquement). | `SecurityHeadersFilterTest`, `ApiGatewayE2ETest` |
| GraphQL | Profondeur ≤ 6, complexité ≤ 150, introspection bloquée en prod (`__typename` autorisé), erreurs typées sans fuite technique, entrées validées (locale, slug, filtres, pagination), `dashboardStats` réservé au rôle `admin`. | `GraphQlBffIntegrationTest` (18), `IntrospectionGuardInstrumentationTest` (7), `BffInputsTest` (4), `ApiGatewayE2ETest` |
| BFF | Aucune logique métier ; 404 unitaire → `null` ; erreurs aval → `UPSTREAM_UNAVAILABLE`/`UPSTREAM_ERROR`/`NOT_FOUND` sans URL interne ; `INTERNAL_ERROR` masqué. | `BffClientsTest` (13), `GraphQlBffIntegrationTest` |
| Cache | Seules les queries publiques (sans `Authorization`), uniques, sans erreur et avec sélection sont mises en cache ; jamais de fuite de réponse authentifiée dans le cache public. | `GraphQlQueryCacheInterceptorTest` (10) |
| Secrets | Aucun secret codé en dur ; tout par variables d'environnement, `.env*`/`*.pem`/`*.key` ignorés ; CI `permissions: contents: read`. | `application*.yml`, `.gitignore`, `.github/workflows/api-gateway-ci.yml` |

## 4. Risques résiduels

| ID | Sévérité | Risque | Mitigation / Recommandation |
| :--- | :--- | :--- | :--- |
| RR-01 | Moyen | **Le gateway n'est pas l'unique barrière.** Les clients BFF n'ajoutent pas de JWT aux appels aval ; `dashboardStats` n'est protégé que côté gateway tant qu'`analytics-service` n'existe pas. | Chaque microservice (Phases 4–6) doit valider le JWT (JWKS) et les rôles. En Phase 6, `analytics-service` doit refuser les appels sans identité admin ; propager un jeton de service ou le JWT utilisateur si nécessaire. |
| RR-02 | Faible | `/actuator/metrics` et `/actuator/prometheus` exigent désormais un JWT ; un scrape Prometheus standard ne porte pas de jeton. | Prévoir en Phase 7 un scrape authentifié (bearer token dédié / mTLS / réseau interne) ou exposer les métriques sur un port de management interne. |
| RR-03 | Faible | Cache des clés JWKS : TTL positif 1 h ; une rotation de clé suivie d'une suppression immédiate de l'ancienne clé peut rejeter brièvement d'anciens jetons. | Prévoir un chevauchement de clés côté `auth-service` couvrant au moins le TTL du cache, ou réduire le TTL ; le cache négatif (60 s) est volontairement court. |
| RR-04 | Faible | Identification client par IP : derrière Cloudflare/Ingress, l'IP vue est celle du proxy si `trust-forwarded-headers` reste `false` (les compteurs deviennent globaux) ; l'activer expose à un spoof si la liste de proxies est trop large. | Configurer `APP_RATE_LIMIT_TRUST_FORWARDED_HEADERS=true` avec `APP_RATE_LIMIT_TRUSTED_PROXIES` restreint aux CIDR des proxies de confiance, et vérifier la conservation de l'IP réelle. |
| RR-05 | Faible | Profondeur/complexité sont des heuristiques statiques ; pas de persisted queries ni de plafond de coût par utilisateur authentifié. | Envisager des persisted queries et un rate limiting par `sub` en Phase 7. |
| RR-06 | Faible | `/health/ready` et `/actuator/health` renvoient `UP` de façon statique (pas de vérification active Redis/JWKS/aval). | Ajouter des indicateurs de santé Redis/JWKS (lecture seule, sans exposer de détails) et des readiness probes distinctes quand l'infrastructure K8s sera en place. |
| RR-07 | Faible | Profils non-prod (`local`, `staging`) : introspection activée par défaut (`APP_GRAPHQL_INTROSPECTION_ENABLED=true`) et `ProductionSecurityValidator` ne s'applique qu'à `prod`. | Définir `APP_GRAPHQL_INTROSPECTION_ENABLED=false` dans tout environnement partagé (staging) et étendre le validateur à un profil `staging` si créé. |

## 5. Vérification

- `./mvnw test` (JDK 21 en CI) : **132 tests, 0 échec**.
- E2E : `ApiGatewayE2ETest` (10 tests) avec vrai serveur Netty, vrai routage vers stub HTTP aval et clés RSA générées.
- CI : `.github/workflows/api-gateway-ci.yml` — Maven `verify` + Trivy FS scan `CRITICAL,HIGH` bloquant, `permissions: contents: read`.

## 6. Remédiation de l'audit statique (`fix/audit-hardening`)

| ID | Sévérité | Constat | Correction | Preuves |
| :--- | :--- | :--- | :--- | :--- |
| GW-SEC-013 | Moyen | Les routes publiques étaient comparées par `startsWith` : `/api/v1/auth/loginAnything`, `/health/live/extra`, `/v3/api-docs/...` ou `/swagger-ui/...` contournaient la validation JWT. | Correspondance strictement exacte via `PUBLIC_EXACT_PATHS` limitée aux routes réellement publiques (`login`, `register`, `refresh`, `logout`, JWKS, probes de santé). Les routes docs ne sont plus exemptées. | `JwtValidationFilterTest` : `authPublicPrefixLookalikesRequireToken`, `healthPrefixLookalikesRequireToken`, `healthProbesArePublicButOtherActuatorEndpointsRequireToken` |
| GW-SEC-014 | Moyen | Des valeurs de repli de production étaient codées en dur (`https://api.othmanechaikhi.cv` pour l'issuer, URLs `localhost` pour les routes/JWKS/CORS), et `ProductionSecurityValidator` ne contrôlait ni l'issuer JWT ni les URLs des six services aval. | `application-prod.yml` exige explicitement `APP_JWKS_URI`, `APP_JWT_ISSUER`, `APP_GATEWAY_ROUTE_*` et `APP_CORS_ALLOWED_ORIGINS` ; les défauts `localhost` sont réservés aux profils non-prod. `GatewayProperties.SecurityConfig` type l'issuer ; `JwtValidationFilter` échoue au démarrage si l'issuer est vide (plus de fallback silencieux). `ProductionSecurityValidator` impose un issuer HTTPS non-loopback, six routes `http(s)` absolues sans credentials/query/fragment/localhost/loopback, ainsi qu'un hôte Redis non-loopback et un mot de passe Redis explicite (`SPRING_DATA_REDIS_HOST`/`_PASSWORD`, requis par `application-prod.yml`). | `ProductionSecurityValidatorTest` (11 tests), `JwtValidationFilterTest.failsFastWhenJwtIssuerIsMissingOrBlank`, `GatewayPropertiesTest` |

### Configuration production (gateway)

Variables obligatoires en profil `prod` (aucun fallback) :

- `APP_JWKS_URI` : URL HTTPS publique du JWKS (`auth-service`), sans credentials ni loopback.
- `APP_JWT_ISSUER` : issuer `iss` attendu, URL HTTPS publique sans credentials ni loopback.
- `APP_GATEWAY_ROUTE_AUTH`, `APP_GATEWAY_ROUTE_PORTFOLIO`, `APP_GATEWAY_ROUTE_BLOG`, `APP_GATEWAY_ROUTE_MEDIA`, `APP_GATEWAY_ROUTE_CONTACT`, `APP_GATEWAY_ROUTE_ANALYTICS` : URLs absolues `http(s)`, sans credentials/query/fragment et sans localhost/loopback.
- `APP_CORS_ALLOWED_ORIGINS` : origines exactes HTTPS, sans wildcard ni chemin.

### CI / chaîne d'approvisionnement

- `backend-ci.yml`, `api-gateway-ci.yml`, `frontend-ci.yml` : build Docker + scan d'image Trivy (`CRITICAL,HIGH`, `ignore-unfixed`).
- `security-scan.yml` : scan planifié hebdomadaire (`schedule`) des secrets, des dépendances backend et frontend (`npm audit --omit=dev` bloquant + Trivy FS).
- `.github/dependabot.yml` : mises à jour hebdomadaires Maven (deux services), npm (frontend), Docker (trois images) et GitHub Actions.
- `.github/workflows/codeql.yml` : analyse CodeQL Java/Kotlin (auth-service et api-gateway, build Maven manuel) et JavaScript/TypeScript (frontend).

**Vérification locale :** `api-gateway` 139 tests, 0 échec ; `auth-service` 75 tests, 0 échec.

### Remédiation `auth-service`

- `application-prod.yml` exige explicitement `APP_JWT_ISSUER` et `APP_JWT_KEY_ID` (aucun domaine `.cv` ni kid par défaut), ainsi qu'un `SPRING_KAFKA_BOOTSTRAP_SERVERS` non-loopback lorsque `APP_KAFKA_ENABLED=true` (défaut) ; `app.kafka.enabled` est explicite en prod.
- `ProductionSecurityValidator` valide l'issuer JWT (HTTPS public, sans credentials/query/fragment/loopback) et les serveurs Kafka (aucun localhost/loopback, y compris `PLAINTEXT://` et IPv6 `[::1]`).
- `JwtKeyProvider` refuse un `key-id` vide lorsque `auto-generate-dev-keys=false`.
- Preuves : `ProductionSecurityValidatorTest` (6 tests, dont `rejectsInvalidJwtIssuerInProduction` et `rejectsMissingOrLoopbackKafkaBootstrapServersWhenEnabled`).

### Remédiation des vulnérabilités Trivy (décembre 2026)

- **Backend** : passage à Spring Boot `4.2.1`, Spring Cloud `2026.0.1` (`spring-cloud-starter-gateway-server-webflux`), Springdoc `3.3.1` et `spring-boot-starter-webclient` / `spring-boot-starter-webflux-test` / `spring-boot-starter-webmvc-test`. Jackson 2 reste disponible explicitement via `spring-boot-jackson2` pour les filtres et clients existants. Les codecs Kafka sont fixés à `lz4-java 1.17.1` et `snappy-java 1.1.10.13` dans `auth-service`.
- **Images conteneur** : `apk upgrade --no-cache` dans les trois images d'exécution ; l'image frontend supprime npm, npx, corepack et yarn, inutilisés par le bundle SSR autonome. Aucune exception `.trivyignore` n'a été ajoutée.
- **Preuves** : `trivy fs` sur les deux services backend : 0 vulnérabilité `HIGH`/`CRITICAL` corrigeable ; image frontend : 0 vulnérabilité ; paquets OS des images backend : 0 vulnérabilité ; tests `api-gateway` 139/139 et `auth-service` 75/75.
