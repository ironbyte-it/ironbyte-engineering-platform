# Ironbyte local infrastructure

This Compose stack is a **local development baseline**, not a production deployment.
It starts PostgreSQL, Redis, Kafka in single-node KRaft mode, and MinIO (PGSTY SILO).

## 1. Requirements

- Docker Desktop (Windows/macOS) or Docker Engine + Compose plugin (Linux)
- At least 8 GB RAM recommended when running Kafka with the other services

## 2. Configure secrets

From the repository root, copy `.env.infrastructure.example` to `.env.infrastructure`.
Replace every `CHANGE_ME` value with a unique local password. Do not commit `.env.infrastructure`.

PowerShell:

```powershell
Copy-Item .env.infrastructure.example .env.infrastructure
notepad .env.infrastructure
```

## 3. Start the infrastructure

Run from the repository root:

```bash
docker compose --env-file .env.infrastructure -f infrastructure/docker-compose.yml config
docker compose --env-file .env.infrastructure -f infrastructure/docker-compose.yml up -d
```

Check status and logs:

```bash
docker compose --env-file .env.infrastructure -f infrastructure/docker-compose.yml ps
docker compose --env-file .env.infrastructure -f infrastructure/docker-compose.yml logs -f postgres redis kafka minio
```

Stop without deleting data:

```bash
docker compose --env-file .env.infrastructure -f infrastructure/docker-compose.yml down
```

Delete all local data (DESTRUCTIVE):

```bash
docker compose --env-file .env.infrastructure -f infrastructure/docker-compose.yml down -v
```

## 4. Endpoints

| Component | Host endpoint | Notes |
|---|---|---|
| PostgreSQL | localhost:5433 | Six databases, six application roles (host port 5433 because 5432 is occupied on Windows) |
| Redis | localhost:6380 | Password required (host port 6380 because 6379 is occupied on Windows) |
| Kafka | localhost:9092 | Local host listener; single broker, development only |
| MinIO / SILO API | http://localhost:9000 | S3-compatible API |
| MinIO / SILO Console | http://localhost:9001 | Use local root credentials from `.env.infrastructure` |

All published ports bind to `127.0.0.1`, so they are not intentionally exposed on the LAN.
Kafka has no authentication in this local-only setup. Do not expose this listener publicly or reuse this configuration in production.

## 5. Database ownership

| Service | Database | Login |
|---|---|---|
| Auth | auth_db | auth_user |
| Portfolio | portfolio_db | portfolio_user |
| Blog & Community | blog_db | blog_user |
| Media | media_db | media_user |
| Contact | contact_db | contact_user |
| Analytics | analytics_db | analytics_user |

The initialization script runs only when the PostgreSQL data volume is first created. If you change database passwords later, changing `.env.infrastructure` does not automatically change existing PostgreSQL roles. Use `SQL ALTER ROLE ... PASSWORD ...` or recreate the local volume (which deletes local database data).

## 6. Connect the current Auth Service

The current `application-local.yml` deliberately uses an in-memory H2 database and disables Redis/Kafka auto-configuration. Do not use the `local` Spring profile when you want to test against this infrastructure.

Run the Auth Service with the base configuration (for example, active profile `infra`) and set these environment variables in your IDE or terminal:

```env
SPRING_PROFILES_ACTIVE=infra
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/auth_db
SPRING_DATASOURCE_USERNAME=auth_user
SPRING_DATASOURCE_PASSWORD=<same value as AUTH_DB_PASSWORD>
SPRING_DATA_REDIS_HOST=localhost
SPRING_DATA_REDIS_PORT=6380
SPRING_DATA_REDIS_PASSWORD=<same value as REDIS_PASSWORD>
SPRING_KAFKA_BOOTSTRAP_SERVERS=localhost:9092
APP_KAFKA_ENABLED=true
```

The `infra` profile name is intentional: there is no `application-infra.yml` in this starter, so Spring uses `application.yml` without loading the H2-only `application-local.yml`.

Before running Auth Service, verify that its JWT development-key settings and bootstrap-admin settings are appropriate for your local environment. Never use development keys or bootstrap credentials in production.

## 7. MinIO buckets

After opening the MinIO / SILO Console at http://localhost:9001, create a development bucket named `ironbyte-media-local`. Later, create service-specific users/policies and separate buckets if the Media Service design requires them. Do not use the root account from application code.

## 8. Important limitations

