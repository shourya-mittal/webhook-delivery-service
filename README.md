# Webhook Delivery Service

Takes events from one application and delivers them to others as signed HTTP
webhooks. Built with Java 25, Spring Boot and PostgreSQL.

**Status:** in progress. You can register receivers and submit events, which are saved
with one pending delivery per interested receiver. Sending them comes next. See [docs/design.md](docs/design.md) for the design and milestones.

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
