# Payment & Integration Foundation (Sprint 0, Member 2)

Status: draft for the end-of-Sprint-0 meeting. Package names assume `com.uni.paylink.payment.*` and `com.uni.paylink.integration.*`; align them in the meeting.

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

**Payment**: id, reference (unique), idempotencyKey (unique), customerId, walletId, agentId (nullable), billerId, billAmount, fee, totalAmount, status, billerReference, failureReason, createdAt, updatedAt, version (optimistic lock).

**PaymentStatusHistory** (append-only): id, paymentId, fromStatus (null for first), toStatus, source, reason, createdAt.

Idempotency (US-11): look up by `idempotencyKey`; if found, `assertSameRequestAs(billerId, billAmount)` then return the original result; otherwise `DuplicateRequestConflictException` (409).

### Proposed Flyway DDL (hand to Member 3)
```sql
CREATE TABLE payments (
  id UUID PRIMARY KEY,
  reference VARCHAR(40) NOT NULL UNIQUE,
  idempotency_key VARCHAR(100) NOT NULL UNIQUE,
  customer_id UUID NOT NULL,
  wallet_id UUID NOT NULL,
  agent_id UUID,
  biller_id UUID NOT NULL,
  bill_amount NUMERIC(19,2) NOT NULL CHECK (bill_amount > 0),
  fee NUMERIC(19,2) NOT NULL CHECK (fee >= 0),
  total_amount NUMERIC(19,2) NOT NULL,
  status VARCHAR(20) NOT NULL,
  biller_reference VARCHAR(100),
  failure_reason VARCHAR(255),
  created_at TIMESTAMPTZ NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL,
  version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_payments_wallet_day ON payments (wallet_id, created_at);
CREATE INDEX idx_payments_status ON payments (status);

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
- `BillerAdapterRegistry` (Factory) selects the adapter by `BillerCode`.
- Timeout (10 s) and Unknown retries (1, 5, 15 min, Command pattern) are handled by Payment Processing, not by adapters. On network timeout an adapter returns `BillerResult.timeout()`.
- Async results go through `BillerCallbackHandler`; Payment Processing ignores duplicates and logs them.
- All amounts crossing this interface are EGP `BigDecimal` with 2 decimals. Unit conversion (e.g. piasters in ElectroCo v2) stays inside the adapter.

## 4. Biller contracts (what each adapter hides)

| | ElectroCo | AquaCo | TopUpNet |
|---|---|---|---|
| Protocol | REST/JSON | SOAP-style XML over HTTP | REST/JSON async + callback |
| Speed | < 1 s | 2-4 s | "accepted" now, result in minutes |
| Required fields | meter number | account number (confirm with instructors' contract) | phone number |
| `pay` returns | SUCCESS / FAILED | SUCCESS / FAILED | PENDING, then callback |
| Special rule | v2 (Phase 2): renamed fields, piasters, signed requests | Refuses amount above bill (AMOUNT_EXCEEDS_BILL) | Duplicate callback must be ignored |
| `queryStatus` | query by reference | query by reference | query by reference |

Exact endpoint paths, field names and error codes come from the instructors' contract; fill each into its adapter's mapping class (one place per biller, so ElectroCo v2 changes only that class).

### Biller result mapping
| BillerStatus | Payment effect |
|---|---|
| SUCCESS | SENT_TO_BILLER -> COMPLETED |
| FAILED | SENT_TO_BILLER -> FAILED -> REFUNDED, SMS with `FailureReason.message()` |
| PENDING | stay SENT_TO_BILLER, wait for callback |
| TIMEOUT | SENT_TO_BILLER -> UNKNOWN, hold stays, schedule re-queries |

## 5. DTOs
`InquiryRequest(biller, fields)`, `InquiryResult(found, amountDue, billerReference, reason, rawCode)`, `BillerPaymentRequest(paymentReference, biller, fields, amount)`, `BillerResult(status, billerReference, reason, rawCode)`. `FailureReason` enum is shared by all adapters.

## 6. Events (proposal for the meeting)
`PaymentCompleted`, `PaymentFailed`, `PaymentUnknown`, `PaymentRefunded`, each with `paymentId, reference, customerId, amount, reason, occurredAt`. Consumed by Notifications and Reconciliation via RabbitMQ.

## 7. Open points to agree with Members 1 and 3
1. `WalletService.hold` takes the total (bill + fee). Who triggers fee income and agent commission on `capture`: Wallet or Payment Processing?
2. `hold`, `capture` and `release` must be idempotent per `paymentId` (US-13).
3. Exceptions and API error format: `IllegalStateTransitionException` (409), `DuplicateRequestConflictException` (409), `UnsupportedBillerException` (400/404), `BillerTimeoutException` (handled internally -> UNKNOWN).
4. Package and entity names, Money type (`BigDecimal` scale 2 vs the existing Money class).

## 8. First three TDD tests (Sprint 0 deliverable)
1. `PaymentStatusTest.allowedTransitionsMatchTheBriefExactly`
2. `PaymentStatusTest.unknownIsNeverRefundedAutomatically`
3. `PaymentTest.happyPathWritesOneHistoryEntryPerTransition`
(All written in `src/test`; commit them failing first to show TDD evidence.)