- Kafka is one broker with replication factor 1: it cannot provide broker high availability.
- PostgreSQL is one local server with separate databases, not six independent PostgreSQL clusters.
- Redis and MinIO are single instances without production failover.
- No Kubernetes, TLS termination, production secrets manager, automated backup, or monitoring stack is included yet.
- PostgreSQL initialization scripts are not rerun for an existing data volume.
- Local compose sets `no-new-privileges`, memory/CPU/PID limits and JSON log rotation, but images are tag-pinned (not digest-pinned), containers are not read-only, and secrets are passed through environment variables. Use a dedicated production deployment/compose with registry digests, secret files or a secrets manager, read-only root filesystems and TLS instead of reusing this file as-is.
- Redis still receives its password on the `redis-server` command line inside the container; the healthcheck uses `REDISCLI_AUTH` instead of `-a`. Treat local compose credentials as disposable.

## 9. Environment variables template (`.env.example`)

Copy the block below into `.env.example`:

```env
# ==============================================================================
# IronByte Engineering Platform — Environment Variables Template
# Copy this file to `.env` for local overrides (never commit real `.env` files).
# ==============================================================================

# --- Spring Profile (`local` | `infra` | `dev` | `prod`) ---
SPRING_PROFILES_ACTIVE=infra

# --- PostgreSQL (Database-per-Service) ---
# Host port is 5433 because 5432 is occupied on the Windows dev machine.
POSTGRES_USER=ironbyte_admin
POSTGRES_PASSWORD=REPLACE_WITH_LOCAL_OR_PROD_DB_PASSWORD
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5433/auth_db
SPRING_DATASOURCE_USERNAME=auth_user
SPRING_DATASOURCE_PASSWORD=REPLACE_WITH_AUTH_DB_PASSWORD

# --- Redis (Access Token JTI Revocation / Rate Limiting) ---
# Host port is 6380 because 6379 is occupied on the Windows dev machine.
SPRING_DATA_REDIS_HOST=localhost
SPRING_DATA_REDIS_PORT=6380
SPRING_DATA_REDIS_PASSWORD=REPLACE_WITH_REDIS_PASSWORD

# --- Kafka (Domain Events) ---
# Production with APP_KAFKA_ENABLED=true MUST set an explicit non-loopback SPRING_KAFKA_BOOTSTRAP_SERVERS.
APP_KAFKA_ENABLED=false
SPRING_KAFKA_BOOTSTRAP_SERVERS=localhost:9092

# --- Auth Service JWT (RS256) ---
# Local dev can use APP_JWT_AUTO_GENERATE_DEV_KEYS=true.
# Production MUST set APP_JWT_AUTO_GENERATE_DEV_KEYS=false, an explicit APP_JWT_ISSUER
# (public HTTPS URL), an explicit APP_JWT_AUDIENCE, an explicit APP_JWT_KEY_ID, and supply
# RSA PKCS#8 / X.509 PEM keys:
APP_JWT_ISSUER=http://localhost:8081
# Expected `aud` claim; emitted by auth-service and verified by the gateway.
APP_JWT_AUDIENCE=engineering-portfolio-api
APP_JWT_KEY_ID=
APP_JWT_ACCESS_EXP_SECONDS=900
APP_JWT_REFRESH_EXP_SECONDS=604800
APP_JWT_AUTO_GENERATE_DEV_KEYS=true
APP_JWT_PRIVATE_KEY_PEM=
APP_JWT_PUBLIC_KEY_PEM=
# Or file paths mounted from Kubernetes Secrets / Vault:
APP_JWT_PRIVATE_KEY_PATH=
APP_JWT_PUBLIC_KEY_PATH=
# Optional retired public keys kept for verification during zero-downtime key rotation:
# comma-separated "kid=<PEM file path or inline PEM>" entries.
APP_JWT_RETIRED_PUBLIC_KEYS=
# Scheduled cleanup of expired refresh-token rows (milliseconds).
APP_JWT_REFRESH_CLEANUP_INTERVAL_MS=3600000
APP_JWT_REFRESH_CLEANUP_INITIAL_DELAY_MS=60000

# --- Cookies & CORS ---
# Production MUST set APP_COOKIE_SECURE=true, APP_COOKIE_SAME_SITE=Strict, and HTTPS origins only:
APP_COOKIE_SECURE=false
APP_COOKIE_SAME_SITE=Lax
APP_CORS_ALLOWED_ORIGINS=http://localhost:4200,http://localhost:4000

# --- Optional Dev-Only Bootstrap Admin (MUST remain false in production) ---
APP_BOOTSTRAP_ADMIN_ENABLED=false
APP_BOOTSTRAP_ADMIN_USERNAME=Othmane Admin
APP_BOOTSTRAP_ADMIN_EMAIL=admin@portfolio.com
APP_BOOTSTRAP_ADMIN_PASSWORD=

# --- Local infrastructure host ports (for services running outside Docker) ---
POSTGRES_HOST_PORT=5433
REDIS_HOST_PORT=6380
KAFKA_HOST_PORT=9092
MINIO_API_PORT=9000
MINIO_CONSOLE_PORT=9001
```

Verify Redis connectivity with:

```powershell
docker exec -it ironbyte-redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli ping'
```