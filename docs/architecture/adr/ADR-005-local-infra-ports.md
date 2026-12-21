# ADR-005 — Infrastructure locale Docker Compose et ports non standards

- **Statut :** Accepté
- **Date :** 2026-12-20
- **Contexte Phase :** Phase 1 (Infrastructure locale)

## Contexte

Sur la machine de développement Windows, les ports `5432` (PostgreSQL) et `6379` (Redis) sont occupés par des services locaux existants. Par ailleurs, les images officielles MinIO ne sont plus librement accessibles sur Docker Hub / Quay.

## Décision

- Utiliser **Docker Compose** (`infrastructure/docker-compose.yml`, projet `ironbyte-local-infrastructure`) pour l'infrastructure locale uniquement.
- Mapper les ports hôtes suivants :
  - PostgreSQL : `127.0.0.1:5433 -> 5432`
  - Redis : `127.0.0.1:6380 -> 6380`
  - Kafka : `127.0.0.1:9092 -> 9092`
  - MinIO/SILO API : `127.0.0.1:9000 -> 9000`
  - MinIO/SILO Console : `127.0.0.1:9001 -> 9001`
- Remplacer l'image MinIO officielle par **PGSTY SILO** (`docker.io/pgsty/silo:RELEASE.2026-12-16T00-00-00Z`), fork compatible S3 et compatible avec les variables `MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD`.
- Un seul serveur PostgreSQL local héberge les 6 bases isolées avec 6 rôles distincts.

## Conséquences

### Positives
- Infrastructure locale reproductible en une commande (`docker compose up -d`).
- Aucun conflit avec les services locaux Windows.
- Les services backend tournant hors Docker utilisent `localhost:5433` et `localhost:6380` ; ceux lancés dans Docker utilisent les noms de service (`postgres:5432`, `redis:6380`).

### Négatives / contraintes
- Les ports hôtes ne sont pas standards : toute documentation et configuration locale doit refléter `5433` et `6380`.
- SILO est un fork communautaire : ne pas l'utiliser tel quel en production (prévoir MinIO/S3 managé ou Helm chart dédié).

## Références

- `infrastructure/README.md`
- `.env.example`