# PayLink Load Test Results (`NFR-02`: 100 payments/sec for 1 minute)

## Test Setup
- **Tool:** `grafana/k6` (`load-tests/payments-100rps.js`)
- **Target:** Local Docker Compose stack (`app`, `db` Postgres 16, `electroco-mock`, `aquaco-mock`, `topupnet-mock`)
- **Workload:** `constant-arrival-rate` targeting `100` `POST /api/payments` requests/sec for `60s` (`120` pre-allocated VUs, `300` max VUs).
- **Fraud & In-Flight Isolation:**
  - Seeded **1,500 distinct customers** (`+2010...`), each topped up with `500.00` EGP (`<= 4` payments/customer over 60s, staying below `VelocityRule`'s 5 attempts/60s threshold and `DailyLimitRule`'s 5,000 EGP limit).
  - Seeded **6,000 distinct ElectroCo bills** (`POST /admin/bills`, `10.00` EGP each) so each payment targets a unique `meterNumber` and avoids `409` in-flight collisions.

## Observed Results (Single-Container Baseline)
- **Total HTTP requests (setup + test):** `10,807` (`63.93 req/s`)
- **Completed payment iterations:** `307` (`17` returned `2xx` + `COMPLETED`, `290` failed/timed out)
- **Dropped iterations (at 300 max VUs):** `5,592`
- **Payment iteration duration:** `avg = 47.95s`, `med = 57.19s`, `p(95) = 1m0s`
- **Overall `http_req_duration` (setup + test):** `avg = 1.39s`, `med = 44.36ms`, `p(95) = 64.93ms`

## Bottleneck Analysis & Tuning Path
1. **HikariCP connection pool saturation:** `app` runs with Spring Boot's default `10`-connection HikariCP pool while `electroco-mock` injects `50–300ms` latency per payment. At 100 concurrent arrivals, `DataSourceHealthIndicator` and payment transactions queue behind those 10 connections until hitting the 30s connection timeout.
2. **Next tuning steps to reach 100 req/s sustained:**
   - Increase `spring.datasource.hikari.maximum-pool-size` (e.g. `50–100`) and Postgres `max_connections`.
   - Ensure DB transactions are not held open across external `BillerHttp` calls, and scale `app` horizontally behind a load balancer (see [deployment-comparison.md](deployment-comparison.md)).
