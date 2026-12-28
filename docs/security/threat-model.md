# Threat Model & Security Audit Tracker

> Référence : [AUTHENTICATION_AND_SECURITY.md](../technical-specification/AUTHENTICATION_AND_SECURITY.md)
> Dernière mise à jour : 2026-12-28 (fin Phase 3 — Lot 1 API Gateway)

## 1. Actifs critiques

- Comptes utilisateurs et rôles (`auth_db.users`)
- Refresh tokens (`auth_db.refresh_tokens`) et access tokens JWT
- Clés privées RSA de signature JWT
- Contenus éditoriaux (articles, commentaires, projets)
- Médias stockés (MinIO / SILO)
- Secrets d'infrastructure (`.env.infrastructure`, secrets K8s)

## 2. Surface d'attaque

| Surface | Menaces principales |
| :--- | :--- |
| Auth Service (`/api/v1/auth/*`) | Brute force, énumération d'emails, vol de refresh token, race condition rotation, JWT forgé/replay |
| API Gateway | Bypass rate limit, CORS mal configuré, GraphQL DoS (deep/complex queries), JWT forgé/replay, spoofing `X-Forwarded-For`/`X-Correlation-ID`, fuite via Actuator/erreurs |
| Frontend Angular | XSS (SVG, HTML dynamique, URLs YouTube), stockage token |
| Microservices métier | IDOR, absence de RBAC backend, injection SQL, validation entrées |
| Kafka | Publication non autorisée, traitement en double (non-idempotence) |
| Redis | Exposition réseau, fuite de sessions/JTI |
| MinIO / SILO | Upload de fichiers malveillants, path traversal, accès public non contrôlé |
| Docker / K8s | Conteneurs root, secrets dans images, ports exposés |
| CI/CD | Dépendances vulnérables, secrets dans workflows |

## 3. Suivi des vulnérabilités Auth Service (SEC-001 à SEC-006)

| ID | Sévérité | Sujet | Statut | Implémentation / Tests |
| :--- | :--- | :--- | :--- | :--- |
| SEC-001 | Élevé | Révocation JWT non fiable si Redis indisponible (fallback mémoire) | ✅ Corrigé | `TokenRevocationService` fail-closed en prod (`RevocationStoreUnavailableException`), fallback mémoire limité à `local`/`test`, `/health/ready` vérifie Redis — `TokenRevocationServiceTest` |
| SEC-002 | Moyen | CSRF désactivé globalement alors que `/refresh` et `/logout` utilisent un cookie | ✅ Corrigé | `CsrfOriginFilter` vérifie `Origin`/`Referer` sur `/refresh` et `/logout` (refus 403 si absent/invalide en prod) — `CsrfOriginFilterTest` |
| SEC-003 | Moyen | Race condition sur rotation des refresh tokens | ✅ Corrigé | `RefreshTokenRepository.findByTokenHash` avec `@Lock(PESSIMISTIC_WRITE)` + rotation transactionnelle — `RefreshTokenRepositoryLockTest` |
| SEC-004 | Moyen | Validation JWT incomplète (issuer non vérifié, alg non strict) | ✅ Corrigé | `JwtService.parseAndValidate` exige `issuer`, algorithme `RS256`, et claims `jti`, `sub`, `exp`, `iat` — `JwtServiceSecurityTest` |
| SEC-005 | Moyen | Absence de rate limiting sur `/login`, `/register`, `/refresh` | ✅ Corrigé | `RateLimitService` + `AuthRateLimitFilter` sur `/login`, `/register`, `/refresh` (Redis, fail-closed en prod, 429 + `Retry-After`) |
| SEC-006 | Moyen | Changement de rôle / désactivation ne révoque pas les access tokens | ✅ Corrigé | `AuthService.updateUserRole` révoque les refresh tokens ; `JwtAuthenticationFilter` vérifie en base `enabled` et le rôle courant à chaque requête |

## 3.bis Suivi sécurité API Gateway & BFF GraphQL (GW-SEC-001 à 012)

Revue détaillée : [api-gateway-security-review.md](./api-gateway-security-review.md).

