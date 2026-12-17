# Contrats API REST & GraphQL

- **Préfixe REST :** `/api/v1/...` via `api-gateway`
- **Endpoint GraphQL :** `/graphql` via `api-gateway` (Schema-First, `maxQueryDepth = 6`, `maxQueryComplexity = 150`)
- **Format d'erreur unifié (RFC 7807) :**
```json
{
  "timestamp": "2026-12-17T00:00:00Z",
  "status": 422,
  "error": "Validation Error",
  "code": "VALIDATION_FAILED",
  "message": "Invalid input parameters",
  "path": "/api/v1/auth/register",
  "details": [{ "field": "email", "reason": "must be a well-formed email address" }]
}
```
