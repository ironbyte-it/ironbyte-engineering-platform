# ADR-003 — API Gateway + BFF GraphQL sur `api-gateway`

- **Statut :** Accepté — implémenté (Phases A–F, `backend/api-gateway`)
- **Date :** 2026-12-20 (décision) · 2026-12-28 (implémentation)
- **Contexte Phase :** Phase 0 / Lot 1 (Phase 3)

## Contexte

Le frontend Angular agrège aujourd'hui plusieurs ressources pour la page d'accueil (profile, skills, values, projects, blog). Multiplier les appels REST depuis le navigateur augmente la latence et expose les ports internes des services.

## Décision

Créer `backend/api-gateway` (Java 21, Spring Boot 3.5.16, Spring Cloud Gateway 2025.0.0 + Spring for GraphQL) sur le port `8080` comme **point d'entrée unique** :

- **REST** : routage `/api/v1/*` vers chaque microservice.
- **GraphQL** : endpoint `/graphql`, approche Schema-First (`.graphqls`), pour les lectures agrégées et mutations typées métier.
- **Sécurité centralisée** : validation JWT via JWKS (`auth-service`), CORS, headers de sécurité (`CSP`, `X-Frame-Options: DENY`, `nosniff`, `HSTS`), rate limiting Redis, propagation `X-Correlation-ID`.
- **Protection GraphQL** : `maxQueryDepth = 6`, `maxQueryComplexity = 150`, introspection désactivée en production, `DataLoader` anti-N+1, cache Redis pour requêtes publiques.

## Coexistence REST + GraphQL

- **REST** conservé pour : `auth-service` (cookies HttpOnly `/login`, `/refresh`, `/logout`), `media-service` (upload multipart), `contact-service`, webhooks et communications internes.
- **GraphQL** utilisé pour : agrégation Home, listes filtrées (projects, blog), dashboard admin, mutations métier typées.

## Implémentation (Phases A–F)

### Routage REST (`GatewayConfig`)

| Préfixe | Service cible | Port local |
| :--- | :--- | :--- |
| `/api/v1/auth/**` | `auth-service` | 8081 |
| `/api/v1/portfolio/**`, `/api/v1/projects/**` | `portfolio-service` | 8082 |
| `/api/v1/blog/**`, `/api/v1/community/**` | `blog-community-service` | 8083 |
| `/api/v1/media/**` | `media-service` | 8084 |
| `/api/v1/contact/**` | `contact-service` | 8085 |
| `/api/v1/analytics/**` | `analytics-service` | 8086 |

`/graphql` n'est pas une route Gateway : il est servi localement par le BFF. Les URLs sont externalisées (`app.gateway.*` / `APP_GATEWAY_ROUTE_*`), aucune n'est codée en dur dans la logique.

### Chaîne de filtres WebFlux

Les filtres custom s'exécutent **avant** la chaîne Spring Security (ordre -100), dans un ordre déterministe :

