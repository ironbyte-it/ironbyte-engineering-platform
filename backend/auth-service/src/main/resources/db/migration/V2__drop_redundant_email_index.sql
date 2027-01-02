-- V2__drop_redundant_email_index.sql
-- Supprime l'index ordinaire idx_users_email car la contrainte UNIQUE
-- uq_users_email crée déjà un index unique sur la même colonne.
-- Cet index ordinaire est redondant et ajoute de l'overhead en écriture.
-- Ne jamais modifier une migration déjà appliquée en production.

DROP INDEX IF EXISTS idx_users_email;

-- NOTE: L'index partiel idx_refresh_tokens_active_user (WHERE revoked = FALSE)
-- est un candidat d'optimisation pour PostgreSQL en production. Il ne sera ajouté
-- que si des mesures (EXPLAIN ANALYZE) montrent un bénéfice réel sur les requêtes
-- filtrant par user_id + revoked = FALSE. H2 (tests) ne supporte pas les index partiels.
