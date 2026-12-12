# Payment & Integration Foundation (Sprint 0, Member 2)

Status: draft for the end-of-Sprint-0 meeting. Packages follow ADR-0001: `com.uni.paylink.<module>.{dto,entity,service}`, plus the module-internal `repository` and `exception` packages from the ADR revisions. `PaymentRepository` is a persistence port and lives in `payment/repository`. `Money` stays at `com.uni.paylink.Money`.

## 1. Payment state machine

```mermaid
stateDiagram-v2
    [*] --> INITIATED
    INITIATED --> FUNDS_HELD: fraud checks pass + funds available
    INITIATED --> REJECTED: fraud fails / insufficient funds
    FUNDS_HELD --> SENT_TO_BILLER: request sent to biller
    SENT_TO_BILLER --> COMPLETED: biller confirms
    SENT_TO_BILLER --> FAILED: biller refuses
    SENT_TO_BILLER --> UNKNOWN: no answer in 10 s
    UNKNOWN --> COMPLETED: callback / retry / settlement confirms
    UNKNOWN --> FAILED: biller refuses / reconciliation finds nothing
    FAILED --> REFUNDED: hold released to wallet
    COMPLETED --> [*]
    REJECTED --> [*]
    REFUNDED --> [*]
```

### Transition rules
| From | To | Trigger | Source (history) |
|---|---|---|---|
| INITIATED | FUNDS_HELD | Fraud chain passes, `WalletService.hold` ok | WALLET |
| INITIATED | REJECTED | A fraud rule fails or balance insufficient | FRAUD_CHECK / WALLET |
| FUNDS_HELD | SENT_TO_BILLER | Adapter `pay` called | SYSTEM |
| SENT_TO_BILLER | COMPLETED | `BillerStatus.SUCCESS` | BILLER_RESPONSE |
| SENT_TO_BILLER | FAILED | `BillerStatus.FAILED` | BILLER_RESPONSE |
| SENT_TO_BILLER | UNKNOWN | `BillerStatus.TIMEOUT` (10 s) | TIMEOUT |
| UNKNOWN | COMPLETED | Re-query, callback or settlement confirms | RETRY / CALLBACK / RECONCILIATION |
| UNKNOWN | FAILED | Biller refuses or reconciliation finds no payment | RETRY / CALLBACK / RECONCILIATION |
| FAILED | REFUNDED | `WalletService.release` done | WALLET |

Invariants:
1. Final states: COMPLETED, REJECTED, REFUNDED. No transition out.
2. UNKNOWN never goes to REFUNDED directly; it must become FAILED first (US-12).
3. PENDING from TopUpNet keeps the payment in SENT_TO_BILLER until the callback.
4. A refund of a COMPLETED payment is a separate Refund record, not a transition (A-16).
5. The transition table exists once, in `PaymentStatus`; `Payment.transitionTo` is the only way to change status and always writes history.
6. Hold amount = `totalAmount` (bill + fee), released in full on failure (A-06).

## 2. Domain design

**Payment**: id, reference (unique), idempotencyKey (unique per customer), customerId, walletId, agentId (nullable), billerId, serviceId, accountIdentifier (meter number, phone number, ...), billAmount, fee, totalAmount (all `com.uni.paylink.Money`), status, billerReference, failureCode, failureMessage, sentAt, completedAt, nextRetryAt, retryCount, createdAt, updatedAt, version.

version is the optimistic lock (`@Version` in the persistence mapping). Two writers can touch the same payment at once: two TopUpNet callbacks arriving together (hard case 6), or a callback racing the UNKNOWN re-query sweeper. Both read SENT_TO_BILLER or UNKNOWN and both try to complete it; the version check makes the second save fail, it reloads, sees a final state and ignores and logs the event. Without it the second writer could capture twice.

Money: `Payment` uses `com.uni.paylink.Money` (scale 2, HALF_UP, the same type `WalletService.hold` takes), so the rounding rule lives in one place. `totalAmount = billAmount.add(fee)`.

Failures: `failureCode` is a stable code (the `FailureReason` name for biller refusals, or a rule code for rejections) so the SMS text can be chosen from it; `failureMessage` is the customer-facing text. FAILED and REJECTED are only reachable through `Payment.fail(target, source, code, message)`, which records both. The Payment Processing service maps a biller's `FailureReason` into the code and message, so the aggregate imports no integration types and there is no payment -> integration edge from `Payment` (ADR-0002).

