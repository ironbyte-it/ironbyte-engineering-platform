# ADR-002 — Authentification JWT RS256 + Refresh Token en cookie HttpOnly

- **Statut :** Accepté
- **Date :** 2026-12-20
- **Contexte Phase :** Phase 0 (Architecture) / Phase 2 (Auth Service)

## Contexte

L'application Angular (SSR + Admin) a besoin d'une authentification fiable, compatible avec un futur API Gateway multi-services, sans stocker de secrets dans le navigateur.

## Décision

- **Access Token** : JWT signé **RS256** (clé privée uniquement dans `auth-service`), durée `15 min`.
- **Clé publique** exposée via `GET /.well-known/jwks.json` pour validation par `api-gateway` et les autres services.
- **Refresh Token** : token opaque généré avec `SecureRandom`, stocké **haché SHA-256** dans `refresh_tokens` (PostgreSQL), envoyé au client dans un cookie `HttpOnly; Secure; SameSite=Strict` (en production), `Path=/api/v1/auth`.
- **Rotation** à chaque `/refresh`, avec détection de réutilisation : si un token déjà rotaté/révoqué est présenté, toute la `familyId` est révoquée.
- **Stockage côté Angular** : Access Token en mémoire uniquement (`AuthService.accessToken`), jamais dans `localStorage`/`sessionStorage`.
- **Logout** : révocation du refresh token en PostgreSQL + blacklist du `jti` de l'access token dans Redis + suppression du cookie.

## Conséquences

### Positives
- Aucun token sensible persistant dans le navigateur (hors cookie HttpOnly).
- Rotation et détection de réutilisation limitent l'impact d'un vol de refresh token.
- Découplage : l'API Gateway peut valider les JWT via JWKS sans appeler `auth-service` à chaque requête.

### Négatives / contraintes
- Redis est requis pour la révocation immédiate des access tokens en production (pas de fallback mémoire silencieux).
- La rotation des clés RSA doit être planifiée (support de plusieurs `kid` dans JWKS).

## Liens

- SEC-001 : fiabilité de la révocation Redis en production.
- SEC-003 : race condition sur la rotation des refresh tokens (verrou pessimiste).
- SEC-004 : validation complète des claims JWT (issuer, exp, jti, alg).