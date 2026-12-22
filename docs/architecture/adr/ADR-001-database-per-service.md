# ADR-001 — Database-per-Service strict

- **Statut :** Accepté
- **Date :** 2026-12-20
- **Contexte Phase :** Phase 0 (Architecture)

## Contexte

L'architecture cible comporte 6 microservices polyglottes (Java, Python, PHP). Une base partagée créerait un couplage fort, des conflits de migrations et des risques de fuite de données entre domaines.

## Décision

Chaque microservice possède **sa propre base PostgreSQL logique** :

| Service | Base | Rôle DB |
| :--- | :--- | :--- |
| auth-service | `auth_db` | `auth_user` |
| portfolio-service | `portfolio_db` | `portfolio_user` |
| blog-community-service | `blog_db` | `blog_user` |
| contact-notification-service | `contact_db` | `contact_user` |
| analytics-service | `analytics_db` | `analytics_user` |
| media-service | `media_db` | `media_user` |

En local, un seul serveur PostgreSQL 17 héberge ces 6 bases, chacune avec son rôle dédié et des permissions limitées à sa base.

## Conséquences

### Positives
- Isolation stricte des données et des migrations (Flyway / Alembic / Laravel Migrations par service).
- Possibilité d'extraire chaque service vers son propre serveur PostgreSQL plus tard sans changement de code.
- Réduction du couplage : aucune jointure SQL inter-services.

### Négatives / contraintes
- Les données croisées (ex. projets liés à un utilisateur) nécessitent des appels REST/GraphQL ou des événements Kafka.
- Pas de transaction distribuée : utiliser le pattern Transactional Outbox pour la cohérence éventuelle.

## Règles associées

- Interdiction de `ddl-auto: update` en staging/production.
- Aucune clé étrangère inter-bases.
- Chaque service gère ses propres scripts d'initialisation/migrations.