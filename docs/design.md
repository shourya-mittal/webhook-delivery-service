# Design

A Java version of [Webhook-Delivery-Platform](https://github.com/shourya-mittal/Webhook-Delivery-Platform):
same design, normal Spring Boot code, small enough to explain fully in an interview.

## Decisions

| Decision | Why | Alternative not chosen |
|---|---|---|
| PostgreSQL is the store and the queue | An event and its deliveries commit in one transaction | A broker adds a second system that can disagree with the database |
| One app runs the API and the worker | Less to run and explain; more copies are still safe | Separate services |
| JPA for ordinary reads and writes, plain SQL for claims and duplicate-safe inserts | The exact locking SQL stays visible | JPA only hides it; JDBC only means more mapping code |
| Claim, send and save are separate steps, with no transaction open while sending | A slow receiver never holds a database connection | One long transaction |
| Each claim gets a random `claim_token`, checked when saving the result | Replay resets `attempt_count`, so a very late result could match a newer claim by count | Checking `attempt_count`, as the TypeScript version does |
| Every endpoint except health needs the API key | There is no public dashboard here | Open reads |
| Duplicates are caught by a unique constraint with `ON CONFLICT DO NOTHING` | It is safe when two identical requests arrive together | `SELECT` first, then `INSERT`: both requests can pass the check |
| Payloads are stored as `json` | Keeps the text as sent; we never search inside it | `jsonb`: rejects `\u0000` and very large numbers, and reorders keys |
| The request timeout stops at the response headers; the body is never read | A huge or endless response can't hold up a worker | Read the body and store it |
| Redirects are not followed | A receiver can't pass a signed request on to an internal address | Follow them |
| Exponential backoff with full jitter | Gives a struggling receiver room, and spreads out deliveries that failed together | A fixed delay: they would all retry at once |
| Attempts are counted when claimed, not after sending | A delivery that crashes every worker still runs out of attempts | Count when saving the result: a crash would never be counted |
| List queries fill a DTO directly with one join | No extra queries per row (N+1), and payloads aren't loaded | Load entities and convert them |
| Replay is one `UPDATE ... WHERE status = 'DEAD'` | Two replays at once can't both succeed | Read the status first, then update |
| Unknown JSON fields are rejected | A typo such as `eventType` would otherwise subscribe a receiver to everything | Ignore them (the usual default) |
| The signing secret is shown only when a receiver is created | Listing receivers shouldn't expose every secret | Return it every time |
| Flyway owns the schema; Hibernate only validates it | Schema changes are reviewed and versioned | `ddl-auto: update` |

Delivery is **at least once**. Receivers use the stable `webhook-id` to ignore repeats.

## Milestones

1. Project skeleton, Flyway tables, health check
2. Endpoints API, validation, error handling, API key
3. Events, idempotency, fan-out to deliveries
4. Worker: claim, lease, sign, send
5. Retries, dead-lettering, crash recovery
6. Deliveries API, attempts, replay
7. Docker, GitHub Actions, README

Version 2: OpenAPI docs, k6 load test, deployment.

## Known limits

- Signing secrets are stored as plain text, because the worker needs the original value to sign.
- One shared API key: no users, and no separation between customers.
- The same idempotency key with a different body still returns the original event. The new body is ignored.
- Every failure is retried, even a `400` or `404` that is unlikely to succeed later.
- Pages use `OFFSET` and a total count. Both get slower as the table grows, and rows can shift between pages while new ones arrive. Very large tables would need cursor pagination.
- Idempotency keys never expire.
- A worker waits for its whole batch, so one slow receiver can delay the next batch by up to the request timeout.
- If a worker dies while sending, that attempt has no log row, but it still counts in `attempt_count`.
- Receiver URLs may point at private addresses, so only trusted callers should hold the key.

Out of scope: Kafka, Redis, Kubernetes, microservices.
