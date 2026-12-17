# Architecture Overview

Voir également [PROGRESS_REPORT.md](./PROGRESS_REPORT.md) pour le suivi détaillé d'implémentation.

```mermaid
flowchart LR
    FE["Frontend Angular SSR (frontend/angular-app)"] -->|"REST + GraphQL"| GW["API Gateway + BFF GraphQL (backend/api-gateway)"]
    GW --> AUTH["auth-service (Java / Spring Boot)"]
    GW --> PORT["portfolio-service (Python / FastAPI)"]
    GW --> BLOG["blog-community-service (PHP / Laravel)"]
    GW --> ANALYTICS["analytics-service (Python / FastAPI)"]
    GW --> NOTIF["contact-notification-service (Java / Spring Boot)"]
    GW --> MEDIA["media-service (Python / FastAPI)"]
```
