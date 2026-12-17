# Portfolio Service (`portfolio-service`)

> **Statut :** Planifié (Lot 2)  
> **Stack cible :** Python + FastAPI + Pydantic v2 + Alembic + PostgreSQL (`portfolio_db`)

## Responsabilités
- API REST `/api/v1/portfolio/*` (`profile`, `skills`, `softSkills`, `languages`, `hobbies`, `experiences`, `certifications`, `values`) et `/api/v1/projects`.
- Champs multilingues (`Translatable`) stockés en `JSONB`.
- Invalidation cache Redis lors des mutations Admin.
