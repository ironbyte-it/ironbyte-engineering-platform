# Spécifications Techniques — Normes Obligatoires

- **Database-per-Service :** bases PostgreSQL isolées (`auth_db`, `portfolio_db`, `blog_db`, `analytics_db`, `notification_db`), migrations versionnées obligatoires (Flyway / Alembic / Laravel Migrations).
- **Sécurité :** JWT **RS256** + JWKS, Access Token `15 min`, Refresh Token en cookie `HttpOnly; SameSite=Strict` avec rotation & détection de réutilisation, BCrypt (cost >= 12), zéro secret dans Git.
- **Conteneurs :** Dockerfiles multi-stage non-root, probes `/health/live` et `/health/ready`, logs JSON avec `X-Correlation-ID`.
