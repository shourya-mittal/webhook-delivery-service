# Webhook Delivery Service

Takes events from one application and delivers them to others as signed HTTP
webhooks. Built with Java 25, Spring Boot and PostgreSQL.

**Status:** in progress. The service itself is complete: it accepts events, delivers
them with retries, and lets you inspect and replay deliveries. Docker and CI come next.
See [docs/design.md](docs/design.md) for the design and milestones.

## Run it on Windows without Docker

Needs Java 25 and PostgreSQL's programs (see the top of `scripts/dev-db.ps1`).

```powershell
. .\scripts\dev-db.ps1
.\mvnw.cmd verify
.\mvnw.cmd spring-boot:run
```

Then open http://localhost:8080/actuator/health/readiness.

With Docker running, `mvnw verify` needs no database setup: Testcontainers starts one.

## API

Every request except health checks needs `Authorization: Bearer <API_KEY>`.
`dev-db.ps1` sets `API_KEY` to `local-dev-key` in your terminal. Anywhere else, set
it yourself: the app won't start without it.

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/endpoints` | Register a receiver: `{ url, name?, eventTypes?, secret? }`. The response is the only one that shows the signing secret. |
| `GET` | `/endpoints` | List receivers, newest first |
| `POST` | `/events` | Submit `{ type, payload }`, with an optional `Idempotency-Key` header. `202` if new, `200` with the original event if the key was used before. |
| `GET` | `/deliveries?status=&page=&size=` | List deliveries, newest first. `status` is `PENDING`, `IN_FLIGHT`, `SUCCEEDED` or `DEAD`. Pages start at 0; `size` is 1 to 100, 20 by default. |
| `GET` | `/deliveries/{id}/attempts` | Every HTTP attempt, oldest first: status code, error, duration |
| `POST` | `/deliveries/{id}/replay` | Send a `DEAD` delivery again with a fresh set of attempts. `409` if it isn't dead. |
| `GET` | `/actuator/health/readiness` | Can the app serve requests? Includes the database |
| `GET` | `/actuator/health/liveness` | Is the process healthy? Ignores the database |

```powershell
$headers = @{ Authorization = "Bearer $env:API_KEY" }
$body = '{"url": "https://example.com/hook", "eventTypes": ["order.created"]}'
Invoke-RestMethod http://localhost:8080/endpoints -Method Post -Headers $headers -ContentType application/json -Body $body
Invoke-RestMethod http://localhost:8080/endpoints -Headers $headers

$headers['Idempotency-Key'] = 'order-1'
$event = '{"type": "order.created", "payload": {"orderId": 1}}'
Invoke-RestMethod http://localhost:8080/events -Method Post -Headers $headers -ContentType application/json -Body $event
```

Request bodies are limited to 256 KB (`413` above that). Errors use the standard `application/problem+json` format:

```json
{"title": "Bad Request", "status": 400, "detail": "Some fields are invalid.",
 "errors": {"url": "must be an absolute http or https URL"}}
```

## What a receiver gets

```http
POST /your/webhook HTTP/1.1
Content-Type: application/json
webhook-id: 3e55046f-...         # the event id, the same on every retry: use it to skip repeats
webhook-timestamp: 1793738785    # Unix seconds, part of the signature
webhook-signature: v1=5f1c...    # hex HMAC-SHA256(secret, "<timestamp>.<body>")

{"id": "3e55046f-...", "type": "order.created", "createdAt": "...", "data": { ... }}
```

To verify it, recompute the HMAC over the raw body, compare in constant time, and
reject old timestamps (for example, more than 5 minutes). Any `2xx` reply means
success. Anything else, including a redirect or a timeout, is a failed attempt.

## Worker settings

| Variable | Default | Meaning |
|---|---|---|
| `WORKER_ENABLED` | `true` | Set to `false` to run only the API |
| `POLL_INTERVAL` | `1s` | How often to look for work when idle |
| `BATCH_SIZE` | `10` | Deliveries claimed and sent at once by one worker |
| `REQUEST_TIMEOUT` | `10s` | How long to wait for a receiver |
| `LEASE` | `30s` | How long a claim lasts before another worker may take over. Must be longer than the timeout |
| `MAX_ATTEMPTS` | `5` | Failed attempts before a delivery is dead-lettered |
| `BASE_DELAY` | `5s` | Longest wait after the first failure. It doubles after each one |
| `MAX_DELAY` | `15m` | The wait never exceeds this |

Each wait is random between zero and its limit. With the defaults, the limits are 5,
10, 20 and 40 seconds, so a receiver that stays down for more than about 75 seconds
will have dead deliveries. Raise `MAX_ATTEMPTS` to survive longer outages.