| Ordre | Filtre | Rôle |
| :--- | :--- | :--- |
| -1000 | `CorrelationIdFilter` | Réutilise `X-Correlation-ID` si sûr (`^[A-Za-z0-9._-]{1,64}$`), sinon génère un UUID ; propage à la requête aval et renvoie dans la réponse. |
| -950 | `SecurityHeadersFilter` | `Content-Security-Policy`, `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, `Strict-Transport-Security` (HTTPS uniquement). |
| -800 | `RateLimitFilter` | Compteur Redis par minute et par IP (`login` 20, `register` 10, `refresh` 30, défaut 100) ; `429` + `Retry-After: 60` + `application/problem+json` (`RATE_LIMIT_EXCEEDED`) ; `503 RATE_LIMIT_STORE_UNAVAILABLE` si Redis tombe en prod. |
| -700 | `JwtValidationFilter` | RS256 uniquement via JWKS `auth-service` (kid → clé publique, cache + cache négatif des kid inconnus), vérifie `iss`, `jti`, `sub`, `exp`, `iat`. `OPTIONS` passe (preflight CORS) ; `/graphql` autorise l'anonyme sans header `Authorization` mais valide tout jeton fourni ; `/health/**` et `/actuator/health*` publics ; le reste d'`/actuator/**` exige un jeton. |
| -600 | `TokenRevocationCheckFilter` | Vérifie `auth:revoked:jti:<jti>` dans Redis (`boundedElastic`), `401 TOKEN_REVOKED`, fail-closed `503 REVOCATION_STORE_UNAVAILABLE` en prod. |

`SecurityConfig` centralise le CORS (`corsConfigurationSource`, origines exactes, wildcard interdit, credentials autorisés, méthodes/headers/exposed headers explicites, `maxAge = 3600s`), désactive CSRF/Basic/form/logout et laisse passer les échanges déjà contrôlés (`anyExchange().permitAll()`). **Une seule source CORS** : `app.cors.allowed-origins` — les blocs `spring.graphql.cors.*` ont été retirés pour éviter toute dérive.

### Contrats aval consommés par le BFF

| Client BFF | Appels REST aval | En-têtes propagés |
| :--- | :--- | :--- |
| `PortfolioBffClient` | `GET /api/v1/portfolio/profile`, `/skills`, `/soft-skills`, `/languages`, `/hobbies`, `/experiences`, `/certifications`, `/values`, `GET /api/v1/projects?...` | `X-Correlation-ID`, `Accept-Language: <locale>` |
| `BlogBffClient` | `GET /api/v1/blog/posts?...`, `GET /api/v1/blog/posts/{slug}`, `GET /api/v1/blog/comments?postIds=...` | `X-Correlation-ID`, `Accept-Language` |
| `AnalyticsBffClient` | `GET /api/v1/analytics/dashboard` | `X-Correlation-ID` |

- 404 sur une ressource unitaire → `null` GraphQL ; panne/5xx → erreurs GraphQL typées (`NOT_FOUND`, `UPSTREAM_UNAVAILABLE`, `UPSTREAM_ERROR`).
- Le gateway n'implémente **aucune logique métier** : agrégation, validation d'entrées (`BffInputs`), mapping et gestion d'erreurs uniquement.

### BFF GraphQL (`schema.graphqls`)

- **Queries** : `homePage(locale)`, `profile(locale)`, `skills`, `softSkills(locale)`, `languages(locale)`, `hobbies(locale)`, `experiences(locale)`, `certifications`, `values(locale)`, `projects(category, featured, page, size, locale)`, `project(slug, locale)`, `blogPosts(tag, page, size, locale)`, `blogPost(slug, locale)`, `dashboardStats`.
- **Anti-N+1** : `BlogCommentsDataLoader` (`BatchLoaderRegistry.forName("commentsByPostId")`) regroupe tous les articles d'une requête en **un seul** `GET /api/v1/blog/comments?postIds=...` ; `commentCount` et `comments` partagent le même chargement.
- **Limites** : `TypedQueryDepthInstrumentation` (`QUERY_TOO_DEEP`, défaut 6), `TypedQueryComplexityInstrumentation` (`QUERY_TOO_COMPLEX`, défaut 150), `IntrospectionGuardInstrumentation` (`INTROSPECTION_DISABLED`, `__typename` autorisé) — chaînés dans `ChainedInstrumentation`.
- **Erreurs typées** (`BffExceptionResolver`, `GraphqlErrorBuilder` + `ErrorType`) : `BAD_USER_INPUT` (validation), `FORBIDDEN` (`dashboardStats` hors rôle `admin`), `NOT_FOUND`/`UPSTREAM_UNAVAILABLE`/`UPSTREAM_ERROR` (extensions `code`, `service`, `status`), `INTERNAL_ERROR` masqué (« An unexpected error occurred »). Aucune stack trace, URL interne ou message d'exception technique renvoyé au client ; corrélation journalisée côté serveur.
- **Cache Redis** (`GraphQlQueryCacheInterceptor`) : seules les requêtes `query` uniques, sans header `Authorization`, sans erreur et avec champs sélectionnés sont mises en cache sous `gql:cache:public:<sha256>` avec TTL `app.graphql.cache-ttl-seconds` (60 s). Lecture/écriture fail-open (Redis indisponible → appel aval normal).
- **Contexte** : `GraphQlContextInterceptor` injecte `correlationId` et `GraphQlUser` (subject, role) issus des attributs `jwt.*`.

### Durcissement production

- `ProductionSecurityValidator` (`@PostConstruct`, profil `prod` uniquement, testé) fait échouer le démarrage si : introspection activée, `max-query-depth` hors [1, 10], `max-query-complexity` hors [1, 500], TTL de cache ≤ 0 alors que le cache est activé, origine CORS absente/wildcard/http/avec chemin, JWKS non HTTPS ou avec credentials, limite de rate limiting ≤ 0.
- `application-prod.yml` : `introspection-enabled: false`, `health.show-details: never`, Prometheus activé, `APP_CORS_ALLOWED_ORIGINS` et secrets fournis par l'environnement.
- Aucun secret dans Git : tout passe par variables d'environnement (`.env*`, `*.pem`, `*.key` ignorés).
- Redis fail-closed en prod pour rate limiting et révocation ; `app.redis.allow-local-fallback` n'est jamais honoré en profil `prod`.

### Tests & CI

- **132 tests** (`mvnw verify`, JDK 21 en CI) : unitaires, intégration Spring Boot (`GraphQlBffIntegrationTest`) et E2E `ApiGatewayE2ETest` (serveur Netty aléatoire, stub HTTP aval réel, JWT RS256 généré, CORS preflight, agrégation `homePage`, DataLoader, RBAC, proxying REST, introspection, 429, Actuator).
- `.github/workflows/api-gateway-ci.yml` : JDK 21 Temurin, cache Maven, `./mvnw -B verify`, upload des rapports Surefire, puis Trivy FS scan HIGH/CRITICAL bloquant.

## Conséquences

### Positives
- Réduction du nombre d'appels réseau depuis Angular.
- Sécurité centralisée et uniforme, testée de bout en bout.
- Possibilité d'évoluer les resolvers sans casser les contrats REST existants.
- Contrats aval explicites : les futurs services (Phases 4 à 6) savent exactement quels endpoints et en-têtes implémenter.

### Négatives / contraintes
- Le Gateway ne doit **jamais** être la seule barrière de sécurité : chaque microservice vérifie aussi l'identité et les permissions (`Authorization` ou identité dérivée du JWT).
- Les règles métier ne doivent pas être dupliquées dans le Gateway/BFF.
- Tant que les services aval n'existent pas, le BFF est testé contre des stubs HTTP ; les contrats devront être vérifiés par des tests de contrat dès la Phase 4.
- Le JWT n'est pas encore retransmis aux services aval par le BFF (seuls `X-Correlation-ID` et `Accept-Language` le sont) : `dashboardStats` est protégé côté gateway, mais `analytics-service` devra aussi vérifier l'identité en Phase 6.