Retries: `scheduleRetry(...)` and `registerRetryAttempt()` are only valid in UNKNOWN; leaving UNKNOWN clears `nextRetryAt`. The Sprint 2 sweeper reads `findByStatusAndNextRetryAtBefore(UNKNOWN, now)`.

**PaymentStatusHistory** (append-only): id, paymentId, fromStatus (null for first), toStatus, source, reason, createdAt.

Idempotency (US-11): look up by `(customerId, idempotencyKey)`; if found, `assertSameRequestAs(billerId, serviceId, accountIdentifier, billAmount)` then return the original result; otherwise `DuplicateRequestConflictException` (409). The fingerprint includes the account identifier: same biller and amount but a different meter is a different bill, not a repeat. The fee is left out on purpose: it is computed by PayLink, not sent by the customer, so a repeat must return the original result (with the original fee) even if the fee settings changed in between.

### Proposed Flyway DDL (V3: written by Member 2, committed by Member 3)
```sql
CREATE TABLE payments (
  id UUID PRIMARY KEY,
  reference VARCHAR(40) NOT NULL UNIQUE,
  idempotency_key VARCHAR(100) NOT NULL,
  customer_id UUID NOT NULL REFERENCES users(id),
  wallet_id UUID NOT NULL REFERENCES wallets(id),
  agent_id UUID REFERENCES users(id),
  -- biller_id / service_id get FKs once the Biller Catalog tables exist
  biller_id UUID NOT NULL,
  service_id UUID NOT NULL,
  account_identifier TEXT NOT NULL,
  bill_amount NUMERIC(19,2) NOT NULL CHECK (bill_amount > 0),
  fee NUMERIC(19,2) NOT NULL CHECK (fee >= 0),
  total_amount NUMERIC(19,2) NOT NULL,
  status VARCHAR(20) NOT NULL,
  biller_reference VARCHAR(100),
  failure_code VARCHAR(50),
  failure_message VARCHAR(255),
  sent_at TIMESTAMPTZ,
  completed_at TIMESTAMPTZ,
  next_retry_at TIMESTAMPTZ NULL,
  retry_count INT NOT NULL DEFAULT 0,
  retry_of UUID REFERENCES payments(id),
  created_at TIMESTAMPTZ NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE (customer_id, idempotency_key)
);
CREATE INDEX idx_payments_wallet_day ON payments (wallet_id, created_at);
CREATE INDEX idx_payments_status ON payments (status);
CREATE INDEX idx_payments_account ON payments (biller_id, service_id, account_identifier);
-- at most one payment in flight per bill
CREATE UNIQUE INDEX ux_payments_one_inflight_bill ON payments (biller_id, service_id, account_identifier)
  WHERE status NOT IN ('COMPLETED','FAILED','REJECTED','REFUNDED');
CREATE INDEX idx_payments_retry_due ON payments (next_retry_at) WHERE status = 'UNKNOWN';

CREATE TABLE payment_status_history (
  id UUID PRIMARY KEY,
  payment_id UUID NOT NULL REFERENCES payments(id),
  from_status VARCHAR(20),
  to_status VARCHAR(20) NOT NULL,
  source VARCHAR(30) NOT NULL,
  reason VARCHAR(255),
  created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_psh_payment ON payment_status_history (payment_id, created_at);
```

## 3. BillerAdapter contract

```java
public interface BillerAdapter {
    BillerCode code();
    InquiryResult inquire(InquiryRequest request);
    BillerResult pay(BillerPaymentRequest request);
    BillerResult queryStatus(String paymentReference);
}
```
- `BillerAdapterRegistry` (Factory) selects the adapter by `BillerCode`. It is a plain class in Sprint 0; Spring wiring (`@Component`, injected `List<BillerAdapter>`, refusing two adapters with the same code) comes in Sprint 1 with the first adapter.
- Timeout (10 s) and Unknown retries (1, 5, 15 min, Command pattern) are handled by Payment Processing, not by adapters. On network timeout an adapter returns `BillerResult.timeout()`.
- Async results go through `BillerCallbackHandler`; Payment Processing ignores duplicates and logs them.
- All amounts crossing this interface are `com.uni.paylink.Money` in EGP, the same type Wallet and Payment use. Unit conversion (e.g. piasters in ElectroCo v2) stays inside the adapter.

