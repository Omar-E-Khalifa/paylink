# PayLink — Phase 2 Final Report

**Team:** Omar Essam Khalifa (20246075) · Marwan Haitham El-Sayed (20246106) · Youssef Ibrahim Mohamed (20246130)
**Repository:** `github.com/Omar-E-Khalifa/paylink` · **Submission tag:** `final` · **Date:** 18 December 2026

## 1. Executive summary

PayLink is a bill-payment and wallet backend that lets customers pay electricity, water,
mobile and internet bills from a ledger-backed EGP wallet through three mock billers
(ElectroCo, AquaCo, TopUpNet) plus an optional fourth batch biller, NetCo. The final system
is a Spring Boot / Java 17 modular monolith backed by PostgreSQL 16 and RabbitMQ 4, started
in Docker Compose by the README's two commands.
The system is built around six rules: money is never created or destroyed, a balance is
always derived from append-only ledger entries, an unanswered biller payment stays `UNKNOWN`
with the money held, a retried request is charged once, an admin change is audited, and a
module may only use another module's published `service`/`dto` contracts.

| Deliverable | Where it is | Verified evidence |
|---|---|---|
| Working system + OpenAPI | `docker-compose.yml`, `src/main/java/com/uni/paylink`, Swagger UI `/swagger-ui/index.html`, `/v3/api-docs` | 6 healthy Compose containers; 18 REST controllers; 10 Flyway migrations (`V1` to `V2_11`) |
| Tests, TDD, coverage | `src/test`, `pom.xml` JaCoCo gate | 291 tests in 48 suites, 0 failures/errors/skipped; 87.9% line coverage (3132/3563), 69.52% branch coverage (673/968); gate >70% on every `mvn verify` |
| Eight hard cases | `docs/tests/hard-cases.md`, tests in `payment`, `wallet`, `notification`, `integration`, `reconciliation` | One or more automated tests per case; see section 6 |
| Five patterns | `docs/patterns/` | Strategy, Chain of Responsibility, Adapter + Factory, State, Observer (+ Command); notes include before code, AI prompt, critique, final code |
| Architecture evolution | `docs/adr/0001` to `0004`, notification/reconciliation messaging packages | RabbitMQ behind `EventPublisher` in Compose (`rabbit` profile), in-process default fallback |
| ElectroCo API v2 change | `integration/service`, `application.properties` | Exactly 8 changed files, all in integration/config/tests; section 5 |
| Pipeline + local deployment + rollback | `.github/workflows/ci.yml`, `docs/deployment/rollback.md` | Push/PR: build, lint, test, docker; main push: deploy + `/actuator/health` check; rollback runbook |
| Deployment comparison | `docs/deployment/deployment-comparison.md` | Local Compose vs managed PaaS vs AWS ECS/RDS/Amazon MQ; section 7 |
| NFR-03 load test | `docs/deployment/load-test-results.md`, `LoadTestIT`, `load-tests/payments-100rps.js` | 6,000 payments in 60.29 s, 6,000/6,000 success, p95 471 ms (< 2 s target) |
| Report, demo, prompt log, README | `docs/final-report.md/.pdf`, `docs/demo-script.md`, `docs/prompt-log.md`, `readme.md` | 21 prompt-log entries (7 new Phase 2, each with a rejected/fixed item); README starts the system in two commands |

## 2. Architecture overview and quality analysis

### 2.1 Modular monolith and ownership (ADR-0001, ADR-0002, ADR-0003)

The application is one deployable with one PostgreSQL database, divided into modules
`accounts`, `wallet`, `fees`, `fraud`, `catalog`, `payment`, `integration`, `notification`,
`reconciliation` and `platform`. Shared contracts live in the root package
`com.uni.paylink` (`Money`, `UserType`, `FraudCheckService`, `EventPublisher`, `PaymentEvent`
and their variants). The rules are enforced by `ModuleBoundaryTest` on every build:

- a module may import another module only in its `service` and `dto` packages, never
  `entity`, `repository`, `exception`, `enums`, `strategy` or `controller`;
- there are no dependency cycles between modules;
- the shared kernel imports no module class.

Data has one owner per table (ADR-0003): `accounts` owns `users`; `wallet` owns `wallets`
and `ledger_entries`; `fees` owns `fee_rules`, `fee_promotions` and change history;
`catalog` owns `billers`, `biller_services`, `biller_fields`; `payment` owns `payments` and
`payment_status_history`; `fraud` owns `account_blocks` and limits; `notification` owns
`notifications`; `reconciliation` owns runs, settlement records, diffs and its event
journal; `platform` owns the append-only `audit_log`. Other modules read through the
owner's service port, not through its tables.

