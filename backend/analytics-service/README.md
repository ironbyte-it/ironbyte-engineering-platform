# Analytics Service (`analytics-service`)

> **Statut :** Planifié (Lot 4)  
> **Stack cible :** Python + FastAPI + Alembic + PostgreSQL (`analytics_db`) + Kafka

## Responsabilités
- API `/api/v1/analytics/dashboard` (Admin `DashboardStats`) et `/api/v1/analytics/events`.
- Consommation des événements Kafka et anonymisation IP (conformité RGPD).