## 4. Biller contracts (what each adapter hides)

| | ElectroCo | AquaCo | TopUpNet |
|---|---|---|---|
| Protocol | REST/JSON | SOAP-style XML over HTTP | REST/JSON async + callback |
| Speed | < 1 s | 2-4 s | "accepted" now, result in minutes |
| Required fields | meter number | account number (confirm with instructors' contract) | phone number |
| `pay` returns | SUCCESS / FAILED | SUCCESS / FAILED | PENDING, then callback |
| Special rule | v2 (Phase 2): renamed fields, piasters, signed requests | Refuses amount above bill (AMOUNT_EXCEEDS_BILL) | Duplicate callback must be ignored |
| `queryStatus` | query by reference | query by reference | query by reference |

The mock billers in `mock-billers/` implement these behaviours (see its README and `docs/tests/hard-cases.md`). Exact endpoint paths, field names and error codes come from the instructors' contract; fill each into its adapter's mapping class (one place per biller, so ElectroCo v2 changes only that class).

### Biller result mapping
| BillerStatus | Payment effect |
|---|---|
| SUCCESS | SENT_TO_BILLER -> COMPLETED |
| FAILED | SENT_TO_BILLER -> FAILED -> REFUNDED, SMS with `FailureReason.message()` |
| PENDING | stay SENT_TO_BILLER, wait for callback |
| TIMEOUT | SENT_TO_BILLER -> UNKNOWN, hold stays, schedule re-queries |

## 5. DTOs
`InquiryRequest(biller, fields)`, `InquiryResult(found, amountDue, billerReference, reason, rawCode)`, `BillerPaymentRequest(paymentReference, biller, fields, amount)`, `BillerResult(status, billerReference, reason, rawCode)`. `FailureReason` enum is shared by all adapters. `amountDue` and `amount` are `Money` (EGP), the same type the wallet and the payment aggregate take.

## 6. Events (proposal for the meeting)
`PaymentCompleted`, `PaymentFailed`, `PaymentUnknown`, `PaymentRefunded`, each with `paymentId, reference, customerId, amount, reason, occurredAt`. Consumed by Notifications and Reconciliation via RabbitMQ.

## 7. Agreed with Members 1 and 3
- `WalletService.hold` takes the total (bill + fee). The wallet writes fee income and agent commission atomically inside `capture(paymentId, CaptureSettlement(fee, agentCommission, agentId), actorId)` (M1 rule L8); Payment Processing builds `CaptureSettlement` from the Fees settings.
- `hold`, `capture` and `release` are idempotent per `paymentId` (US-13).
- Packages per ADR-0001; `com.uni.paylink.Money` in `Payment`.
- Migrations: V2 = wallet fixes and SYSTEM seed (Member 3), V3 = `payments` and `payment_status_history` from section 2.

### Open points
1. Exceptions and API error format: `IllegalStateTransitionException` (409), `DuplicateRequestConflictException` (409), `UnsupportedBillerException` (400/404), `BillerTimeoutException` (handled internally -> UNKNOWN).
2. Resolved: biller DTOs (`InquiryResult.amountDue`, `BillerPaymentRequest.amount`) now use `Money`, so the contract is fixed before the first adapter is written.
3. Before the payment service: `Instant.now()` is still called in three places in `Payment` (constructor, `apply`, `registerRetryAttempt`). Inject a `Clock` so tests are deterministic.
4. Before the payment service: `retryCount` has no upper bound. The brief allows 3 re-queries (1, 5, 15 min), then reconciliation. Enforce it in the aggregate or in the sweeper?

## 8. First three TDD tests (Sprint 0 deliverable)
1. `PaymentStatusTest.allowedTransitionsMatchTheBriefExactly`
2. `PaymentStatusTest.unknownIsNeverRefundedAutomatically`
3. `PaymentTest.happyPathWritesOneHistoryEntryPerTransition`
All three are in `src/test/java/com/uni/paylink/payment/entity`. They were committed before the code on this branch (`test: add failing tests for payment state transitions`, then `feat: implement payment state machine and Payment aggregate`, then the `style:` cleanup), so they are the TDD evidence for the state machine. A second cycle: `test: update PaymentTest for Money, fingerprint and failure codes` before `feat: use Money, ...`.
