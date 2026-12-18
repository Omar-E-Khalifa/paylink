# Load tests

Two harnesses exercise `NFR-03` (100 payments/sec for 1 minute, p95 < 2 s):

- `payments-100rps.js` — k6 constant-arrival-rate scenario for the Docker Compose stack.
  Run `docker compose up -d --build` first, then `k6 run load-tests/payments-100rps.js`.
- `../src/test/java/com/uni/paylink/load/LoadTestIT.java` — opt-in JUnit harness with an
  embedded PostgreSQL (or `SPRING_DATASOURCE_URL`) for machines without Docker/k6. Start the
  ElectroCo mock on port `9001` (`docker compose up -d electroco-mock`, or compile and run
  `com.uni.paylink.mock.electroco.ElectroCoMock` from `mock-billers/`), then run
  `.\mvnw.cmd -Dtest=LoadTestIT test` (`.mvnw -Dtest=LoadTestIT test` on Unix).

Results and the tuning that made `NFR-03` pass are recorded in
[`../docs/deployment/load-test-results.md`](../docs/deployment/load-test-results.md).
