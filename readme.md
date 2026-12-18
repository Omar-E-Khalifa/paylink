# PayLink

Bill-payment and wallet backend for the Software Engineering year-work project.

**Stack:** Java 17, Spring Boot, Maven, PostgreSQL 16, RabbitMQ 4 (management), Docker Compose, GitHub Actions.

## Run it — two commands

Requirement: Docker Desktop. Java, Maven and RabbitMQ do not need to be installed.

```bash
git clone https://github.com/Omar-E-Khalifa/paylink.git && cd paylink
docker compose up --build
```

Open http://localhost:8080/actuator/health — you should see `{"status":"UP"}`.
The OpenAPI UI is at http://localhost:8080/swagger-ui/index.html and the API JSON at
http://localhost:8080/v3/api-docs. The stack has six containers: `app`, `db`,
`rabbitmq`, `electroco-mock`, `aquaco-mock` and `topupnet-mock`.

The default Compose profile is `rabbit`: payment events go through RabbitMQ
(`http://localhost:15672`, default `paylink` / `paylink_dev`) to the notification
consumer and the reconciliation-owned queue/event journal. Set
`SPRING_PROFILES_ACTIVE=default` to run the same stack with the in-process fallback.

The stack starts the app with the `rabbit` profile, so payment events go through RabbitMQ to the
notification consumer (management UI: http://localhost:15672, user/password from `.env.example`).
Set `SPRING_PROFILES_ACTIVE=default` to run the same stack with the in-process event publisher.

## Stop it

- `docker compose down` stops everything and keeps the database and broker data.
- `docker compose down -v` also **deletes the database and broker data**.

## Verify and test

`./mvnw verify` (on Windows: `.\mvnw verify`) runs unit, API, PostgreSQL integration,
hard-case, RabbitMQ-profile and architecture tests with Checkstyle and the JaCoCo 70%
line-coverage gate. The coverage report is at `target/site/jacoco/index.html`.

## Deliverables

- [Final report](docs/final-report.md) ([PDF](docs/final-report.pdf)) — architecture, patterns, tests,
  coverage, pipeline, ElectroCo v2 change, AI lessons.
- [Demo script](docs/demo-script.md) — 8-minute walkthrough.
- [Pattern catalogue](docs/patterns/README.md) — five patterns mapped to code folders.
- [Architecture decisions](docs/adr/README.md) — ADR-0001 to ADR-0004 including RabbitMQ
  evolution.
- [Deployment comparison](docs/deployment/deployment-comparison.md),
  [quality analysis](docs/deployment/quality-analysis.md),
  [load-test results](docs/deployment/load-test-results.md) and
  [rollback runbook](docs/deployment/rollback.md).
- [Prompt log](docs/prompt-log.md) and [hard-case test map](docs/tests/hard-cases.md).

## CI/CD

GitHub Actions runs `build`, `lint`, `test` (with JaCoCo coverage artifact) and `docker`
on every push/PR; on `main` it also runs `deploy`, starts the full Compose stack, verifies
`/actuator/health` and always tears down. Rollback is documented in
[docs/deployment/rollback.md](docs/deployment/rollback.md).

## Team

Omar Essam Khalifa - 20246075\
Marwan Haitham El-Sayed - 20246106\
Youssef Ibrhaim Mohamed - 20246130
