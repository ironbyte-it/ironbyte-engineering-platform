# API Gateway & BFF GraphQL (`api-gateway`)

> **Statut :** Planifié (Lot 1)  
> **Stack cible :** Java 21 + Spring Cloud Gateway + Spring for GraphQL (`:8080`)

## Responsabilités
- Point d'entrée unique `/api/v1/*` et `/graphql`.
- Validation des JWT RS256 via le endpoint JWKS de `auth-service` (`/.well-known/jwks.json`).
- CORS centralisé, Rate Limiting Redis, propagation `X-Correlation-ID`.
- BFF GraphQL Schema-First avec `BatchLoader`/`DataLoader`, cache Redis, `maxQueryDepth = 6`, `maxQueryComplexity = 150`.
