#!/bin/sh
set -eu

# Runs only on fresh PostgreSQL 16 initialization.
# Configures pg_stat_statements and non-owner application role bom_app.
APP_PASS="${BOM_APP_PASSWORD:-bom_app_dev}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<SQL
CREATE EXTENSION IF NOT EXISTS pg_stat_statements;

DO \$\$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'bom_app') THEN
        CREATE ROLE bom_app WITH LOGIN PASSWORD '${APP_PASS}'
            NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION;
    ELSE
        ALTER ROLE bom_app WITH LOGIN PASSWORD '${APP_PASS}';
    END IF;
END
\$\$;
SQL
