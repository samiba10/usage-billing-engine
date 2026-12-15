#!/usr/bin/env bash
# Runs the benchmarks and writes bench/results/<date>-<host>.json. From the repo root: `make bench`.
#
#   1. start PostgreSQL + the app (docker compose, close scheduler off) unless SKIP_UP=1
#   2. k6 ingest-batch (8 VUs x DURATION), ingest-single (32 VUs x DURATION)
#   3. seed the close: CUSTOMERS customers via REST + EVENTS_PER_CUSTOMER events each via SQL
#   4. k6 close: one POST /v1/periods/close-due
#   5. EXPLAIN ANALYZE of the usage totals query, hardware, PostgreSQL settings -> one JSON file
#
# Environment: BASE_URL, DURATION (60s), CUSTOMERS (1000), EVENTS_PER_CUSTOMER (1000), HOST_LABEL (hostname),
# K6 (a k6 binary; else K6_VERSION is downloaded from GitHub), PSQL (how to reach the database), SKIP_UP=1.
set -euo pipefail
export K6_NO_USAGE_REPORT=true   # no anonymous usage stats to Grafana
cd "$(dirname "$0")/.."

BASE_URL=${BASE_URL:-http://localhost:8080}
DURATION=${DURATION:-60s}
CUSTOMERS=${CUSTOMERS:-1000}
EVENTS_PER_CUSTOMER=${EVENTS_PER_CUSTOMER:-1000}
HOST_LABEL=${HOST_LABEL:-$(hostname -s)}
K6_VERSION=${K6_VERSION:-v2.4.0}
PSQL=${PSQL:-docker compose exec -T db psql -U billing -d billing -v ON_ERROR_STOP=1}
STAMP=$(date -u +%Y-%m-%d)
WORK=$(mktemp -d)
OUT=bench/results/${STAMP}-${HOST_LABEL}.json
log() { echo "[bench] $*"; }

# --- k6 -------------------------------------------------------------------------------------------
if [[ -z "${K6:-}" ]]; then
  if command -v k6 >/dev/null; then
    K6=k6
  else
    case "$(uname -s)-$(uname -m)" in
      Linux-x86_64) asset="k6-${K6_VERSION}-linux-amd64.tar.gz" ;;
      Linux-aarch64) asset="k6-${K6_VERSION}-linux-arm64.tar.gz" ;;
      Darwin-x86_64) asset="k6-${K6_VERSION}-macos-amd64.zip" ;;
      Darwin-arm64) asset="k6-${K6_VERSION}-macos-arm64.zip" ;;
      *) echo "no k6 for $(uname -sm): install it and set K6" >&2; exit 2 ;;
    esac
    mkdir -p bench/.k6
    if [[ ! -x bench/.k6/k6 ]]; then
      log "downloading k6 ${K6_VERSION} from GitHub"
      curl -fsSL -o "$WORK/$asset" "https://github.com/grafana/k6/releases/download/${K6_VERSION}/${asset}"
      case "$asset" in *.zip) unzip -q "$WORK/$asset" -d "$WORK" ;; *) tar -xzf "$WORK/$asset" -C "$WORK" ;; esac
      cp "$WORK"/k6-*/k6 bench/.k6/k6
    fi
    K6=bench/.k6/k6
  fi
fi
log "$($K6 version | head -1)"

# --- the stack ------------------------------------------------------------------------------------
if [[ "${SKIP_UP:-0}" != 1 ]]; then
  log "starting PostgreSQL + app (close scheduler off)"
  docker compose -f docker-compose.yml -f bench/compose.bench.yml up --build -d
fi
until curl -sf "$BASE_URL/actuator/health" >/dev/null; do sleep 2; done
log "app is up at $BASE_URL"

k6run() { # name, extra env...
  local name=$1; shift
  log "k6 $name"
  env "$@" BASE_URL="$BASE_URL" "$K6" run --quiet --summary-export "$WORK/$name.json" "bench/k6/$name.js" | tee "$WORK/$name.txt"
}

# --- ingestion ------------------------------------------------------------------------------------
k6run ingest-batch DURATION="$DURATION"
k6run ingest-single DURATION="$DURATION"

# --- close ----------------------------------------------------------------------------------------
log "seeding $CUSTOMERS customers (REST)"
SEED=$(node bench/seed-close.ts --base-url "$BASE_URL" --customers "$CUSTOMERS" | tail -1)
echo "$SEED" > "$WORK/seed.json"
RUN=$(node -e 'console.log(JSON.parse(process.argv[1]).run)' "$SEED")
FROM=$(node -e 'console.log(JSON.parse(process.argv[1]).periodFrom)' "$SEED")
TO=$(node -e 'console.log(JSON.parse(process.argv[1]).periodTo)' "$SEED")
log "seeding $((CUSTOMERS * EVENTS_PER_CUSTOMER)) events (SQL), period $FROM .. $TO"
t0=$(date +%s)
$PSQL -q -v run="$RUN" -v per_customer="$EVENTS_PER_CUSTOMER" -v period_from="$FROM" -v period_to="$TO" < bench/seed-close.sql
echo "$(( $(date +%s) - t0 ))" > "$WORK/seed-seconds"
k6run close EXPECTED_PERIODS="$CUSTOMERS"

# --- what the database did ------------------------------------------------------------------------
CUSTOMER_ID=$($PSQL -tAc "select id from customers where external_ref = 'close-${RUN}-1'")
$PSQL -tAc "explain (analyze, buffers, format text)
  select meter_code, sum(quantity)::bigint, max(quantity), count(*) from usage_events
  where customer_id = ${CUSTOMER_ID} and occurred_at >= '${FROM}' and occurred_at < '${TO}'
  group by meter_code" > "$WORK/explain.txt"
$PSQL -tAc "select json_build_object('version', version(), 'shared_buffers', current_setting('shared_buffers'),
  'work_mem', current_setting('work_mem'), 'max_connections', current_setting('max_connections'),
  'events', (select count(*) from usage_events))" > "$WORK/postgres.json"

mkdir -p bench/results
node bench/summarize.ts "$WORK" "$HOST_LABEL" "$($K6 version | head -1)" "$(docker info --format '{{.NCPU}} CPUs, {{.MemTotal}} bytes, {{.OperatingSystem}}, Docker {{.ServerVersion}}')" > "$OUT"
log "results: $OUT"
cat "$OUT"
