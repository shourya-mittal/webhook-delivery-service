# Webhook Delivery Service

[![CI](https://github.com/shourya-mittal/webhook-delivery-service/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/shourya-mittal/webhook-delivery-service/actions/workflows/ci.yml)

Takes events from one application and delivers them to others as signed HTTP
webhooks, reliably, even when the receiver is slow, failing or down. Failed
deliveries are retried with growing random waits. Those that run out of attempts
are kept, and can be inspected and replayed.

Built with Java 25, Spring Boot 4 and PostgreSQL. It is a Java version of my
TypeScript project,
[Webhook-Delivery-Platform](https://github.com/shourya-mittal/Webhook-Delivery-Platform).

## Architecture

PostgreSQL is both the store and the work queue, so there is no message broker to run.

```mermaid
flowchart LR
  src[Source app] -->|POST /events| api[REST API]
  subgraph app[Spring Boot app]
    api
    worker[Background worker]
  end
  api -->|one transaction:<br/>event + deliveries| db[(PostgreSQL)]
  worker -->|claim due rows:<br/>SKIP LOCKED + lease| db
  worker -->|signed POST| rcv[Receivers]
  op[Operator] -->|list, inspect, replay| api
```

The life of one delivery:

```mermaid
stateDiagram-v2
  [*] --> PENDING: event accepted
  PENDING --> IN_FLIGHT: claimed
  IN_FLIGHT --> SUCCEEDED: 2xx reply
  IN_FLIGHT --> PENDING: failed, attempts left
  IN_FLIGHT --> DEAD: failed, no attempts left
  DEAD --> PENDING: replayed
```

If a worker dies while a delivery is `IN_FLIGHT`, another worker takes it over once the
lease expires.

## How it handles the hard cases

| Problem | What it does | Code |
|---|---|---|
| The app stops right after accepting an event | The event and its deliveries are saved in one transaction before the caller gets an answer | `EventService` |
| The same event is submitted twice, even at the same moment | A unique idempotency key with `ON CONFLICT DO NOTHING`. The repeat gets the original event | `EventRepository` |
| Several workers look for work at once | `FOR UPDATE SKIP LOCKED`: each takes different rows, without waiting | `DeliveryQueue` |
| A worker crashes while sending | Its claim is a lease. When that expires, another worker takes over | `DeliveryQueue` |
| A stalled worker reports back too late | Each claim has a random token. A result with an old token is ignored | `DeliveryQueue` |
| A delivery crashes every worker | Attempts are counted when claimed, so it still runs out of them | `DeliveryQueue` |
| A receiver recovers from an outage | Exponential backoff with jitter spreads the retries out | `RetryPolicy` |
| A receiver hangs, or sends an endless reply | A timeout, and the response body is never read | `WebhookSender` |
| Someone sends a receiver fake requests | Every request has an HMAC-SHA256 signature | `WebhookSigner` |

Delivery is **at least once**: after a crash, a receiver can get the same event again.
It can use `webhook-id` to skip repeats.

[docs/design.md](docs/design.md) lists the design decisions, the alternatives and the
known limits.

## Run it

### With Docker

```bash
docker compose up --build
```

The API is at http://localhost:8080 and its key is `local-dev-key`. To deliver to a
receiver on your own computer, register it as `http://host.docker.internal:<port>/...`.
`docker compose down` stops everything and keeps the data. Add `-v` to delete the data.

### On Windows without Docker

Needs Java 25 and PostgreSQL's programs (see the top of `scripts/dev-db.ps1`).

```powershell
. .\scripts\dev-db.ps1
.\mvnw.cmd spring-boot:run
```

## Tests

```bash
./mvnw test      # unit tests only: fast, no database
./mvnw verify    # everything
```

`verify` needs a PostgreSQL. With Docker running, Testcontainers starts one by itself.
On Windows without Docker, run `. .\scripts\dev-db.ps1` first and use `.\mvnw.cmd`.

There are 108 tests: 59 without a database (JUnit and Mockito) and 49 on real
PostgreSQL. They cover duplicate and simultaneous events, competing workers, a crashed
worker, a late result, timeouts, retries, dead-lettering, replay and clean shutdown.

GitHub Actions runs them on every push, then builds the Docker image and checks the
running containers with `scripts/smoke-test.sh`.

## API

Every request except health checks needs `Authorization: Bearer <API_KEY>`.
Docker Compose and `dev-db.ps1` use `local-dev-key`. Anywhere else, set `API_KEY`
yourself: the app won't start without it.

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
