# PayLink

Bill-payment and wallet backend for the Software Engineering year-work project.

**Stack:** Java 17, Spring Boot, Maven, PostgreSQL, Docker, GitHub Actions.

## Run it

Requirement: Docker Desktop. Java and Maven are not needed.

```
git clone https://github.com/Omar-E-Khalifa/paylink.git
cd paylink
docker compose up --build
```

Open http://localhost:8080/actuator/health. You should see `{"status":"UP"}`.

The stack starts the app with the `rabbit` profile, so payment events go through RabbitMQ to the
notification consumer (management UI: http://localhost:15672, user/password from `.env.example`).
Set `SPRING_PROFILES_ACTIVE=default` to run the same stack with the in-process event publisher.

## Stop it

- `docker compose down` stops everything and keeps the database data.
- `docker compose down -v` also **deletes the database data**.

## CI/CD & Rollback

- GitHub Actions runs `build`, `lint`, `test` (with JaCoCo coverage artifact), and `docker` on every push/PR, and runs the `deploy` job on `main` to start the stack and verify `/actuator/health`.
- See [docs/deployment/rollback.md](docs/deployment/rollback.md) for the rollback procedure.

## Run the tests

`./mvnw verify` (on Windows: `.\mvnw verify`). The coverage report is in `target/site/jacoco/index.html`.

## Team

Omar Essam Khalifa - 20246075\
Marwan Haitham El-Sayed - 20246106\
Youssef Ibrhaim Mohamed - 20246130