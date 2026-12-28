# Contrats API REST & GraphQL

- **Préfixe REST :** `/api/v1/...` via `api-gateway` (`:8080`)
- **Endpoint GraphQL :** `/graphql` via `api-gateway` (Schema-First, `maxQueryDepth = 6`, `maxQueryComplexity = 150`)
- **Santé :** `GET /health/live`, `GET /health/ready` (publics, `{"status":"UP"}`) et `/actuator/health*` (publics)
- **Corrélation :** en-tête `X-Correlation-ID` accepté (`^[A-Za-z0-9._-]{1,64}$`) ou généré (UUID), propagé aux services aval et renvoyé dans la réponse.
- **CORS :** origines exactes configurées via `APP_CORS_ALLOWED_ORIGINS` (jamais `*`), credentials autorisés, méthodes `GET/POST/PUT/PATCH/DELETE/OPTIONS`, headers autorisés `Authorization`, `Content-Type`, `X-Correlation-ID`, `X-CSRF-Token`, headers exposés `Retry-After`, `X-Correlation-ID`.

## Format d'erreur unifié (RFC 7807)

```json
{
  "timestamp": "2026-12-17T00:00:00Z",
  "status": 422,
  "error": "Validation Error",
  "code": "VALIDATION_FAILED",
  "message": "Invalid input parameters",
  "path": "/api/v1/auth/register",
  "details": [{ "field": "email", "reason": "must be a well-formed email address" }]
}
```

### Codes d'erreur du gateway

| Statut | Code | Contexte |
| :--- | :--- | :--- |
| 401 | `MISSING_TOKEN` | Route protégée sans header `Authorization: Bearer ...` (ou header vide/non Bearer). |
| 401 | `INVALID_TOKEN` | Signature, algorithme (RS256 uniquement), issuer ou claims invalides — message générique `Token invalide`. |
| 401 | `TOKEN_EXPIRED` | JWT expiré. |
| 401 | `TOKEN_REVOKED` | JTI présent dans Redis (`auth:revoked:jti:<jti>`). |
| 429 | `RATE_LIMIT_EXCEEDED` | Limite par minute dépassée (`Retry-After: 60`, `Content-Type: application/problem+json`). |
| 503 | `RATE_LIMIT_STORE_UNAVAILABLE` | Redis indisponible (fail-closed hors fallback local). |
| 503 | `REVOCATION_STORE_UNAVAILABLE` | Redis indisponible pour la vérification de révocation (fail-closed). |
| 503 | `JWKS_UNAVAILABLE` | JWKS `auth-service` injoignable ou clé introuvable. |

## Routes REST routées

| Préfixe | Service cible | Auth gateway |
| :--- | :--- | :--- |
| `/api/v1/auth/login`, `/register`, `/refresh`, `/logout`, `/.well-known/jwks.json` | `auth-service` | Public |
| `/api/v1/auth/**` (reste) | `auth-service` | JWT requis |
| `/api/v1/portfolio/**`, `/api/v1/projects/**` | `portfolio-service` | JWT requis |
| `/api/v1/projects` | `portfolio-service` | Lecture publique côté BFF ; accès REST direct via gateway : JWT requis |
| `/api/v1/blog/**` | `blog-community-service` | JWT requis |
| `/api/v1/community/**` | `blog-community-service` | JWT requis |
| `/api/v1/media/**` | `media-service` | JWT requis |
| `/api/v1/contact/**` | `contact-service` | JWT requis |
| `/api/v1/analytics/**` | `analytics-service` | JWT requis |
| `/graphql` | BFF local (non routé) | Anonyme sans header `Authorization` ; tout jeton fourni est validé (401 sinon) |
| `/health/**`, `/actuator/health*` | Gateway | Public |
| `/actuator/metrics`, `/actuator/prometheus`, `/actuator/info` | Gateway | JWT requis |

## Contrats REST consommés par le BFF GraphQL

Les services aval doivent exposer (Phases 4 à 6) :

