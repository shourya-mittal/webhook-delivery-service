#!/usr/bin/env bash
# Checks a running app from the outside. CI runs it against docker compose.
# Usage: BASE_URL=http://localhost:8080 API_KEY=local-dev-key scripts/smoke-test.sh
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API_KEY="${API_KEY:-local-dev-key}"
KEY="smoke-$(date +%s)-$$"
BODY="$(mktemp)"
trap 'rm -f "$BODY"' EXIT

# request <expected status> <method> <path> [extra curl arguments]
request() {
  local expected="$1" method="$2" path="$3" status
  shift 3
  status="$(curl -sS -o "$BODY" -w '%{http_code}' -X "$method" "$BASE_URL$path" "$@")"
  if [ "$status" != "$expected" ]; then
    echo "FAILED: $method $path returned $status, expected $expected"
    cat "$BODY"
    exit 1
  fi
  echo "ok: $method $path -> $status"
}

AUTH=(-H "Authorization: Bearer $API_KEY" -H "Content-Type: application/json")
EVENT='{"type": "smoke.test", "payload": {"n": 1}}'

request 200 GET /actuator/health/readiness
request 401 GET /endpoints
# Nothing listens on port 9, so the delivery fails. We only need to see the worker try.
request 201 POST /endpoints "${AUTH[@]}" -d '{"url": "http://127.0.0.1:9/hook", "eventTypes": ["smoke.test"]}'
request 202 POST /events "${AUTH[@]}" -H "Idempotency-Key: $KEY" -d "$EVENT"
request 200 POST /events "${AUTH[@]}" -H "Idempotency-Key: $KEY" -d "$EVENT"
request 200 GET "/deliveries?size=1" "${AUTH[@]}"
ID="$(sed -E 's/.*"items":\[\{"id":"([0-9a-f-]+)".*/\1/' "$BODY")"

for _ in $(seq 20); do
  request 200 GET "/deliveries/$ID/attempts" "${AUTH[@]}"
  if grep -q '"error"' "$BODY"; then
    echo "ok: the worker attempted the delivery"
    echo "Smoke test passed"
    exit 0
  fi
  sleep 0.5
done
echo "FAILED: the worker never attempted the delivery"
exit 1