### 2.2 Payment flow

1. The JWT filter authenticates the caller; customer and admin roles are enforced at the
   HTTP edge and with method security.
2. `PaymentService` calls the shared-kernel `FraudCheckService` port (Chain of
   Responsibility: blocked account, velocity, daily limit). A denial rejects the payment
   before any hold.
3. The requested service and input fields are resolved through the `catalog` service and
   the `integration` adapter registry (Adapter + Factory).
4. `wallet` places one `HOLD` (total = bill + fee) and appends the ledger entry; the
   database and service prevent a negative balance. `fees` selects a configured Strategy
   and calculates the fee and 40% agent commission.
5. The biller adapter performs `pay` with a 10 s timeout (`billers.timeout=10s`). Its
   failure is mapped to a stable `FailureReason`, never leaking biller protocol details.
6. Settlement is a State-machine transition: biller success -> `COMPLETED` and capture;
   definitive refusal -> `FAILED` then `REFUNDED` with release of the hold; timeout or
   uncertain result -> `UNKNOWN` with money still held. `UnknownPaymentRequeryJob`
   (Command) re-queries at 1, 5 and 15 minutes; the payment stays `UNKNOWN` if still
   inconclusive, and reconciliation resolves it only when the settlement file is conclusive.
7. After commit, the payment event is published through `EventPublisher`. Under the
   default profile `SpringEventPublisher` delivers in process; under the `rabbit` profile
   `RabbitEventPublisher` sends to RabbitMQ, consumed by the notification listener and the
   reconciliation event listener (Observer).
8. Every payment and admin action is recorded in `audit_log` and status history so support
   can explain any balance or state change.

### 2.3 Quality attribute analysis

| Attribute | Mechanisms | Trade-off / risk accepted | Evidence |
|---|---|---|---|
| **Performance (NFR-03)** | `Money` and `NUMERIC(19,2)` keep exact decimals; targeted indexes (`ix_payments_customer_created`, `ix_payments_retry_due`, one-in-flight bill index); post-commit event publish; configurable Hikari pool (`DB_POOL_SIZE:50`, minimum-idle 5) | Single host and a 50-connection ceiling under PostgreSQL's default 100 connections; same-wallet payments serialize by design | 100 payments/s for 60 s: 6000/6000, p95 471 ms, p99 1544 ms |
| **Availability & resilience (NFR-04)** | Per-biller timeouts; one adapter per biller so one failing biller does not block the others; Unknown holds and requery; notification retry (3 retries) and dead-letter queues; Compose health checks for db, rabbitmq and app; broker failure falls back to in-process notifications | At-least-once broker delivery requires idempotent consumers; no transactional outbox (see limitations); one Compose host is a single point of failure | `HardCasesTest` resilience tests, notification tests, DLQ tests, health checks |
| **Modifiability (NFR-05, HC-08)** | `BillerAdapter` + `BillerAdapterRegistry`; profile-switched `EventPublisher`; configuration-driven fee strategies and fraud limits; module boundary tests | Adding a biller still requires a test and configuration, and adapter protocols must be translated explicitly | ElectroCo v2 changed 8 files only; NetCo added in 3 files only (section 5) |

## 3. Event-driven evolution: RabbitMQ (ADR-0004)

Notifications and Reconciliation were moved onto RabbitMQ without changing
`PaymentService`'s publication contract or payment flow. ADR-0004 compares staying
in-process, RabbitMQ and Kafka; RabbitMQ was chosen for low-volume domain events, native
routing, durable queues, dead-lettering, a small Compose footprint and a management UI.

| Element | Implementation |
|---|---|
| Exchange | Durable direct exchange `paylink.payment.events`; routing keys `payment.completed` and `payment.failed` |
| Notification queue | Durable `paylink.notifications.payment-events`, DLX `paylink.payment.events.dlx`, DLQ `paylink.notifications.payment-events.dlq` (routing key `payment-events.dead`) |
| Reconciliation queue | Dedicated durable `paylink.reconciliation.payment-events`, own DLX/DLQ `paylink.reconciliation.payment-events.dlq`, own `ReconciliationPaymentEventListener` and `ReconciliationEventCodec`; never shares the notification queue |
| Publication timing | `RabbitEventPublisher` sends only after transaction commit; persistent JSON messages; rolled-back payments send nothing |
| Failure handling | Broker publish failure logs a warning and falls back to idempotent `NotificationService.handlePaymentEvent`; rejected messages are not requeued and go to the DLQ |
| Profiles and Compose | Default profile uses in-process `SpringEventPublisher`; `SPRING_PROFILES_ACTIVE=rabbit` (default in Compose) uses RabbitMQ; `rabbitmq:4-management` on ports 5672/15672 with a `rabbitmq-diagnostics ping` health check |
| Idempotency | Notification idempotency key and reconciliation journal unique `(payment_id, event_type)` neutralise duplicate delivery; reconciliation reruns do not capture twice |

