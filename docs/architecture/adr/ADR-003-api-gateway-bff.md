# ADR-003 — API Gateway + BFF GraphQL sur `api-gateway`

- **Statut :** Accepté
- **Date :** 2026-12-20
- **Contexte Phase :** Phase 0 / Lot 1

## Contexte

Le frontend Angular agrège aujourd'hui plusieurs ressources pour la page d'accueil (profile, skills, values, projects, blog). Multiplier les appels REST depuis le navigateur augmente la latence et expose les ports internes des services.

## Décision

Créer `backend/api-gateway` (Java 21, Spring Cloud Gateway + Spring for GraphQL) sur le port `8080` comme **point d'entrée unique** :

- **REST** : routage `/api/v1/*` vers chaque microservice.
- **GraphQL** : endpoint `/graphql`, approche Schema-First (`.graphqls`), pour les lectures agrégées et mutations typées métier.
- **Sécurité centralisée** : validation JWT via JWKS (`auth-service`), CORS, headers de sécurité (`CSP`, `X-Frame-Options: DENY`, `nosniff`, `HSTS`), rate limiting Redis, propagation `X-Correlation-ID`.
- **Protection GraphQL** : `maxQueryDepth = 6`, `maxQueryComplexity = 150`, introspection désactivée en production, `DataLoader` anti-N+1, cache Redis pour requêtes publiques.

## Coexistence REST + GraphQL

- **REST** conservé pour : `auth-service` (cookies HttpOnly `/login`, `/refresh`, `/logout`), `media-service` (upload multipart), `contact-service`, webhooks et communications internes.
- **GraphQL** utilisé pour : agrégation Home, listes filtrées (projects, blog), dashboard admin, mutations métier typées.

## Conséquences

### Positives
- Réduction du nombre d'appels réseau depuis Angular.
- Sécurité centralisée et uniforme.
- Possibilité d'évoluer les resolvers sans casser les contrats REST existants.

### Négatives / contraintes
- Le Gateway ne doit **jamais** être la seule barrière de sécurité : chaque microservice vérifie aussi l'identité et les permissions.
- Les règles métier ne doivent pas être dupliquées dans le Gateway/BFF.