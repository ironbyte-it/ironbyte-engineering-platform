# API Gateway & BFF GraphQL (`api-gateway`)

> **Statut :** Implémenté & testé (Phases A–F, Lot 1) — **132/132 tests passants**  
> **Stack :** Java 21, Spring Boot 4.2.1, Spring Cloud Gateway 2026.0.1, Spring for GraphQL, WebFlux, Redis, JWT RS256 (JJWT 0.12.6) — `:8080`

Point d'entrée unique de la plateforme : routage REST `/api/v1/**` vers les microservices, BFF GraphQL Schema-First sur `/graphql`, sécurité centralisée. Aucune logique métier n'est implémentée ici.

## Démarrage

```powershell
# Prérequis : JDK 21+, Redis local (port 6380 par défaut)
cd backend/api-gateway
./mvnw spring-boot:run
```

- `GET http://localhost:8080/health/live` et `/health/ready` : sondes publiques (`{"status":"UP"}`).
- `GET http://localhost:8080/actuator/health`, `/actuator/metrics`, `/actuator/prometheus`, `/actuator/info` : accessibles avec un JWT valide (sauf `/actuator/health*`).
- `POST http://localhost:8080/graphql` (`Content-Type: application/json`, `{"query":"{ skills { name } }"}`) : requêtes publiques sans jeton, requêtes admin avec `Authorization: Bearer <jwt>`.

En local sans les services aval, les routes REST renvoient `503`/`502` et les requêtes GraphQL renvoient des erreurs typées (`UPSTREAM_UNAVAILABLE`) sans fuite d'URL interne.

## Tests & build

```powershell
cd backend/api-gateway
./mvnw test        # 132 tests : unitaires, intégration, E2E
./mvnw -B verify   # compile, tests, packaging (utilisé par la CI)
```

- `ApiGatewayE2ETest` démarre un vrai serveur Netty (port aléatoire), route vers un stub HTTP aval réel (`com.sun.net.httpserver.HttpServer`) et génère ses propres clés RSA pour les JWT. Seuls Redis et le JWKS distant sont mockés.
- CI : `.github/workflows/api-gateway-ci.yml` (JDK 21, `./mvnw -B verify`, rapports Surefire, Trivy FS scan HIGH/CRITICAL).

## Architecture

### Chaîne de filtres (ordre d'exécution)