Reconciliation (US-25/HC-07) is exposed only to ADMIN:
`POST /api/admin/reconciliation/runs?billerCode=...` accepts the settlement CSV
`reference,biller_reference,account,amount,paid_at` and returns a stored report with
matched counts, captured/refunded Unknown counts and discrepancies
(`SETTLED_BUT_FAILED`, `PAYMENT_NOT_FOUND`, `AMOUNT_MISMATCH`); `GET
/api/admin/reconciliation/runs/{runId}` retrieves it and `GET
/api/admin/reconciliation/events` lists the consumed event journal. A failed payment is
flagged and never changed automatically; an `UNKNOWN` payment completes or refunds only
when the file is conclusive. The review rejected the first draft's shared queue and
cross-module codec import because competing consumers would steal each other's events.

## 4. Pattern catalogue

| Pattern | Location | Problem solved | Note |
|---|---|---|---|
| **Strategy** | `fees/strategy` (`FeeStrategy`, `FixedFeeStrategy`, `PercentageFeeStrategy`, `TieredFeeStrategy`, `PromotionFeeStrategy`, `FeeStrategyRegistry`) | Four fee models and promotions, editable in configuration without touching payment; Strategy selected by rule, promotion decorates the base | `docs/patterns/strategy-fees.md` |
| **Chain of Responsibility** | `fraud/service` (`FraudRule`, `FraudChain`, `BlockedAccountRule`, `VelocityRule`, `DailyLimitRule`, `FraudConfig`) behind root port `FraudCheckService` | Independent pre-hold checks with first-denial-wins, readable reasons and configured limits; shared-kernel port avoids payment/fraud coupling | `docs/patterns/chain-fraud.md` |
| **Adapter + Factory** | `integration/service` (`BillerAdapter`, `BillerAdapterRegistry`, `ElectroCoAdapter`, `AquaCoAdapter`, `TopUpNetAdapter`, `NetCoAdapter`) | Four unlike biller protocols behind one port; registry picks an adapter by `BillerCode`; protocol and currency mapping stay inside integration | `docs/patterns/adapter-factory-billers.md` |
| **State** | `payment/entity` (`Payment`, `PaymentStatus`, `PaymentState`, `BillerOutcome`, `OutcomeEffect`) | Enforces brief section 2.5 transitions and final states; prevents invalid moves from final states and drives capture/release/Unknown effects | `docs/patterns/state-payment.md` |
| **Observer** | root `EventPublisher`/`PaymentEvent`; `notification/messaging` (`RabbitEventPublisher`, `RabbitPaymentEventListener`) and `reconciliation/messaging` | Decouples payment completion/failure from SMS/email/push retries and reconciliation consumption; broker transport is a profile switch | `docs/patterns/observer-notifications.md` |
| **Command (extra)** | `payment/service` (`PaymentCommand`, `RequeryUnknownPayment`, `StopWaitingForBiller`, `UnknownPaymentRequeryJob`) | Encapsulates scheduled Unknown payment resolution at 1/5/15 minutes with persisted `next_retry_at` | Covered in `docs/patterns/state-payment.md` |

Each pattern note records the problem, code before the pattern, the structured AI prompt
and answer, our review critique (including rejected AI suggestions) and final code. Key
critiques: fee rules were re-keyed from catalog ids to service codes and commission is paid
from PayLink's fee via `COMMISSION_PAYOUT` so no money is created; `FraudCheckService` and
its nested `Command`/`Decision` records were moved to the shared kernel to avoid a module
cycle; the reconciliation consumer got its own queue and codec rather than sharing the
notification queue; and promotion is a decorator rather than a stored replacement rule.

## 5. Change request: ElectroCo API v2 (NFR-05) and HC-08

The mock ElectroCo announced API v2: renamed fields, whole piasters and HMAC-signed
requests. The change is absorbed by the integration module and configuration; the rest of
PayLink keeps its internal `Money` (EGP), `meterNumber` field and catalog definitions.

