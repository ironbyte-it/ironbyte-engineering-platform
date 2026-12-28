# IronByte Engineering Platform

Monorepo de la plateforme **IronByte Engineering Portfolio** — architecture microservices polyglotte avec BFF GraphQL, événementiel Kafka, cache Redis, stockage objet S3/MinIO et frontend Angular 21 SSR.

---

## Structure du Dépôt

```text
ironbyte-engineering-platform/
├── frontend/
│   └── angular-app/                    # Angular 21 + SSR + i18n (EN/FR) + Three.js
├── backend/
│   ├── api-gateway/                    # [Lot 1] ✅ Spring Cloud Gateway + Spring for GraphQL (:8080) — 132 tests
│   ├── auth-service/                   # [Lot 1] Java 21 / Spring Boot 3.5 + JWT RS256 + JWKS (:8081)
│   ├── portfolio-service/              # [Lot 2] Python / FastAPI + PostgreSQL
│   ├── blog-community-service/         # [Lot 3] PHP / Laravel 11 + PostgreSQL + Kafka
│   ├── contact-notification-service/   # [Lot 4] Java / Spring Boot + Kafka Consumer
│   ├── analytics-service/              # [Lot 4] Python / FastAPI + Kafka Consumer
│   └── media-service/                  # [Lot 3] Python / FastAPI + MinIO/S3
├── infrastructure/
│   ├── docker/                         # Configuration Docker (à implémenter manuellement)
│   ├── kubernetes/                     # Manifests Kubernetes (à implémenter manuellement)
│   └── kafka/                          # Conventions de topics, schémas & Dead Letter Topics
├── docs/
│   ├── architecture/                   # Architecture globale & rapport d'avancement
│   ├── api/                            # Contrats REST (RFC 7807) & schéma GraphQL
│   └── technical-specification/        # Cahier technique & normes d'ingénierie
├── tests/
│   ├── integration/                    # Tests de contrats & intégration inter-services
│   └── e2e/                            # Tests end-to-end Playwright
└── .github/workflows/                  # Pipelines CI/CD GitHub Actions
```

---

## Documentation
- [Vue d'ensemble Sécurité, Authentification & Environnements](./docs/technical-specification/AUTHENTICATION_AND_SECURITY.md)
- [Rapport d'avancement & Roadmap](./docs/architecture/PROGRESS_REPORT.md)
- [Vue d'ensemble Architecture](./docs/architecture/README.md)
- [Normes API REST & GraphQL](./docs/api/README.md)
- [Spécifications Techniques](./docs/technical-specification/README.md)