| Méthode & chemin | Réponse | En-têtes attendus |
| :--- | :--- | :--- |
| `GET /api/v1/portfolio/profile` | `Profile` (`firstName`, `lastName`, `title`, `description`, `techStack[]`, `email`, `phone`, `location`, `linkedin`, `github`) | `Accept-Language: fr\|en`, `X-Correlation-ID` |
| `GET /api/v1/portfolio/skills` | `Skill[]` (`id`, `name`, `category`, `level`) | `X-Correlation-ID` |
| `GET /api/v1/portfolio/soft-skills` | `SoftSkill[]` (`id`, `title`, `description`, `icon`) | `X-Correlation-ID` |
| `GET /api/v1/portfolio/languages` | `Language[]` (`id`, `name`, `level`, `percentage`, `flag`) | `X-Correlation-ID` |
| `GET /api/v1/portfolio/hobbies` | `Hobby[]` (`id`, `name`, `icon`) | `X-Correlation-ID` |
| `GET /api/v1/portfolio/experiences` | `Experience[]` | `X-Correlation-ID` |
| `GET /api/v1/portfolio/certifications` | `Certification[]` | `X-Correlation-ID` |
| `GET /api/v1/portfolio/values` | `ValueCard[]` | `Accept-Language`, `X-Correlation-ID` |
| `GET /api/v1/projects?page&size&category&featured` | `{ items: Project[], total, page, size, totalPages }` | `Accept-Language`, `X-Correlation-ID` |
| `GET /api/v1/projects/{slug}` | `Project` ou `404` | `Accept-Language`, `X-Correlation-ID` |
| `GET /api/v1/blog/posts?page&size&tag` | `{ items: BlogPost[], total, page, size, totalPages }` | `Accept-Language`, `X-Correlation-ID` |
| `GET /api/v1/blog/posts/{slug}` | `BlogPost` ou `404` | `Accept-Language`, `X-Correlation-ID` |
| `GET /api/v1/blog/comments?postIds=1,2,3` | `Comment[]` (tous les articles demandés en un appel) | `X-Correlation-ID` |
| `GET /api/v1/analytics/dashboard` | `DashboardStats` (`totalProjects`, `totalPosts`, `totalMessages`, `unreadMessages`, `totalComments`, `totalVisits`, `generatedAt`) | `X-Correlation-ID` |

Un `404` sur une ressource unitaire (`profile`, `project`, `blogPost`) produit `null` côté GraphQL. Toute autre erreur produit une erreur GraphQL typée (`NOT_FOUND`, `UPSTREAM_UNAVAILABLE`, `UPSTREAM_ERROR`) avec `extensions: { code, service, status }`.

## GraphQL (`/graphql`)

Requête : `POST /graphql`, `Content-Type: application/json`, corps `{"query": "...", "variables": {...}}`.

```graphql
query HomePage($locale: String) {
  homePage(locale: $locale) {
    profile { firstName lastName title description techStack email location linkedin github }
    skills { id name category level }
    featuredProjects { id slug title shortDescription technologies }
    latestPosts { id slug title excerpt publishedAt readingTime tags }
  }
}
```

```graphql
query BlogPosts($tag: String, $page: Int, $size: Int) {
  blogPosts(tag: $tag, page: $page, size: $size) {
    total page size totalPages
    items {
      id slug title excerpt content author publishedAt readingTime tags coverImage
      commentCount
      comments { id authorName content createdAt replies { id authorName content createdAt } }
    }
  }
}
```

```graphql
# Nécessite Authorization: Bearer <jwt> avec le rôle admin
query Dashboard {
  dashboardStats { totalProjects totalPosts totalMessages unreadMessages totalComments totalVisits generatedAt }
}
```

Autres queries disponibles : `profile(locale)`, `skills`, `softSkills(locale)`, `languages(locale)`, `hobbies(locale)`, `experiences(locale)`, `certifications`, `values(locale)`, `projects(category, featured, page, size, locale)`, `project(slug, locale)`, `blogPost(slug, locale)`.

### Règles GraphQL

- **Profondeur max :** 6 → erreur `QUERY_TOO_DEEP`.
- **Complexité max :** 150 → erreur `QUERY_TOO_COMPLEX`.
- **Introspection :** désactivée en production → erreur `INTROSPECTION_DISABLED` (`__typename` reste autorisé).
- **Locale :** `fr` (défaut) ou `en`, transmise en `Accept-Language`.
- **Pagination :** `page` entre 0 et 10 000, `size` entre 1 et 50 ; valeurs hors bornes → `BAD_USER_INPUT`. `locale` ∈ {`fr`, `en`}, slug `^[A-Za-z0-9][A-Za-z0-9_-]{0,99}$`, filtres `category`/`tag` limités à 50 caractères (`^[\p{L}\p{N}][\p{L}\p{N} _.'&+#()-]{0,49}$`).
- **Cache :** seules les queries uniques sans `Authorization` et sans erreur sont mises en cache 60 s (clé Redis `gql:cache:public:<sha256>`).

### Format des erreurs GraphQL

```json
{
  "data": { "dashboardStats": null },
  "errors": [
    {
      "message": "Administrator role required",
      "path": ["dashboardStats"],
      "extensions": { "code": "FORBIDDEN", "classification": "DataFetchingException" }
    }
  ]
}
```

Codes : `BAD_USER_INPUT`, `FORBIDDEN`, `NOT_FOUND`, `UPSTREAM_UNAVAILABLE`, `UPSTREAM_ERROR`, `INTERNAL_ERROR` (message masqué), `QUERY_TOO_DEEP`, `QUERY_TOO_COMPLEX`, `INTROSPECTION_DISABLED`. Les erreurs amont ajoutent `service` et `status` ; aucune stack trace ni URL interne n'est exposée.
