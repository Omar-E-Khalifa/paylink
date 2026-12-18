# PayLink Load Test Results (`NFR-03`: 100 payments/sec for 1 minute, p95 < 2 s)

## Test Setup

- **Workload:** `POST /api/payments` offered at a constant `100` arrivals/sec for `60 s`
  (`6,000` payments) against the real ElectroCo mock (`50–300 ms` normal delay).
- **Isolation:** each payment uses a distinct customer wallet and a distinct ElectroCo bill, so
  one-flight-per-bill and wallet locking never serialize unrelated payments.
- **Harnesses:**
  - `load-tests/payments-100rps.js` — k6 run against the full Docker Compose stack
    (`app`, `db` PostgreSQL 16, `electroco-mock`, `aquaco-mock`, `topupnet-mock`). The k6 script
    seeds `1,500` customers (at most 4 payments each, below the 5-per-minute velocity rule) and
    `6,000` distinct bills.
  - `src/test/java/com/uni/paylink/load/LoadTestIT.java` — opt-in JUnit harness for machines
    without Docker or k6. It seeds `6,000` distinct customers, wallets, opening top-ups and
    ElectroCo bills, drives the same HTTP API through the real security filter, and is excluded
    from the default `mvn verify` run because Surefire only picks `*Test` classes.

## Baseline — Docker Compose with the default HikariCP pool (failed)

The original k6 run on the Compose stack showed severe queuing:

- Completed payment iterations: `307` (`17` returned `2xx` + `COMPLETED`, `290` failed/timed out)
- Dropped iterations at `300` max VUs: `5,592`
- Payment iteration duration: `avg = 47.95 s`, `med = 57.19 s`, `p(95) = 60 s`

**Diagnosis:** Spring Boot's default HikariCP pool is `10` connections. Each payment opens a
pre-biller transaction, and the `AFTER_COMMIT` notification listener (`REQUIRES_NEW`) borrowed a
second connection while the committing transaction still held its own. With 10 connections the
effective concurrency collapsed well below 100 req/s and requests queued until connection or
client timeouts.

## Fix applied

1. **Post-commit publish after transaction completion** (`PaymentService.settle` /
   `applyOutcome`): the payment event is now published after the `TransactionTemplate` returns,
   so the payment transaction has released its JDBC connection before the idempotent
   notification transaction (`REQUIRES_NEW`) opens its own. No payment or wallet logic changes.
2. **HikariCP sizing** (`src/main/resources/application.properties`):
   `spring.datasource.hikari.maximum-pool-size=${DB_POOL_SIZE:50}` with
   `minimum-idle=5`. `50` covers the concurrent notification and payment transactions with
   headroom while staying below PostgreSQL's default `max_connections` of `100`.

## Re-run Results — Pass

Run of `LoadTestIT` on 2026-12-17 against the real application, embedded PostgreSQL `14.25`
(Zonky, local Windows host, JDK 25) and the real `ElectroCoMock` process on port `9001`:

| Metric | Result | Target |
|---|---|---|
| Offered rate / duration | `100 /s` for `60.29 s` | `100 /s` for `60 s` |
| Total payments | `6,000` | — |
| Successful payments (`200`, `COMPLETED`) | `6,000` (`100.00%`) | — |
| Failed payments / errors | `0` | — |
| Distinct customers / distinct bills | `6,000 / 6,000` | `6,000+` |
| Latency p50 | `197 ms` | — |
| Latency p95 | `471 ms` | `< 2,000 ms` |
| Latency p99 | `1,544 ms` | — |
| Latency max | `2,050 ms` | — |

The test also verifies in PostgreSQL that `6,000` `COMPLETED` payments exist with `6,000`
distinct customers and `6,000` distinct bill accounts. Raw JSON is written to
`target/load-test-report.json`.

## Reproduce

```powershell
# 1. Start ElectroCo mock (or use: docker compose up -d electroco-mock)
New-Item -ItemType Directory -Force target\mock-billers | Out-Null
$files = Get-ChildItem mock-billers\common\src,mock-billers\electroco\src -Recurse -Filter *.java |
    ForEach-Object { $_.FullName }
javac -d target\mock-billers $files
$env:PORT = '9001'
Start-Process java -ArgumentList '-cp','target\mock-billers',
    'com.uni.paylink.mock.electroco.ElectroCoMock' -WindowStyle Hidden

# 2. Run the opt-in JUnit load test (embedded PostgreSQL by default, or set SPRING_DATASOURCE_URL)
.\mvnw.cmd -Dtest=LoadTestIT test
```

For the full Compose stack (Docker + k6 installed):

```powershell
docker compose up -d --build
k6 run load-tests/payments-100rps.js
```
