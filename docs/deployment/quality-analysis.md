# PayLink Quality Attribute Analysis (`P2-04`)

This analysis evaluates PayLink against the three primary architectural quality attributes—**Performance**, **Availability / Resilience**, and **Modifiability**—linking each to concrete mechanisms in the codebase and measurable NFR targets.

---

## 1. Performance (`NFR-03`: 100 payments/sec sustained for 1 minute, p95 < 2 s)

| Concern | Architectural Mechanism | Trade-Off / Risk |
|---|---|---|
| **DB write contention** | Targeted indexes on `payments`: `ix_payments_customer_created` (daily limit/velocity lookup), `ix_payments_retry_due` (partial index `WHERE status = 'UNKNOWN'`), and `ux_payments_one_inflight_bill` (partial unique index). | Partial unique index prevents concurrent double-holds on the same bill (`409` on contention), so load tests must seed distinct bills/customers (`6,000+` pool). |
| **Ledger append-only reads** | Balance and history queries (`WalletServiceImpl`) read indexed `ledger_entries` (`wallet_id`, `created_at`) and enforce `available_after >= 0` in Postgres. | Pessimistic/serializable wallet locking guarantees `HC-04` correctness at the cost of serializing concurrent payments from the *same* wallet. |
| **Notification latency** | `PaymentNotificationListener` (`AFTER_COMMIT`, `REQUIRES_NEW`) keeps notification work out of the payment transaction; under the `rabbit` profile `RabbitEventPublisher` / `RabbitPaymentEventListener` move SMS/Email/Push I/O and 3x retries onto a RabbitMQ consumer thread. | In-process profile still delivers notifications on the request thread after commit; broker profile gives eventual consistency and needs idempotent consumers (`ux_notifications_idempotent`). |

---

## 2. Availability & Resilience (`NFR-04`, `HC-02`, `HC-03`, `HC-05`)

| Failure Scenario | Architectural Mechanism | Outcome |
|---|---|---|
| **Biller hangs (>10s)** | `billers.timeout=10s` bounds `BillerHttp` calls (`ElectroCoAdapter`, `AquaCoAdapter`, `TopUpNetAdapter`). On timeout, `PaymentService` transitions to `UNKNOWN` (never auto-refunds) and `UnknownPaymentRequeryJob` retries at 1m / 5m / 15m (`max 3`). | Funds stay safely held until the biller confirms success or failure (`HC-02`, `MONEY-03`). |
| **One biller is down** | Each biller has its own `BillerAdapter` and mock container (`electroco-mock`, `aquaco-mock`, `topupnet-mock`) behind `BillerAdapterRegistry`. Failures release holds cleanly (`FAILED` → `REFUNDED`, `HC-03`). | An AquaCo outage does not block ElectroCo or TopUpNet payments (`NFR-03`). |
| **SMS gateway down** | `NotificationService.handlePaymentEvent` runs in `Propagation.REQUIRES_NEW`, retries 3x with configurable delay, and marks `UNDELIVERED`. In the `rabbit` profile malformed messages are rejected to `paylink.notifications.payment-events.dlq`; a broker publish failure falls back to in-process delivery. | Payment still completes (`HC-05`); failed notifications remain visible in `/api/admin/notifications` for manual retry. |
| **Startup & health** | `docker-compose.yml` enforces healthchecks on `db` (`pg_isready`), `rabbitmq` (`rabbitmq-diagnostics -q ping`), and `app` (`/actuator/health`). | Prevents traffic before DB migrations (`Flyway`) and broker topology are ready. |

---

## 3. Modifiability (`NFR-05`, `HC-08`, `BL-05`)

| Change Scenario | Architectural Mechanism | Verification |
|---|---|---|
| **Adding a new biller (`HC-08`)** | Implement `BillerAdapter`, register in `BillerAdapterRegistry`, and seed catalog config. `billers.code` has no enum `CHECK` constraint (`V2_7`). | Proven via `git diff --stat` and `ModuleBoundaryTest` showing zero edits to `payment`, `wallet`, `fees`, or `fraud`. |
| **ElectroCo API v2 (`BL-05`)** | Field renaming, EGP → piasters conversion, and request signing live exclusively inside `ElectroCoAdapter` / `ElectroCoMessages` + config. | `Money` stays `NUMERIC(19,2)` EGP everywhere else in the monolith (`ADR-0003`). |
| **Swapping event bus (`ADR-0004`)** | `EventPublisher` lives in root `com.uni.paylink`. Switching `SpringEventPublisher` ↔ `RabbitEventPublisher` is a Spring profile switch (`SPRING_PROFILES_ACTIVE=rabbit`, no code edit). | Zero edits to `PaymentService`; ArchUnit `ModuleBoundaryTest` enforces cycle-free boundaries on every CI run. |