| v1 concept | v2 contract | Translation location |
|---|---|---|
| `GET /api/v1/bills/{meterNumber}` -> `amountDue` | `GET /api/v2/bills/{meterId}` -> `dueAmountPiasters` | `ElectroCoMessages` converts integer piasters to exact `Money` EGP |
| `POST /api/v1/payments` `reference,meterNumber,amount` | `POST /api/v2/payments` `clientReference,meterId,amountPiasters` | `ElectroCoAdapter` maps internal request fields to v2 JSON |
| Response `status,receiptNumber,errorCode` | `paymentStatus,receiptId,reasonCode` | `ElectroCoMessages` maps back to internal `BillerResult`/`FailureReason` |
| No signature | Every request sends `X-EC-Timestamp` (epoch seconds) and `X-EC-Signature` = lower-case hex HMAC-SHA256 of `METHOD + "\n" + path + "\n" + timestamp + "\n" + body` | `ElectroCoSignature`, injectable `Clock`, shared secret configured as `billers.electroco.secret=${BILLERS_ELECTROCO_SECRET:electroco-v2-dev-secret}` |
| Status re-query | `GET /api/v2/payments/{clientReference}` | `ElectroCoAdapter.queryStatus`; 404 is still pending, not failure |

**Exact changed files (merge commit `323f1fc`, all 8):**

1. `src/main/java/com/uni/paylink/integration/service/BillerProperties.java` — secret property binding
2. `src/main/java/com/uni/paylink/integration/service/ElectroCoAdapter.java` — v2 paths, request/response mapping, signed calls
3. `src/main/java/com/uni/paylink/integration/service/ElectroCoMessages.java` — field renames and piaster/EGP conversion
4. `src/main/java/com/uni/paylink/integration/service/ElectroCoSignature.java` (new) — canonical signing and HMAC helper
5. `src/main/java/com/uni/paylink/integration/service/IntegrationConfig.java` — wires secret and clock into the adapter
6. `src/main/resources/application.properties` — `billers.electroco.secret` configuration
7. `src/test/java/com/uni/paylink/integration/service/ElectroCoAdapterTest.java` — 14 tests including signature, piasters exactness, status mapping and timeout
8. `src/test/java/com/uni/paylink/integration/service/StubBiller.java` — signed test biller support

No file in `catalog`, `payment`, `wallet`, `fees`, `fraud`, `notification`, `reconciliation`,
`accounts`, `platform` or shared root changes; `git diff --name-only 323f1fc^1 323f1fc`
returns exactly the list above and `ModuleBoundaryTest` stays green. A review rejected the
AI's first proposal to rename fields or switch to piasters across all DTOs/modules, which
would have broken NFR-05; the final adapter keeps all translation in integration.

**HC-08 new biller (NetCo, optional FR-15 batch adapter):** commit `6bff8a1` adds only
`src/main/java/com/uni/paylink/integration/service/NetCoAdapter.java`,
`src/main/resources/application.properties` (two lines, `billers.netco.enabled=true`) and
`src/test/java/com/uni/paylink/integration/service/NetCoAdapterTest.java` (3 files, 112
insertions). The registry finds the fourth adapter with no change to payment, wallet, fees,
catalog or shared contracts.

## 6. Tests, TDD evidence, hard cases and NFR-03

### 6.1 Test and coverage results

Fresh verification on the complete Phase 2 integration tree (main plus RabbitMQ,
reconciliation and load-test PRs, 2026-12-18; embedded PostgreSQL 14.25 locally,
PostgreSQL 16 in CI; JDK 25 locally, Java 17 target):

- `Tests run: 291, Failures: 0, Errors: 0, Skipped: 0` across 48 test suites;
- JaCoCo: line coverage **87.9% (3132/3563)**, branch coverage 69.52% (673/968);
  `jacoco:check` enforces `LINE > 70%` inside `mvn verify` and CI;
- Checkstyle passes; all 10 Flyway migrations validate against PostgreSQL; ArchUnit
  `ModuleBoundaryTest` passes; 18 controllers expose the documented API.

### 6.2 TDD evidence (failing test -> implementation -> cleanup/refactor)

Commit history shows test-first cycles on multiple features; representative examples:

