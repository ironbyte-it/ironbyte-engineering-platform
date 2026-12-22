# Threat Model & Security Audit Tracker

> Référence : [AUTHENTICATION_AND_SECURITY.md](../technical-specification/AUTHENTICATION_AND_SECURITY.md)
> Phase : Phase 0 (initial) → mis à jour à chaque correction

## 1. Actifs critiques

- Comptes utilisateurs et rôles (`auth_db.users`)
- Refresh tokens (`auth_db.refresh_tokens`) et access tokens JWT
- Clés privées RSA de signature JWT
- Contenus éditoriaux (articles, commentaires, projets)
- Médias stockés (MinIO/SILO)
- Secrets d'infrastructure (`.env.infrastructure`, secrets K8s)

## 2. Surface d'attaque

| Surface | Menaces principales |
| :--- | :--- |
| Auth Service (`/api/v1/auth/*`) | Brute force, énumération d'emails, vol de refresh token, race condition rotation, JWT forgé/replay |
| API Gateway | Bypass rate limit, CORS mal configuré, GraphQL DoS (deep/complex queries) |
| Frontend Angular | XSS (SVG, HTML dynamique, URLs YouTube), stockage token |
| Microservices métier | IDOR, absence de RBAC backend, injection SQL, validation entrées |
| Kafka | Publication non autorisée, traitement en double (non-idempotence) |
| Redis | Exposition réseau, fuite de sessions/JTI |
| MinIO/SILO | Upload de fichiers malveillants, path traversal, accès public non contrôlé |
| Docker/K8s | Conteneurs root, secrets dans images, ports exposés |
| CI/CD | Dépendances vulnérables, secrets dans workflows |

## 3. Suivi des vulnérabilités (SEC-001 à SEC-006)

| ID | Sévérité | Sujet | Statut | Fichier cible |
| :--- | :--- | :--- | :--- | :--- |
| SEC-001 | Élevé | Révocation JWT non fiable si Redis indisponible (fallback mémoire) | À corriger (Phase 2) | `TokenRevocationService.java` |
| SEC-002 | Moyen | CSRF désactivé globalement alors que `/refresh` et `/logout` utilisent un cookie | À corriger (Phase 2) | `SecurityConfig.java` |
| SEC-003 | Moyen | Race condition sur rotation des refresh tokens | À corriger (Phase 2) | `AuthService.java`, `RefreshTokenRepository.java` |
| SEC-004 | Moyen | Validation JWT incomplète (issuer non vérifié, alg non strict) | À corriger (Phase 2) | `JwtService.java` |
| SEC-005 | Moyen | Absence de rate limiting sur `/login`, `/register`, `/refresh` | À corriger (Phase 2) | `AuthController.java`, `SecurityConfig.java` |
| SEC-006 | Moyen | Changement de rôle / désactivation ne révoque pas les access tokens | À corriger (Phase 2) | `AuthService.java` |

## 4. Risques infra identifiés (Phase 1)

| ID | Sévérité | Sujet | Mitigation prévue |
| :--- | :--- | :--- | :--- |
| INFRA-001 | Faible (local) | Kafka sans authentification en local | Accepté en local uniquement ; production : SASL/TLS + ACL |
| INFRA-002 | Faible (local) | Ports non standards (5433, 6380) | Documenté dans ADR-005 et `infrastructure/README.md` |
| INFRA-003 | Moyen | Image MinIO officielle indisponible → fork SILO | Local uniquement ; production : stockage S3 managé |
| INFRA-004 | Moyen | CI `npm audit` en `continue-on-error: true` | À corriger en Phase 1 (GitHub Actions) |

## 5. Bonnes pratiques déjà en place

- BCrypt cost 12 + comparaison factice sur login pour éviter l'énumération.
- JWT RS256 + JWKS ; access token en mémoire Angular uniquement.
- Refresh token haché SHA-256 en DB, rotation + détection de réutilisation.
- Cookie `HttpOnly; Secure; SameSite=Strict` en production.
- `ProductionSecurityValidator` au démarrage en profil `prod`.
- `bypassSecurityTrustHtml` supprimé côté Angular ; SVG assainis via `svg-security.ts`.
- Format d'erreur RFC 7807.