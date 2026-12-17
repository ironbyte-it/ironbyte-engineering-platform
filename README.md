# IronByte Engineering Platform

Monorepo de la plateforme **IronByte Engineering Portfolio** — architecture microservices polyglotte avec BFF GraphQL, événementiel Kafka, cache Redis, stockage objet S3/MinIO et frontend Angular 21 SSR.

---

## Structure du Dépôt

```text
ironbyte-engineering-platform/
├── frontend/
│   └── angular-app/                    # Angular 21 + SSR + i18n (EN/FR) + Three.js
├── backend/
│   ├── api-gateway/                    # [Lot 1] Spring Cloud Gateway + Spring for GraphQL (:8080)
│   ├── auth-service/                   # [Lot 1] Java 21 / Spring Boot 3.5 + JWT RS256 + JWKS (:8081)
│   ├── portfolio-service/              # [Lot 2] Python / FastAPI + PostgreSQL
│   ├── blog-community-service/         # [Lot 3] PHP / Laravel 11 + PostgreSQL + Kafka
│   ├── contact-notification-service/   # [Lot 4] Java / Spring Boot + Kafka Consumer
│   ├── analytics-service/              # [Lot 4] Python / FastAPI + Kafka Consumer
│   └── media-service/                  # [Lot 3] Python / FastAPI + MinIO/S3
├── infrastructure/
│   ├── docker/                         # Compose modulaire (infra, auth, frontend, tools) + Postgres init
│   ├── kubernetes/                     # Manifests Kubernetes (frontend, services, ingress)
│   └── kafka/                          # Conventions de topics, schémas & Dead Letter Topics
├── docs/
│   ├── architecture/                   # Architecture globale & rapport d'avancement
│   ├── api/                            # Contrats REST (RFC 7807) & schéma GraphQL
│   └── technical-specification/        # Cahier technique & normes d'ingénierie
├── tests/
│   ├── integration/                    # Tests de contrats & intégration inter-services
│   └── e2e/                            # Tests end-to-end Playwright
├── .github/workflows/                  # Pipelines CI/CD GitHub Actions
├── scripts/                            # Scripts de gestion Docker (PowerShell & Bash)
├── Run-Portfolio.bat                   # Lanceur Windows 1-Clic (menu interactif Docker)
└── docker-compose.yml                  # Orchestrateur Docker Compose racine
```

---

## Démarrage Rapide Docker (Single Service ou Full Stack)

### 1. Double-clic Windows (1-Clic)
Lancez [Run-Portfolio.bat](./Run-Portfolio.bat) pour ouvrir le menu interactif :
- `[1]` Lancer **TOUTE la stack** (`frontend`, `auth-service`, `postgres`, `redis`, `kafka`, `minio`)
- `[2]` Lancer **TOUT + Dev UIs** (`Adminer :8088`, `Kafka UI :8089`)
- `[3]` Lancer **UN SEUL service** : `auth-service` (+ `postgres` + `redis`)
- `[4]` Lancer **UN SEUL service** : `frontend` Angular SSR (`:4000`)
- `[5]` Lancer uniquement l'infrastructure (`postgres`, `redis`, `kafka`, `minio`)

### 2. Ligne de commande
```powershell
# Lancer toute la plateforme
.\scripts\docker-manager.ps1 -Action up -Target all

# Lancer uniquement Auth Service (+ Postgres + Redis)
.\scripts\docker-manager.ps1 -Action up -Target auth

# Lancer uniquement Frontend Angular SSR
.\scripts\docker-manager.ps1 -Action up -Target frontend

# Reconstruire un seul service sans toucher aux autres
.\scripts\docker-manager.ps1 -Action rebuild -Target auth-service
```

Copiez `.env.example` vers `.env` si vous souhaitez personnaliser les variables d'environnement locales (ne jamais commiter `.env`).

---

## Documentation
- [Rapport d'avancement & Roadmap](./docs/architecture/PROGRESS_REPORT.md)
- [Vue d'ensemble Architecture](./docs/architecture/README.md)
- [Normes API REST & GraphQL](./docs/api/README.md)
- [Spécifications Techniques](./docs/technical-specification/README.md)