| Feature | Failing test commit first | Implementation commit | Cleanup / follow-up |
|---|---|---|---|
| Payment service + state machine | `da911ad` `test(payment): add failing tests for the payment service and the payment state machine` | `9a8bcb1` `feat(payment): payment service with inquiry, hold, biller call and capture, release or Unknown` | `b61643f` `refactor(payment): move the bill input rules out of PaymentService`; Command job test `256561d` -> `3808f05` |
| Fraud chain + V2_8 blocks | `d268d5f` `test(fraud): add failing tests for the fraud chain and account blocks` | `ec00ee2` `feat(fraud): add V2_8 account blocks and the fraud rule chain` | `36d7181` `test(fraud): make the V2_8 migration test independent...`; `b434744` style cleanup |
| Catalog browsing + admin CRUD | `13487af` `test(catalog): add failing API tests for browsing and admin CRUD` | `3a71f23` `feat(catalog): add catalog browsing and admin CRUD APIs with audit` | `f1a771c` `feat(catalog): adopt the BillerCatalog read port` |
| RabbitMQ event transport | `1880cb3` `test(notifications): add failing RabbitMQ event transport tests [ADR-0004]` | `369e0c6` `feat(notifications): deliver payment events through RabbitMQ [ADR-0004]` | `4292421` `style(notifications): remove unused StandardCharsets import...` |
| Reconciliation + Rabbit consumer | `a3d0b52` `test(reconciliation): cover settlement reconciliation through the admin API`; `2dc443c` `test(reconciliation): fail for RabbitMQ payment-event consumer...` | `26613d0` `feat(reconciliation): compare settlement files and resolve Unknown payments [US-25]`; `39a3981` `feat(reconciliation): consume payment outcomes...` | `436...` verified by `ReconciliationApiTest`/`ReconciliationEventFlowTest`; rerun idempotency covered |
| ElectroCo API v2 | `db9a4d0` `test(integration): ElectroCo adapter tests for API v2` | `0782990` `feat(integration): speak ElectroCo API v2...` | merged through PR #26 with `StubBiller` helper cleanup |

### 6.3 Eight hard cases (brief section 2.7)

| # | Hard case | Automated test(s) and expected outcome |
|---|---|---|
| 1 | Same request twice (slow network) | `HardCasesTest.hc01SameIdempotencyKeyTwiceIsOneChargeAndTheSameAnswer` and `hc01TheSameKeyFromTwoThreadsAtOnceIsStillOneCharge`: one payment row, one `HOLD`, one `CAPTURE`, same response and one biller call; same key with a different body returns 409 |
| 2 | ElectroCo answers after 12 s | `HardCasesTest.hc02SlowElectroCoLeavesThePaymentUnknownWithTheMoneyHeldUntilTheRequeryConfirmsIt`: timeout -> `UNKNOWN`, money held, processing message, no refund; requery moves `UNKNOWN -> COMPLETED`; `UnknownPaymentRequeryJobTest` pins 1/5/15-minute schedule; `ElectroCoAdapterTest.slowAnswerIsATimeoutNeverAFailure` |
| 3 | AquaCo refuses with error code | `HardCasesTest.hc03AquaCoRefusalFailsThenRefundsAndAnnouncesTheReason`: history `FAILED` then `REFUNDED`, `failureCode=AMOUNT_EXCEEDS_BILL`, one `RELEASE`, full balance restored, failure event carries reason |
| 4 | Two payments from one wallet at once | `WalletServiceImplTest.twoConcurrentHoldsCannotOverdrawTheWallet` (two threads with a start latch): one hold succeeds, one gets `InsufficientFundsException`, balance never negative; payment-level insufficient balance is also covered |
| 5 | SMS provider is down when payment completes | `NotificationServiceTest.failingSmsGatewayRetriesThreeTimesAndMarksUndeliveredWithoutBlockingOthers`: payment still completes; email/push delivered; SMS tried 3 times and stored `UNDELIVERED`; `RabbitPaymentEventListenerTest` covers broker path |
| 6 | TopUpNet callback arrives twice with success | `HardCasesTest.hc06DuplicateTopUpNetSuccessCallbackCompletesOnceAndTheSecondIsLogged`: one capture, one `COMPLETED`, no second status query, duplicate logged `Duplicate or late callback for <ref> ignored` |
| 7 | Settlement file lists a Failed payment as settled | `ReconciliationApiTest.settlementListingAFailedPaymentFlagsADifferenceAndLeavesItUnchanged`: `SETTLED_BUT_FAILED` diff, payment remains `REFUNDED`, stored run/diff/settlement rows, audit entry; sibling tests cover unknown resolution, `PAYMENT_NOT_FOUND`, `AMOUNT_MISMATCH`, rerun idempotency and admin-only access |
| 8 | Add a new biller | `NetCoAdapterTest` proves the fourth adapter is registered and accepts a batch payment with money held; `ModuleBoundaryTest` stays green; the commit `6bff8a1` changes only 3 files outside other modules (section 5) |

