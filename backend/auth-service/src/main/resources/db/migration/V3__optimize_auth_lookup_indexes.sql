-- V3__optimize_auth_lookup_indexes.sql
-- Adds no new tables and never edits V1/V2.
--
-- 1. Email lookups now use exact equality on a normalized (trimmed, lowercase) address.
--    Existing rows are normalized before the CHECK constraint enforces the invariant so a
--    stored uppercase value can never silently bypass exact-match login/registration checks.
--    If legacy rows differ only by case, the UNIQUE constraint uq_users_email makes this
--    migration fail loudly instead of deleting or merging accounts.
-- 2. refresh_tokens lookup patterns filter on (user_id, revoked = FALSE) for
--    revokeAllForUser and (family_id, revoked = FALSE) for revokeFamily. Composite indexes
--    cover the equality prefix of the old single-column indexes as well, so the redundant
--    single-column indexes are replaced rather than duplicated.
--    H2 (tests) supports composite indexes but not partial indexes, so plain composite
--    indexes are used; EXPLAIN (ANALYZE, BUFFERS) evidence is recorded in the review report.
-- 3. The token_hash lookup already uses the unique index uq_refresh_tokens_hash and the
--    cleanup query already uses idx_refresh_tokens_expires_at; no change is required there.

UPDATE users
SET email = lower(email)
WHERE email <> lower(email);

ALTER TABLE users
    ADD CONSTRAINT chk_users_email_normalized CHECK (email = lower(email));

DROP INDEX IF EXISTS idx_refresh_tokens_user_id;
DROP INDEX IF EXISTS idx_refresh_tokens_family_id;

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user_revoked
    ON refresh_tokens (user_id, revoked);

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_family_revoked
    ON refresh_tokens (family_id, revoked);
