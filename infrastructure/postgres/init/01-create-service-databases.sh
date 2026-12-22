#!/bin/sh
set -eu

: "${AUTH_DB_PASSWORD:?AUTH_DB_PASSWORD is required}"
: "${PORTFOLIO_DB_PASSWORD:?PORTFOLIO_DB_PASSWORD is required}"
: "${BLOG_DB_PASSWORD:?BLOG_DB_PASSWORD is required}"
: "${MEDIA_DB_PASSWORD:?MEDIA_DB_PASSWORD is required}"
: "${CONTACT_DB_PASSWORD:?CONTACT_DB_PASSWORD is required}"
: "${ANALYTICS_DB_PASSWORD:?ANALYTICS_DB_PASSWORD is required}"

# This script runs only when PostgreSQL initializes an EMPTY data directory.
# Each application role owns exactly one database; applications must not use
# the bootstrap administrator credentials.
psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  --set=auth_password="$AUTH_DB_PASSWORD" \
  --set=portfolio_password="$PORTFOLIO_DB_PASSWORD" \
  --set=blog_password="$BLOG_DB_PASSWORD" \
  --set=media_password="$MEDIA_DB_PASSWORD" \
  --set=contact_password="$CONTACT_DB_PASSWORD" \
  --set=analytics_password="$ANALYTICS_DB_PASSWORD" \
  --set=ON_ERROR_STOP=1 <<'SQL'
CREATE ROLE auth_user LOGIN PASSWORD :'auth_password';
CREATE DATABASE auth_db OWNER auth_user;

CREATE ROLE portfolio_user LOGIN PASSWORD :'portfolio_password';
CREATE DATABASE portfolio_db OWNER portfolio_user;

CREATE ROLE blog_user LOGIN PASSWORD :'blog_password';
CREATE DATABASE blog_db OWNER blog_user;

CREATE ROLE media_user LOGIN PASSWORD :'media_password';
CREATE DATABASE media_db OWNER media_user;

CREATE ROLE contact_user LOGIN PASSWORD :'contact_password';
CREATE DATABASE contact_db OWNER contact_user;

CREATE ROLE analytics_user LOGIN PASSWORD :'analytics_password';
CREATE DATABASE analytics_db OWNER analytics_user;
SQL