### 6.4 NFR-03 load test (100 payments/s for 1 minute, p95 < 2 s)

The k6 baseline on the Docker Compose stack with the default Hikari pool **failed**:
only 307 iterations completed (`17` returned 2xx/`COMPLETED`, `290` failed or timed out),
5,592 dropped iterations at 300 max VUs, average 47.95 s and p95 60 s. Diagnosis: each
payment held one pool connection while the `AFTER_COMMIT` notification listener
(`REQUIRES_NEW`) borrowed a second connection; the default pool of 10 connections
collapsed effective concurrency.

Fix (small, no change to payment semantics): publish payment events after the transaction
returns (so the payment transaction releases its connection before the notification
transaction opens its own), and tune HikariCP to
`spring.datasource.hikari.maximum-pool-size=${DB_POOL_SIZE:50}` with `minimum-idle=5`.

| Metric | Failed Compose baseline | Passing run (`LoadTestIT`, 2026-12-17) | Target |
|---|---|---|---|
| Offered load / duration | 100/s, 60 s | 100/s, 60.29 s | 100/s for 60 s |
| Payments | 307 completed iterations | 6,000 total, 6,000 distinct customers, 6,000 distinct bills | — |
| Successful (`200`, `COMPLETED`) | 17 | **6,000 (100.00%)** | — |
| Failed payments / errors | 290 failed/timed out | **0** | 0 |
| Latency p50 | — | 197 ms | — |
| Latency p95 | 60 s (timeout-bound) | **471 ms** | **< 2,000 ms** |
| Latency p99 / max | — | 1,544 ms / 2,050 ms | — |

The passing run is `src/test/java/com/uni/paylink/load/LoadTestIT.java` against the real
application, embedded PostgreSQL 14.25 on the local Windows host and the real `ElectroCoMock`
process on port 9001; raw JSON is in `target/load-test-report.json`. The opt-in JUnit
harness is excluded from default `mvn verify` by surefire naming; `load-tests/payments-100rps.js`
is the Compose/k6 harness. Results are documented in `docs/deployment/load-test-results.md`.

## 7. Pipeline, local deployment, rollback and deployment comparison

### 7.1 CI/CD pipeline (`.github/workflows/ci.yml`)

On every push and pull request: `build` (`./mvnw -B -DskipTests compile`), `lint`
(`checkstyle:check`), `test` (`./mvnw -B verify` against a PostgreSQL 16 service, running
unit/integration/ArchUnit/Flyway tests and the JaCoCo >70% line gate, uploading the
`jacoco-report` artifact), and `docker` (`docker compose up -d --build --wait
--wait-timeout 180`, logs on failure, `docker compose down -v` always). On pushes to
`main` only, `deploy` waits for `docker`, starts the full six-container stack, verifies
`GET http://localhost:8080/actuator/health` contains `"status":"UP"`, and always tears down.
Pull requests require another teammate's approval and protected main accepts merge commits
only; no direct pushes, no force-push, no self-approval.

### 7.2 Local deployment (README, two commands)

```bash
git clone https://github.com/Omar-E-Khalifa/paylink.git && cd paylink
docker compose up --build
```

Open `http://localhost:8080/actuator/health` (`{"status":"UP"}`), Swagger UI at
`/swagger-ui/index.html`, OpenAPI JSON at `/v3/api-docs`, and RabbitMQ management at
`http://localhost:15672` (`paylink` / `paylink_dev` defaults from `.env.example`).
Compose runs six containers: `app` (8080, Spring profile `rabbit` by default), `db`
(`postgres:16`, volume `pg-data`), `rabbitmq` (`rabbitmq:4-management`, ports 5672/15672,
volume `rabbitmq-data`), `electroco-mock` (9001), `aquaco-mock` (9002) and
`topupnet-mock` (9003). Health checks gate `app` on `db` and `rabbitmq`; mock billers are
plain Java 17 servers with `/admin/mode`, `/admin/reset`, `/admin/bills` and
`/admin/stats` controls.

### 7.3 Rollback

