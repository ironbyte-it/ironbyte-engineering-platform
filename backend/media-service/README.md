# Media Service (`media-service`)

> **Statut :** Planifié (Lot 3)  
> **Stack cible :** Python + FastAPI + MinIO / S3

## Responsabilités
- `POST /api/v1/media/upload` (Admin), `GET /api/v1/media/{key}`, `DELETE /api/v1/media/{key}`.
- Validation MIME/taille des fichiers (images et CV PDF) et URLs signées.
