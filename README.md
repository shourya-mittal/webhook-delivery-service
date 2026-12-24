# Webhook Delivery Service

Takes events from one application and delivers them to others as signed HTTP
webhooks. Built with Java 25, Spring Boot and PostgreSQL.

**Status:** in progress. The project skeleton, database schema and health checks
exist. See [docs/design.md](docs/design.md) for the design and milestones.

## Run it on Windows without Docker

Needs Java 25 and PostgreSQL's programs (see the top of `scripts/dev-db.ps1`).

```powershell
. .\scripts\dev-db.ps1
.\mvnw.cmd verify
.\mvnw.cmd spring-boot:run
```

Then open http://localhost:8080/actuator/health/readiness.

With Docker running, `mvnw verify` needs no database setup: Testcontainers starts one.