If a deploy on `main` fails health checks or regresses: revert the bad merge/commit on
`main` (preferred, triggers redeploy) or check out the previous known-good tag/commit;
run `docker compose up -d --build --wait --wait-timeout 180`; verify
`GET http://localhost:8080/actuator/health` returns `{"status":"UP"}`. Flyway is
forward-only (`ddl-auto=validate`): never edit an applied migration; restore the pre-deploy
`pg-data` snapshot or add a new forward corrective migration (`V2_xx__...`). Full runbook:
`docs/deployment/rollback.md`.

### 7.4 Deployment comparison (`docs/deployment/deployment-comparison.md`)

| Dimension | Local Docker Compose (current) | Managed PaaS + managed Postgres + CloudAMQP | AWS ECS Fargate + RDS Multi-AZ + Amazon MQ |
|---|---|---|---|
| Components | Six containers on one host | App service + managed DB + managed RabbitMQ | Fargate tasks + ALB + RDS + Amazon MQ |
| Estimated monthly cost | $0 (developer/CI host) | ~$25–$60/mo starter tiers | ~$140–$280+/mo |
| Scaling | Vertical only; single host | Quick horizontal/vertical scaling, managed DB options | Auto-scaling tasks, Multi-AZ DB, cloud capacity |
| Availability & backups | Single point of failure; manual `pg-data` snapshots | Automated DB backups, rolling deploys | Multi-AZ HA, automated backups, PITR |
| Security & ops | Local network; `.env` secrets; low effort (2 commands) | TLS, platform vault; low-medium effort | VPC/IAM/KMS/Secrets Manager; high operational effort |
| Main risk | Host/disk loss stops everything and loses unbacked volumes | Vendor lock-in and noisy-neighbor limits on starter tiers | Over-engineering/cost for low initial traffic |

Recommendation: local Compose remains right for course demos and early pilots because it
is deterministic and mirrors local CD; managed PaaS is the first production MVP choice for
TLS, backups and horizontal scaling; AWS ECS/RDS/Amazon MQ becomes justified at high
volume or regulatory/Multi-AZ requirements.

## 8. Team roles and leadership rotation

| Role (brief section 7) | Phase 1 lead | Phase 2 lead | Main Phase 2 evidence |
|---|---|---|---|
| Requirements & product | Youssef Ibrahim Mohamed | Omar Essam Khalifa | Notifications API/templates and retry, UI console/catalog wiring, product docs; Phase 1 requirements pack and prompt-log stories |
| Quality & DevOps | Omar Essam Khalifa | Marwan Haitham El-Sayed | RabbitMQ transport ADR-0004, reconciliation, NFR-03 load test and Hikari tuning, coverage gate, final verification/report and demo docs; Phase 1 repo/CI/Docker foundation |
| Architecture | Marwan Haitham El-Sayed | Youssef Ibrahim Mohamed | Payment state machine and Command requery, biller adapters, hard cases HC-01/02/03/06, ElectroCo API v2, Adapter/State pattern notes; Phase 1 wallet/ledger architecture and diagrams |

Roles rotated between phases as required; all three members contributed code, tests,
reviews and documentation throughout. Commit messages name the AI tool where AI wrote more
than half of a change, each PR is reviewed by another teammate before merge through the
protected ruleset, and the prompt log records structured prompts plus the rejected/fixed
AI suggestions.

## 9. Lessons about AI (from `docs/prompt-log.md`)

The prompt log has **21 entries**: 14 from Phase 1 and **7 new Phase 2 entries**. Across
the log, 20 entries record a fixed/corrected answer, 10 record an explicitly rejected
suggestion (some entries record both), and 3 record accepted-with-verification outcomes.
All 7 new Phase 2 entries include at least one rejected or fixed AI suggestion.

**Where AI helped most:** producing the bulk of migrations, entities/services/controllers
and integration tests quickly; drafting six consistency-checked diagrams; proposing the
RabbitMQ exchange/queue/DLQ topology and profile wiring; writing 14 ElectroCo v2 adapter
tests including piaster exactness and HMAC edge cases; analyzing the k6 baseline and
producing the Hikari/post-commit fix; and drafting docs/report structure. AI was also
useful as a reviewer when we gave it explicit constraints (module boundaries, money rules,
acceptance criteria) and asked it to check assumptions before editing.

**Where AI failed and what we changed:**

