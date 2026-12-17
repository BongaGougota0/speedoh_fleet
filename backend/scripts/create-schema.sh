#!/usr/bin/env bash
# Provision the PostgreSQL role/database and create the Speedoh schema.
#
# Step 1: Creates or updates the application role and database (idempotent).
# Step 2: Runs the backend Flyway migrations (63 tables + SA seed data) via Maven.
#
# Usage:
#   backend/scripts/create-schema.sh [--skip-migrate]
#
# Defaults match backend/src/main/resources/application.properties:
#   host=localhost port=5432 database=speedoh user=postgres password=root
#
# Environment overrides:
#   SPEEDOH_DB_HOST, SPEEDOH_DB_PORT, SPEEDOH_DB_NAME,
#   SPEEDOH_DB_USERNAME, SPEEDOH_DB_PASSWORD
#
# Admin connection (needs CREATEROLE + CREATEDB):
#   Default: local socket as postgres via sudo (prompts for your password if needed).
#   Or set:
#     SPEEDOH_ADMIN_HOST, SPEEDOH_ADMIN_PORT, SPEEDOH_ADMIN_USER (default postgres),
#     SPEEDOH_ADMIN_PASSWORD, SPEEDOH_ADMIN_DB (default postgres)
#   Or make SPEEDOH_ADMIN_PSQL a psql command prefix, e.g. "sudo -u postgres psql".

set -euo pipefail

SKIP_MIGRATE=0
if [ "${1:-}" = "--skip-migrate" ]; then
  SKIP_MIGRATE=1
elif [ "$#" -gt 0 ]; then
  echo "Usage: $0 [--skip-migrate]" >&2
  exit 2
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

DB_HOST="${SPEEDOH_DB_HOST:-localhost}"
DB_PORT="${SPEEDOH_DB_PORT:-5432}"
DB_NAME="${SPEEDOH_DB_NAME:-speedoh}"
DB_USER="${SPEEDOH_DB_USERNAME:-postgres}"
DB_PASSWORD="${SPEEDOH_DB_PASSWORD:-root}"

ADMIN_HOST="${SPEEDOH_ADMIN_HOST:-$DB_HOST}"
ADMIN_PORT="${SPEEDOH_ADMIN_PORT:-$DB_PORT}"
ADMIN_USER="${SPEEDOH_ADMIN_USER:-postgres}"
ADMIN_PASSWORD="${SPEEDOH_ADMIN_PASSWORD:-}"
ADMIN_DB="${SPEEDOH_ADMIN_DB:-postgres}"
ADMIN_PSQL="${SPEEDOH_ADMIN_PSQL:-}"

command -v psql >/dev/null 2>&1 || {
  echo "psql is required but was not found in PATH." >&2
  exit 1
}

if [ -n "$ADMIN_PSQL" ]; then
  ADMIN_MODE="custom"
elif [ -n "$ADMIN_PASSWORD" ]; then
  ADMIN_MODE="tcp"
elif psql -w -U "$ADMIN_USER" -d "$ADMIN_DB" -Atc "SELECT 1" >/dev/null 2>&1; then
  ADMIN_MODE="local"
elif PGPASSWORD="$DB_PASSWORD" psql -w -h "$ADMIN_HOST" -p "$ADMIN_PORT" -U "$ADMIN_USER" -d "$ADMIN_DB" -Atc "SELECT 1" >/dev/null 2>&1; then
  ADMIN_MODE="tcp"
  ADMIN_PASSWORD="$DB_PASSWORD"
else
  ADMIN_MODE="sudo"
fi

admin_psql() {
  local db="$1"
  shift
  case "$ADMIN_MODE" in
    custom)
      # shellcheck disable=SC2086
      $ADMIN_PSQL -v ON_ERROR_STOP=1 -d "$db" "$@"
      ;;
    tcp)
      PGPASSWORD="$ADMIN_PASSWORD" psql -w -v ON_ERROR_STOP=1 \
        -h "$ADMIN_HOST" -p "$ADMIN_PORT" -U "$ADMIN_USER" -d "$db" "$@"
      ;;
    local)
      psql -w -v ON_ERROR_STOP=1 -U "$ADMIN_USER" -d "$db" "$@"
      ;;
    sudo)
      sudo -u "$ADMIN_USER" psql -w -v ON_ERROR_STOP=1 -d "$db" "$@"
      ;;
  esac
}