| ID | Sévérité | Sujet | Statut | Implémentation / Tests |
| :--- | :--- | :--- | :--- | :--- |
| GW-SEC-001 | Moyen | Preflight CORS `OPTIONS` rejeté 401 sur routes protégées | ✅ Corrigé | `JwtValidationFilter` laisse passer `OPTIONS` vers le filtre CORS Spring Security — `JwtValidationFilterTest`, `ApiGatewayE2ETest` |
| GW-SEC-002 | Moyen | `/actuator/**` (metrics, prometheus, info) public via skip `"/actuator/"` | ✅ Corrigé | Skip limité à `/actuator/health` ; autres endpoints protégés par JWT — `JwtValidationFilterTest`, `ApiGatewayE2ETest` |
| GW-SEC-003 | Moyen | Message d'exception JWT détaillé renvoyé au client | ✅ Corrigé | Message générique `Token invalide` — `JwtValidationFilterTest` |
| GW-SEC-004 | Moyen | Toute `IllegalStateException` mappée en `503 JWKS_UNAVAILABLE` (masquait les erreurs aval) | ✅ Corrigé | `JwksUnavailableException` limité au `Mono` JWKS — `JwtValidationFilterTest` |
| GW-SEC-005 | Moyen | Appel Redis bloquant sur l'event loop + catch large dans la vérification de révocation | ✅ Corrigé | `boundedElastic` + décision explicite, erreurs aval propagées — `TokenRevocationCheckFilterTest` |
| GW-SEC-006 | Moyen | `X-Correlation-ID` non validé (injection logs/headers) | ✅ Corrigé | Regex `^[A-Za-z0-9._-]{1,64}$` ou UUID généré — `CorrelationIdFilterTest` |
| GW-SEC-007 | Faible | Absence de `Permissions-Policy` | ✅ Corrigé | Header ajouté — `SecurityHeadersFilterTest` |
| GW-SEC-008 | Moyen | `kid` inconnu → fetch JWKS à chaque requête (amplification) | ✅ Corrigé | Cache négatif 60 s (max 1 024 entrées) + cache positif 1 h — `JwksClientTest` |
| GW-SEC-009 | Faible | Double configuration CORS (`spring.graphql.cors` vs `app.cors`) | ✅ Corrigé | Source unique `app.cors.allowed-origins` sur `/**` — `ApiGatewayE2ETest` |
| GW-SEC-010 | Moyen | Configuration prod dangereuse acceptée au démarrage | ✅ Corrigé | `ProductionSecurityValidator` (profil `prod`) — `ProductionSecurityValidatorTest` |
| GW-SEC-011 | Faible | Réponses d'erreur révocation sans charset JSON / chemin brut | ✅ Corrigé | `application/json` UTF-8 + `getRawPath()` — `TokenRevocationCheckFilterTest` |
| GW-SEC-012 | Faible | Fallback mémoire Redis possible en prod via property | ✅ Corrigé | Fail-closed forcé en `prod` — `TokenRevocationCheckFilterTest`, `RateLimitFilterTest` |

**Risques résiduels suivis** (détail dans la revue) : les services aval doivent aussi vérifier JWT/rôles (les clients BFF ne retransmettent pas encore le JWT) ; scrape Prometheus authentifié à prévoir ; chevauchement de clés JWKS ≥ TTL du cache (1 h) ; configuration `trust-forwarded-headers` derrière proxy ; introspection activée par défaut hors `prod` ; santé readiness statique ; rate limiting par IP uniquement.

## 4. Vulnérabilités dépendances corrigées (Trivy)

| Dépendance | CVE | Version vulnérable | Version corrigée | Statut |
| :--- | :--- | :--- | :--- | :--- |
| `org.postgresql:postgresql` | CVE-2026-54291 | 42.7.11 | 42.7.12 | ✅ Corrigé (`pom.xml`) |
| `org.springframework.kafka:spring-kafka` | CVE-2026-41731 | 3.3.14 | 3.3.16 | ✅ Corrigé (`pom.xml`) |

## 5. Risques infra (Phase 1)

| ID | Sévérité | Sujet | Mitigation / Statut |
| :--- | :--- | :--- | :--- |
| INFRA-001 | Faible (local) | Kafka sans authentification en local | Accepté en local uniquement ; production : SASL/TLS + ACL |
| INFRA-002 | Faible (local) | Ports non standards (5433, 6380) | Documenté dans ADR-005 et `infrastructure/README.md` |
| INFRA-003 | Moyen | Image MinIO officielle indisponible → fork SILO | Local uniquement (`docker.io/pgsty/silo`) ; production : S3 managé |
| INFRA-004 | Moyen | CI `npm audit` en `continue-on-error: true` | ✅ Corrigé : audit prod bloquant (`--omit=dev --audit-level=high`), workflows `backend-ci.yml` et `security-scan.yml` avec Trivy bloquant |

## 6. Bonnes pratiques déjà en place

- BCrypt cost 12 + comparaison factice sur `/login` pour éviter l'énumération temporelle.
- JWT RS256 + JWKS ; access token en mémoire Angular uniquement.
- Refresh token haché SHA-256 en DB, rotation + détection de réutilisation.
- Cookie `HttpOnly; Secure; SameSite=Strict` en production.
- `ProductionSecurityValidator` au démarrage en profil `prod`.
- `bypassSecurityTrustHtml` supprimé côté Angular ; SVG assainis via `svg-security.ts`.
- Format d'erreur RFC 7807.
- Probes `/health/live` et `/health/ready` (vérifie PostgreSQL + Redis pour `auth-service` ; `api-gateway` expose `/health/live`, `/health/ready` et `/actuator/health*`).
- API Gateway : CORS unique sur origines exactes, JWT RS256 validé via JWKS avec cache négatif des `kid`, révocation JTI fail-closed, rate limiting Redis fail-closed, headers de sécurité, `X-Correlation-ID` assaini, GraphQL depth/complexity/introspection et RBAC `admin`, `ProductionSecurityValidator` en `prod`.
- CI : `api-gateway-ci.yml` (Maven `verify` + rapports Surefire + Trivy HIGH/CRITICAL, `permissions: contents: read`).