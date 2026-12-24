# Design

A Java version of [Webhook-Delivery-Platform](https://github.com/shourya-mittal/Webhook-Delivery-Platform):
same design, normal Spring Boot code, small enough to explain fully in an interview.

## Decisions

| Decision | Why | Alternative not chosen |
|---|---|---|
| PostgreSQL is the store and the queue | An event and its deliveries commit in one transaction | A broker adds a second system that can disagree with the database |
| One app runs the API and the worker | Less to run and explain; more copies are still safe | Separate services |
| JPA for ordinary reads and writes, native SQL for claims and duplicate-safe inserts | The exact locking SQL stays visible | JPA only hides it; JDBC only means more mapping code |
| Claim, send and save are separate steps, with no transaction open while sending | A slow receiver never holds a database connection | One long transaction |
| Each claim gets a random `claim_token`, checked when saving the result | Replay resets `attempt_count`, so a very late result could match a newer claim by count | Checking `attempt_count`, as the TypeScript version does |
| Every endpoint except health needs the API key | There is no public dashboard here | Open reads |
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

Out of scope: Kafka, Redis, Kubernetes, microservices.