echo "Provisioning role '$DB_USER' and database '$DB_NAME' (admin mode: $ADMIN_MODE)..."

role_exists="$(admin_psql "$ADMIN_DB" -tA -v dbuser="$DB_USER" <<'SQL'
SELECT 1 FROM pg_roles WHERE rolname = :'dbuser';
SQL
)"

if [ "$role_exists" = "1" ]; then
  echo "Role '$DB_USER' exists; ensuring LOGIN and password match configuration."
  admin_psql "$ADMIN_DB" -v dbuser="$DB_USER" -v dbpass="$DB_PASSWORD" <<'SQL'
ALTER ROLE :"dbuser" WITH LOGIN PASSWORD :'dbpass';
SQL
else
  echo "Creating role '$DB_USER'."
  admin_psql "$ADMIN_DB" -v dbuser="$DB_USER" -v dbpass="$DB_PASSWORD" <<'SQL'
CREATE ROLE :"dbuser" WITH LOGIN PASSWORD :'dbpass';
SQL
fi

db_exists="$(admin_psql "$ADMIN_DB" -tA -v dbname="$DB_NAME" <<'SQL'
SELECT 1 FROM pg_database WHERE datname = :'dbname';
SQL
)"

if [ "$db_exists" = "1" ]; then
  echo "Database '$DB_NAME' already exists."
else
  echo "Creating database '$DB_NAME' owned by '$DB_USER'."
  admin_psql "$ADMIN_DB" -v dbname="$DB_NAME" -v dbuser="$DB_USER" <<'SQL'
CREATE DATABASE :"dbname" OWNER :"dbuser";
SQL
fi

admin_psql "$DB_NAME" -v dbuser="$DB_USER" <<'SQL'
GRANT ALL ON SCHEMA public TO :"dbuser";
SQL

if [ "$SKIP_MIGRATE" -eq 0 ]; then
  command -v mvn >/dev/null 2>&1 || {
    echo "mvn is required to run Flyway migrations (or use --skip-migrate)." >&2
    exit 1
  }
  echo "Applying Flyway migrations (schema + South African seed data)..."
  mvn -B -q -f "$BACKEND_DIR/pom.xml" flyway:migrate \
    -Dflyway.url="jdbc:postgresql://${DB_HOST}:${DB_PORT}/${DB_NAME}" \
    -Dflyway.user="$DB_USER" \
    -Dflyway.password="$DB_PASSWORD" \
    -Dflyway.locations="filesystem:$BACKEND_DIR/src/main/resources/db/migration"
else
  echo "Skipping migrations (--skip-migrate); backend startup will run Flyway."
fi

echo "Verifying connection as '$DB_USER'..."
PGPASSWORD="$DB_PASSWORD" psql -w -v ON_ERROR_STOP=1 \
  -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d "$DB_NAME" -tA <<'SQL'
SELECT current_user || '@' || current_database();
SQL

if [ "$SKIP_MIGRATE" -eq 0 ]; then
  table_count="$(PGPASSWORD="$DB_PASSWORD" psql -w -v ON_ERROR_STOP=1 \
    -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USER" -d "$DB_NAME" -tA <<'SQL'
SELECT count(*)
FROM information_schema.tables
WHERE table_schema = 'public'
  AND table_type = 'BASE TABLE'
  AND table_name <> 'flyway_schema_history';
SQL
)"
  echo "Schema ready: $table_count application tables in schema public."
fi

echo "Done."
if [ "$DB_HOST" != "localhost" ] || [ "$DB_PORT" != "5432" ] || [ "$DB_NAME" != "speedoh" ] || [ "$DB_USER" != "postgres" ] || [ "$DB_PASSWORD" != "root" ]; then
  echo "Start the backend with these environment overrides:"
  echo "  export SPEEDOH_DB_URL=jdbc:postgresql://${DB_HOST}:${DB_PORT}/${DB_NAME}"
  echo "  export SPEEDOH_DB_USERNAME=${DB_USER}"
  echo "  export SPEEDOH_DB_PASSWORD='<configured password>'"
else
  echo "Start the backend with: cd \"$BACKEND_DIR\" && mvn spring-boot:run"
fi
