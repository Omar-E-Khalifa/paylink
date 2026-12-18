# Hard cases (brief section 2.7): automated tests

Every one of the eight hard cases has at least one automated test in the repository. The
table maps each case to the test that proves it and the setup it uses. API-level tests run
on the real PostgreSQL schema (embedded PostgreSQL in local runs, PostgreSQL 16 in CI),
with a real JWT, fraud chain and fee rules; only the biller boundary is scripted unless a
mock biller process is named.

| # | Situation | Setup | Test that proves the expected outcome |
|---|---|---|---|
| 1 | Same payment request arrives twice (slow network) | Same `Idempotency-Key`, then also two threads racing with one key | `payment/service/HardCasesTest.hc01SameIdempotencyKeyTwiceIsOneChargeAndTheSameAnswer` and `hc01TheSameKeyFromTwoThreadsAtOnceIsStillOneCharge`: one payment row, one `HOLD`, one `CAPTURE`, the same answer, one biller call; same key with different amount returns `409` |
| 2 | ElectroCo answers after 12 s (over 10 s timeout) | Adapter timeout mapped to `BillerResult.timeout()`; re-query confirms later | `payment/service/HardCasesTest.hc02SlowElectroCoLeavesThePaymentUnknownWithTheMoneyHeldUntilTheRequeryConfirmsIt`: status `UNKNOWN`, funds stay held, customer message says processing, re-query moves `UNKNOWN -> COMPLETED`; `UnknownPaymentRequeryJobTest.itAsksAtOneFiveAndFifteenMinutesThenWaitsForReconciliationWithTheMoneyHeld` pins the 1/5/15 minute retry clock and `ElectroCoAdapterTest.slowAnswerIsATimeoutNeverAFailure` pins the 10 s client timeout |
| 3 | AquaCo refuses with an error code | Scripted AquaCo refusal `AMOUNT_EXCEEDS_BILL` (`205`) | `payment/service/HardCasesTest.hc03AquaCoRefusalFailsThenRefundsAndAnnouncesTheReason`: `FAILED` then `REFUNDED`, `failure_code = AMOUNT_EXCEEDS_BILL`, one `RELEASE` entry, full balance restored, failure event carries the customer reason |
| 4 | Two payments from one wallet arrive together; balance covers only one | Two threads race `wallets.hold` for 60.00 against a 100.00 balance with a start latch | `wallet/service/WalletServiceImplTest.twoConcurrentHoldsCannotOverdrawTheWallet`: exactly one hold succeeds and one is rejected with `InsufficientFundsException`; final available 40.00, held 60.00, never negative; `payment/service/PaymentServiceTest` covers insufficient-balance rejection through the payment flow |
| 5 | SMS provider is down when a payment completes | `NotificationChannelSender` throws for `SMS`, succeeds for Email/Push | `notification/service/NotificationServiceTest.failingSmsGatewayRetriesThreeTimesAndMarksUndeliveredWithoutBlockingOthers`: payment event is still delivered to Email/Push, SMS is attempted 3 times and stored `UNDELIVERED` with the gateway error; `RabbitPaymentEventListenerTest` proves the broker path keeps the same idempotent handling |
| 6 | TopUpNet calls the callback twice with `success` | First callback completes; task computes status from scripted biller; second callback repeated | `payment/service/HardCasesTest.hc06DuplicateTopUpNetSuccessCallbackCompletesOnceAndTheSecondIsLogged`: one `CAPTURE`, one `COMPLETED` transition, no second biller status call, and the log contains `Duplicate or late callback for <ref> ignored` |
| 7 | Settlement file lists a payment PayLink has as `Failed` | Create a refused/refunded ElectroCo payment, then post a settlement CSV line for it | `reconciliation/ReconciliationApiTest.settlementListingAFailedPaymentFlagsADifferenceAndLeavesItUnchanged`: run report has one discrepancy `SETTLED_BUT_FAILED`, payment stays `REFUNDED`, both `reconciliation_runs`, `settlement_records` and `reconciliation_diffs` rows exist, admin audit recorded; siblings cover `UNKNOWN` resolution from settlement and `PAYMENT_NOT_FOUND` / `AMOUNT_MISMATCH` |
| 8 | A new biller must be added (`NetCo`, fourth biller) | Add `NetCoAdapter` + configuration only | `integration/service/NetCoAdapterTest` (registry serves the fourth biller, batch queued with money held) and `architecture/ModuleBoundaryTest` (no module cycles, shared kernel imports no module) stay green; the NetCo PR (`git show --stat 6bff8a1`) changes only `integration/service/NetCoAdapter.java`, `application.properties` (2 lines) and `NetCoAdapterTest.java` |

## Extra checks covered by the same suites

| Check | Test / evidence |
|---|---|
| Resilience NFR: one biller hanging/down does not stop the others | `payment/service/HardCasesTest.resilienceAHangingBillerDoesNotBlockPaymentsToTheOthers` (AquaCo delayed 3 s, ElectroCo/TopUpNet complete while AquaCo is still waiting) and `resilienceABillerThatIsDownRefundsItsOwnPaymentsOnly`; `BillerAdapterRegistryTest` refuses duplicate adapters |
| ElectroCo API v2 change request | `integration/service/ElectroCoAdapterTest` (14 tests): `/api/v2` paths, `meterId`/`clientReference`, piaster conversion (exact for every amount), `X-EC-Timestamp` + lower-case hex HMAC-SHA256 `X-EC-Signature`, `paymentStatus`/`reasonCode`/`receiptId`, 401 rejection fails safely, timeout stays `UNKNOWN`, bad status handling. Changed production/config files are only `BillerProperties`, `ElectroCoAdapter`, `ElectroCoMessages`, new `ElectroCoSignature`, `IntegrationConfig`, and `application.properties`; tests `ElectroCoAdapterTest`, `StubBiller`. No module outside `integration` changed (`git show --stat 323f1fc`) |
| RabbitMQ broker evolution | `notification/messaging/*Test` (codec, topology, publisher commit/rollback/fallback, listener, profile wiring) and `reconciliation/messaging/*Test` (own queue binding, idempotent consumer, admin journal, malformed message DLQ route). Default profile remains in-process; `rabbit` profile runs in Compose |
| NFR-03 load test | `src/test/java/com/uni/paylink/load/LoadTestIT.java` opt-in JUnit harness plus `load-tests/payments-100rps.js` k6 script; results in `docs/deployment/load-test-results.md` |

## Settlement reconciliation endpoints

The older draft used `/admin/settlement`; the implemented admin API is:

- `POST /api/admin/reconciliation/runs?billerCode=ELECTROCO` with `Content-Type: text/csv`
  and body `reference,biller_reference,account,amount,paid_at` (admin token required) â€”
  returns `201` with the report (`id`, `status`, `settlementRecords`, `matched`,
  `capturedUnknown`, `refundedUnknown`, `discrepancies`, `diffs[]`).
- `GET /api/admin/reconciliation/runs/{runId}` â€” read the stored report later.
- `GET /api/admin/reconciliation/events?billerCode=ELECTROCO` â€” admin view of payment
  outcomes consumed by the reconciliation RabbitMQ consumer (idempotent journal).
