#!/bin/sh
set -eu

# Runs only on fresh PostgreSQL 16 initialization.
# Configures pg_stat_statements and non-owner application role earth_app.
APP_PASS="${EARTH_APP_PASSWORD:-earth_app_dev}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<SQL
CREATE EXTENSION IF NOT EXISTS pg_stat_statements;

DO \$\$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'earth_app') THEN
        CREATE ROLE earth_app WITH LOGIN PASSWORD '${APP_PASS}'
            NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION;
    ELSE
        ALTER ROLE earth_app WITH LOGIN PASSWORD '${APP_PASS}';
    END IF;
END
\$\$;
SQL
