#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
for bin in initdb pg_ctl createdb psql node; do command -v "$bin" >/dev/null; done
BASE=$(mktemp -d /tmp/perazim-quiz-pg.XXXXXXXX)
chmod 700 "$BASE"
mkdir -m 700 "$BASE/socket"
cleanup(){
  pg_ctl -D "$BASE/data" -m immediate -w stop >/dev/null 2>&1 || true
  [[ "$BASE" =~ ^/tmp/perazim-quiz-pg\.[a-zA-Z0-9]+$ ]] && rm -rf -- "$BASE"
}
trap cleanup EXIT
unset PGHOST PGPORT PGDATABASE PGUSER PGPASSWORD PGSERVICE PGSERVICEFILE PGOPTIONS PGSSLMODE PGHOSTADDR PGPASSFILE DATABASE_URL
export QUIZ_PG_SOCKET="$BASE/socket" QUIZ_PG_PORT=59779 QUIZ_PG_USER=quiz_fixture QUIZ_PG_DB=quiz_fixture QUIZ_PG_STATE="$BASE/match"
initdb --no-locale --encoding=UTF8 --auth-local=trust --auth-host=reject -U "$QUIZ_PG_USER" -D "$BASE/data" >/dev/null
start(){
  pg_ctl -D "$BASE/data" -l "$BASE/server.log" -o "-c listen_addresses='' -c unix_socket_directories=$QUIZ_PG_SOCKET -c port=$QUIZ_PG_PORT -c shared_buffers=16MB -c max_connections=12 -c ssl=off" -w start >/dev/null
}
start
createdb --no-password -h "$QUIZ_PG_SOCKET" -p "$QUIZ_PG_PORT" -U "$QUIZ_PG_USER" "$QUIZ_PG_DB"
psql -X -v ON_ERROR_STOP=1 -h "$QUIZ_PG_SOCKET" -p "$QUIZ_PG_PORT" -U "$QUIZ_PG_USER" -d "$QUIZ_PG_DB" -f migration.draft.sql >/dev/null
node verify-postgres-worker.cjs before
pg_ctl -D "$BASE/data" -m fast -w stop >/dev/null
start
node verify-postgres-worker.cjs after
