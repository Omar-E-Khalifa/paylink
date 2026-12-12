# Hard cases (brief section 2.7): how each one is tested

Each hard case becomes at least one automated test (brief 3.4). This table says how to set it up and what must be true at the end.
The mock billers are in `mock-billers/`. Change their behaviour with `POST /admin/mode`, and call `POST /admin/reset` before each test.

| # | Situation | Set-up (mock mode or other) | Expected outcome (what the test asserts) | Test level | Ready? |
|---|---|---|---|---|---|
| 1 | The app sends the same payment twice (slow network) | No mock mode. Send `POST /payments` twice with the same `Idempotency-Key`, same body | One payment row, one hold and one capture in the ledger. The second response equals the first. ElectroCo `GET /admin/stats` shows `settled: 1` | API + DB integration | Mock ready |
| 2 | ElectroCo answers after 12 s | ElectroCo `{"delayMs":12000}` | After the 10 s timeout the payment is UNKNOWN and the money stays held. The customer is told it is being processed. Nothing is refunded. The 1-minute re-query finds it PAID, so the payment becomes COMPLETED | API integration (shorten timeouts in the test profile) | Mock ready |
| 3 | AquaCo refuses with an error code | AquaCo `{"failWith":"205"}`, or pay more than the bill | Payment FAILED with `failure_code = AMOUNT_EXCEEDS_BILL`. Hold released, so REFUNDED. Balance back to the start value. One SMS with the reason text | API integration | Mock ready |
| 4 | Two payments from one wallet at the same moment, balance covers one | No mock mode. Two parallel requests (different keys) whose totals together exceed the balance | Exactly one gets past FUNDS_HELD; the other is REJECTED (`INSUFFICIENT_FUNDS`). Balance never below 0, at any point | DB integration with real concurrency (threads + latch) | Needs wallet hold locking |
| 5 | SMS provider is down when a payment completes | Not a biller: needs a fake SMS gateway that always fails (to build in Sprint 1, owner to be named) | Payment still COMPLETED. SMS tried 1 + 3 retries, then marked UNDELIVERED. No exception reaches the payment flow | Notifications integration | Needs SMS stub |
| 6 | TopUpNet calls the callback twice with "success" | TopUpNet `{"duplicateCallback":true}` | Payment COMPLETED once, one capture. The second callback is ignored and logged (rule: once final, ignore and log) | API integration | Mock ready |
| 7 | The settlement file lists a payment PayLink has as Failed | Make a payment fail (e.g. ElectroCo `{"failWith":"EC_PAYMENT_REFUSED"}`), then `POST /admin/settlement` with its reference, account and amount. Run reconciliation on `GET /admin/settlement` | The reconciliation report flags that reference as a difference for support. The payment's state is not changed automatically | Reconciliation integration | Mock ready |
| 8 | A new biller must be added | No mock mode. Add one adapter class and its configuration | Only files in `integration` and configuration change. Shown by the diff and by ModuleBoundaryTest staying green | Architecture test + diff in the report | Rule exists (ArchUnit) |

Also covered by the same mocks:

| Check | Set-up | Expected |
|---|---|---|
| Resilience NFR: one biller outage does not stop the others | One mock `{"down":true}` | Payments to the other two billers still complete |
| ElectroCo v2 change request (Phase 2) | Mock needs a `/api/v2` endpoint: new field names, amounts in piasters, signed requests (not built yet) | Only the ElectroCo adapter changes; the report lists the changed files |