| Failure in the log | Why it was wrong | What we did / lesson |
|---|---|---|
| RabbitMQ first draft used `spring-boot-starter-amqp` (did not provide `@RabbitListener` in Boot 4), published inside the payment transaction, and let broker failure escape | Wrong dependency; rolled-back payments would emit events; broker outage could break payment responses | Switched to `spring-boot-starter-rabbitmq`; moved send to `afterCommit` with rollback tests; added idempotent in-process fallback and DLQ tests. Lesson: specify transaction and failure semantics, then compile and test |
| Reconciliation consumer shared the notification queue and imported notification codec/config | Competing consumers would steal events; cross-module imports would break ADR-0001 | Dedicated durable reconciliation queue bound to the same exchange, own codec/listener and idempotent journal. Lesson: include ownership and topology in the prompt |
| ElectroCo v2 proposal renamed `meterNumber` and changed `Money` to piasters across catalog/payment/DTOs; signature draft omitted decoded path and injectable clock | Breaks NFR-05 and module boundaries; untestable time dependency | Confined mapping/signing to integration + configuration (8 files), with injectable clock and stale-request tests. Lesson: state non-functional boundaries as hard acceptance criteria and inspect the file diff |
| NFR-03 diagnosis proposed raising Tomcat threads/timeouts and blaming the 50–300 ms biller delay | Missed the real bottleneck: 10-connection Hikari pool starved by `REQUIRES_NEW` notification transaction during `AFTER_COMMIT` | Measured connection behavior; published after transaction completion and tuned Hikari pool 50/min-idle 5; re-ran 6000/6000 p95 471 ms. Lesson: demand measurements before tuning |
| Docs audit claimed stale `/admin/settlement`, outdated "v2 not built" status and nonexistent consumer names/pattern links | AI trusted stale drafts instead of the code | Rewrote hard-cases/pattern catalogue from actual classes and tests; added missing strategy/chain notes. Lesson: verify every documentation claim against repository code and test output |
| Report draft mixed old failed load baseline with passing run, quoted 251 tests/context errors, and RabbitMQ 3.13 instead of the Compose image 4-management | Numbers came from earlier branches/memory, not the final tree | Re-ran `mvn verify` on the integrated tree and used 291 tests/48 suites/87.9% line plus separated baseline vs pass; corrected image. Lesson: generate final report numbers only from a fresh run |
| Demo script assumed manual SQL for payment results and a nonexistent admin seed/bootstrap; used wrong mock bodies and `/api/billers` | Not checked against the implemented API/mock contract | Replaced with verified `/api/catalog/services`, mock `/admin/*` controls (AquaCo 205 via overpay, ElectroCo 12 s delay), exact reconciliation CSV and one documented local ADMIN bootstrap INSERT. Lesson: test scripts against the real running API; state unavoidable gaps honestly |

**Process lessons:** structured prompts (role, context, constraints, output format) worked
better than open-ended asks; adding tests and boundaries to the prompt caught errors early;
requiring an independent fresh verification run prevented polluted numbers; keeping the
prompt log honest about rejected answers (10 entries) made review easier; and every line
merged was understood and explained by a teammate before the discussion.

## 10. Limitations and follow-ups

- **Local admin bootstrap:** there is no public admin sign-up or seeded admin account;
  admin creation requires an existing ADMIN. The demo script documents one local SQL
  INSERT (BCrypt hash of a development password) for the reconciliation demo; a production
  system should add a secure one-time bootstrap flow.
- **No transactional outbox:** event sending happens after commit; fallback covers broker
  errors, not a process crash between commit and publish. Reconciliation remains the
  safety net; add an outbox when zero event loss on crash is required.
- **At-least-once broker semantics:** notification and reconciliation consumers are
  idempotent; message redelivery must preserve those unique constraints.
- **Single-host Compose:** no TLS, replication or high availability; secrets use local
  development defaults and are overridable through environment variables. Hikari pool 50
  stays below PostgreSQL's default connection limit.
- **Optional scope:** the NetCo adapter is a minimal batch acceptance adapter (the FR-15
  batch CSV file is not built); refund workflow beyond failed-payment compensation and
  daily totals remain optional follow-ups beyond the required Phase 2 minimum.

## 11. Key documents

`readme.md` · `docs/Requirements.md` · `docs/adr/0001-0004` · `docs/patterns/` ·
`docs/tests/hard-cases.md` · `docs/deployment/load-test-results.md` ·
`docs/deployment/quality-analysis.md` · `docs/deployment/deployment-comparison.md` ·
`docs/deployment/rollback.md` · `docs/prompt-log.md` · `docs/demo-script.md` ·
`docs/Designs/01`–`06` draw.io diagrams.