| Ordre | Filtre | Responsabilité |
| :--- | :--- | :--- |
| -1000 | `CorrelationIdFilter` | `X-Correlation-ID` sûr (`^[A-Za-z0-9._-]{1,64}$`) ou UUID généré ; propagé en aval et renvoyé au client. |
| -950 | `SecurityHeadersFilter` | `CSP`, `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, `HSTS` (HTTPS uniquement). |
| -800 | `RateLimitFilter` | Rate limiting Redis par minute/IP ; `429` + `Retry-After: 60` + `application/problem+json` (`RATE_LIMIT_EXCEEDED`), fail-closed `503 RATE_LIMIT_STORE_UNAVAILABLE` en prod. |
| -700 | `JwtValidationFilter` | RS256 uniquement via JWKS `auth-service` (kid + cache négatif), issuer et claims `jti,sub,exp,iat,iss` ; `OPTIONS` passe ; `/graphql` accepte l'anonyme sans jeton mais valide tout jeton fourni. |
| -600 | `TokenRevocationCheckFilter` | Vérifie `auth:revoked:jti:<jti>` dans Redis (`boundedElastic`) ; `401 TOKEN_REVOKED`, fail-closed `503` en prod. |

Puis chaîne Spring Security (-100) : CORS centralisé (`app.cors.allowed-origins`, origines exactes, wildcard interdit, credentials autorisés, couvre `/**` dont `/graphql`), CSRF/Basic/form désactivés (API stateless).

### Routes REST (`GatewayConfig`)

| Chemin | Cible | Variable d'environnement | Défaut local |
| :--- | :--- | :--- | :--- |
| `/api/v1/auth/**` | `auth-service` | `APP_GATEWAY_ROUTE_AUTH` | `http://localhost:8081` |
| `/api/v1/portfolio/**`, `/api/v1/projects/**` | `portfolio-service` | `APP_GATEWAY_ROUTE_PORTFOLIO` | `http://localhost:8082` |
| `/api/v1/blog/**`, `/api/v1/community/**` | `blog-community-service` | `APP_GATEWAY_ROUTE_BLOG` | `http://localhost:8083` |
| `/api/v1/media/**` | `media-service` | `APP_GATEWAY_ROUTE_MEDIA` | `http://localhost:8084` |
| `/api/v1/contact/**` | `contact-service` | `APP_GATEWAY_ROUTE_CONTACT` | `http://localhost:8085` |
| `/api/v1/analytics/**` | `analytics-service` | `APP_GATEWAY_ROUTE_ANALYTICS` | `http://localhost:8086` |

Routes publiques (sans jeton) : `/api/v1/auth/login`, `/register`, `/refresh`, `/logout`, `/.well-known/jwks.json`, `/health/**`, `/actuator/health*`. Toutes les autres routes REST exigent un JWT valide et non révoqué. `/graphql` n'est pas routé (servi localement).

### BFF GraphQL (`src/main/resources/graphql/schema.graphqls`)

- **Queries** : `homePage`, `profile`, `skills`, `softSkills`, `languages`, `hobbies`, `experiences`, `certifications`, `values`, `projects`, `project`, `blogPosts`, `blogPost`, `dashboardStats`.
- **Aval REST** : `PortfolioBffClient` (`/api/v1/portfolio/profile|skills|soft-skills|languages|hobbies|experiences|certifications|values`, `/api/v1/projects`), `BlogBffClient` (`/api/v1/blog/posts`, `/api/v1/blog/comments?postIds=`), `AnalyticsBffClient` (`/api/v1/analytics/dashboard`). En-têtes propagés : `X-Correlation-ID`, `Accept-Language` (`fr`/`en`, validé).
- **Anti-N+1** : `BlogCommentsDataLoader` regroupe les commentaires de tous les articles en un seul appel aval par requête.
- **Limites** : profondeur `6` (`QUERY_TOO_DEEP`), complexité `150` (`QUERY_TOO_COMPLEX`), introspection désactivée en prod (`INTROSPECTION_DISABLED`, `__typename` autorisé).
- **RBAC** : `dashboardStats` exige le rôle `admin` (`FORBIDDEN` sinon).
- **Erreurs typées** (extensions `code`, `service`, `status`) : `BAD_USER_INPUT`, `FORBIDDEN`, `NOT_FOUND`, `UPSTREAM_UNAVAILABLE`, `UPSTREAM_ERROR`, `INTERNAL_ERROR` — jamais de stack trace ni d'URL interne.
- **Cache Redis** : requêtes `query` publiques sans `Authorization` et sans erreur, clé `gql:cache:public:<sha256>`, TTL `app.graphql.cache-ttl-seconds` (60 s), fail-open.

## Configuration

| Variable | Défaut | Description |
| :--- | :--- | :--- |
| `SERVER_PORT` | `8080` | Port HTTP. |
| `SPRING_DATA_REDIS_HOST` / `SPRING_DATA_REDIS_PORT` / `SPRING_DATA_REDIS_PASSWORD` | `localhost` / `6380` / vide | Redis (rate limiting, révocation, cache GraphQL). |
| `APP_GATEWAY_ROUTE_*` | `http://localhost:808x` | URLs des services aval (voir tableau des routes). |
| `APP_JWKS_URI` | `http://localhost:8081/api/v1/auth/.well-known/jwks.json` | Endpoint JWKS de `auth-service`. |
| `APP_JWT_ISSUER` | `http://localhost:8081` (dev) ; **obligatoire** en prod | Issuer attendu dans les JWT (`iss`). En prod : HTTPS public explicite, sans fallback domaine. |
| `APP_JWT_AUDIENCE` | `engineering-portfolio-api` (dev) ; **obligatoire** en prod | Audience attendue dans les JWT (`aud`), identique à `APP_JWT_AUDIENCE` de `auth-service`. En prod : valeur non vide explicite. |
| `APP_CORS_ALLOWED_ORIGINS` | `http://localhost:4200,http://localhost:4000` | Origines exactes séparées par des virgules ; `*` interdit. |
| `APP_RATE_LIMIT_LOGIN_PER_MINUTE` / `_REGISTER_` / `_REFRESH_` / `_DEFAULT_` | `20` / `10` / `30` / `100` | Limites par minute. |
| `APP_RATE_LIMIT_TRUST_FORWARDED_HEADERS` | `false` | Faire confiance à `X-Forwarded-For` (proxys de confiance uniquement). |
| `APP_RATE_LIMIT_TRUSTED_PROXIES` | `127.0.0.1,::1` | Proxys autorisés à fournir l'IP client. |
| `APP_REDIS_ALLOW_LOCAL_FALLBACK` | `false` | Fallback mémoire hors prod uniquement (jamais honoré en profil `prod`). |
| `APP_GRAPHQL_MAX_QUERY_DEPTH` | `6` | Profondeur maximale des requêtes. |
| `APP_GRAPHQL_MAX_QUERY_COMPLEXITY` | `150` | Complexité maximale des requêtes. |
| `APP_GRAPHQL_INTROSPECTION_ENABLED` | `true` (forcé `false` en prod) | Autoriser l'introspection (bloquée en prod par `ProductionSecurityValidator`). |
| `APP_GRAPHQL_CACHE_ENABLED` | `true` | Activer le cache Redis des requêtes publiques. |
| `APP_GRAPHQL_CACHE_TTL_SECONDS` | `60` | TTL du cache GraphQL. |

### Profil `prod`

Activer avec `SPRING_PROFILES_ACTIVE=prod`. `ProductionSecurityValidator` fait échouer le démarrage si une règle de sécurité n'est pas respectée :

- introspection activée ou limites GraphQL hors bornes (profondeur > 10, complexité > 500) ;
- aucune origine CORS, wildcard, origine non HTTPS ou avec chemin/credentials ; longueur/format des origines vérifiés ;
- JWKS non HTTPS, avec credentials ou pointant vers localhost/loopback ;
- `APP_JWT_ISSUER` absent, non HTTPS ou pointant vers localhost/loopback (aucune valeur par défaut en prod) ;
- `APP_JWT_AUDIENCE` absent ou vide (aucune valeur par défaut en prod) ;
- `SPRING_DATA_REDIS_HOST` / `SPRING_DATA_REDIS_PASSWORD` absents, hôte localhost/loopback ou mot de passe vide ;
- une des six URLs `APP_GATEWAY_ROUTE_*` absente, invalide, non `http(s)`, avec credentials/query/fragment ou pointant vers localhost/loopback ;
- limite de rate limiting ≤ 0 ;
- `application-prod.yml` exige explicitement `APP_JWKS_URI`, `APP_JWT_ISSUER`, `APP_JWT_AUDIENCE`, `APP_GATEWAY_ROUTE_*` et `APP_CORS_ALLOWED_ORIGINS` (aucun fallback domaine ni localhost), force `introspection-enabled: false`, `health.show-details: never` et active l'export Prometheus.

## Sécurité

- Revue complète et risques résiduels : [`docs/security/api-gateway-security-review.md`](../../docs/security/api-gateway-security-review.md).
- Le gateway n'est **pas** l'unique barrière : chaque microservice doit aussi valider l'identité et les permissions.
- Aucun secret dans Git : tout passe par variables d'environnement.
