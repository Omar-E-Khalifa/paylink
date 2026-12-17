# ADR-0002 — Module communication: synchronous commands, asynchronous side effects

- **Status:** Accepted — team sign-off on 2026-12-16 (effective for Phase 2)
- **Date:** 2026-12-08
- **Revised:** 2026-12-09 — "another module's `api`" becomes its `service` and `dto`, and the
  direction rules now include the ban on importing another module's `entity` (ADR-0001)
- **Revised:** 2026-12-16 — `EventPublisher`, `PaymentEvent`, `PaymentCompletedEvent` and
  `PaymentFailedEvent` are created at `com.uni.paylink`; `FraudCheckService` joins the same
  shared kernel as the synchronous payment→fraud port
- **Author:** Omar E. Khalifa
- **Deciders:** the whole team (sign-off), architecture lead owns the record
- **Related:** ADR-0001 (architecture style), ADR-0003 (data ownership), ADR-0004 (event bus
  evolution), HC-02, HC-04, HC-05, NFR-05

## Context

Two flows in PayLink pull in opposite directions.

**Paying a bill must be synchronous where money is involved.** A payment may not be sent to a
biller unless the wallet hold already succeeded, and the caller needs that answer immediately.
HC-04 makes this concrete: two concurrent payments, the balance covers only one — exactly one
must succeed, the other must be rejected, and the balance must never go negative.

**Everything else must not be able to break a payment.** If the SMS provider is down when a
payment completes, the payment still completes; the message is retried and eventually marked
undelivered (HC-05).

The brief also requires Notifications and Reconciliation to evolve onto a broker or event bus
in Phase 2 (§3), so whatever we choose now has to leave room for that.

## Decision

Two lanes and one rule: **money moves synchronously, side effects are events.**

**Lane 1 — synchronous calls.** A module calls another module's `service` and waits for the
result, passing or receiving that module's `dto`. Used where the caller cannot continue without
the answer.

**Lane 2 — domain events.** The producing module publishes an event through an
`EventPublisher` port; interested modules subscribe. Used where the producer must not care
whether a consumer succeeds.

The `EventPublisher` port is implemented in-process until ADR-0004 replaces that implementation
with a broker-backed one in Sprint 3. Events are published **after commit**, not inside the
transaction, so a rolled-back payment never emits "completed". Consumers are idempotent because
a broker may deliver twice.

### The dependency direction, stated once

A module may import another module's `service` and `dto`. It may never import another module's
`entity`, `repository` or `exception` (ADR-0001). Two consequences are decided here because
they are communication decisions, not layout decisions:

1. **`Payment` does not import `integration` types.** `Payment` exposes `fail(code, message)`
   and takes plain strings; the Payment Processing service maps a biller's `FailureReason`
   into those strings. If the aggregate held the biller's enum, the edge would be
   `payment → integration` in one method and `integration → payment` in the next, and the
   cycle rule would fail the build. The enum stays where it is produced.
2. **The `EventPublisher` port and event types shared by more than one publisher live in the
   shared kernel** at `com.uni.paylink`, not inside Notifications. If the port lived in
   `notification/service`, every producer would depend on Notifications while Notifications
   depends on the producers' `dto` — a cycle on day one, from a design that looks obviously
   right.

### Which lane each flow uses

| Flow | Lane | Reason |
|---|---|---|
| Fraud checks (daily limit, velocity, blocked account) | sync | a failed rule rejects the payment before any money moves (FR-18, FR-19) |
| Fee calculation | sync | the total must be known before the hold (FR-16, FR-17) |
| Wallet hold | sync | HC-04: the hold must fail the payment immediately |
| Biller `pay` call | sync, bounded by the 10 s timeout | the timeout is what produces `Unknown` (HC-02, FR-13) |
| Ledger capture / release | sync | part of the payment's own transaction (MONEY-04) |
| Audit record | sync | NFR-05: 100% of money movements, in the same transaction |
| Notification send | event | HC-05: an SMS failure must never fail a payment |
| `Unknown` re-query | scheduled command | retry after 1, 5 and 15 minutes (FR-13) |
| Reconciliation | scheduled job | nightly comparison and difference report (FR-26, FR-28) |

### Module edges this decision produces

Each arrow is the only direction an import may take, which is what keeps the graph acyclic:

| Caller | Callee | What crosses |
|---|---|---|
| `payment` | `wallet` | hold, capture, release — synchronous, in the payment's transaction |
| `payment` | `fees` | fee calculation, before the hold |
| `payment` | `fraud` | allow/deny, before any money moves |
| `payment` | `integration` | adapter lookup and the biller call; the result comes back as `integration/dto` |
| `payment` | `catalog` | read-only lookup of a service's biller, amount range and input fields through `BillerCatalog` (added 2026-12-16 with the payment service; ADR-0003 already routes reads through the owner's `service`) |
| `notification` | whichever module published the event | the event's `dto` — the publisher never imports the listener |
| `reconciliation` | `payment`, `integration` | query ports; reconciliation reads, it does not write other modules' tables |

## Options considered

| Option | Pros | Cons |
|---|---|---|
| **A. Direct calls only** | Simplest; immediate consistency; easy to debug | Everything is temporally coupled; a slow or failing notifier can fail a payment (violates HC-05); no path to the required evolution |
| **B. Events only** | Fully decoupled; natural fit for the broker evolution | Commands that need an answer cannot be modelled; HC-04 becomes impossible to guarantee; eventual consistency on money |
| **C. Broker for everything** | Real async, retry, dead-lettering, replay | Operational weight for flows that must be synchronous anyway; every call becomes a correlation problem; much harder to explain at the discussion |
| **D. Hybrid — sync commands, async side effects** ← **chosen** | Each flow gets the consistency it actually needs; leaves a clean seam for ADR-0004 | Two consistency models in one codebase; the team must know which flow is which; events are not durable until the outbox exists |

## Consequences

**Positive**

- Money correctness stays inside a single transaction; no saga, no compensation logic.
- Notification and reconciliation failures are isolated from the payment path, which is
  exactly what HC-05 grades.
- ADR-0004 replaces one implementation of `EventPublisher`; call sites do not change.

**Negative**

- Two mental models. The table above is the contract; a new flow must be added to it
  deliberately.
- In-process events are lost if the process dies between commit and handling. That gap is
  accepted until the transactional outbox lands in Sprint 3, and it is why notifications are
  retried rather than trusted.
- Event handlers must be idempotent from day one, because the broker will eventually deliver
  duplicates.
- Every event that crosses a module boundary pins an edge in the table above. A new event is a
  dependency decision, not just a class.

**Neutral**

- Spring's `@TransactionalEventListener(AFTER_COMMIT)` is the mechanism for "publish after
  commit". It is an implementation detail of the port, not part of this decision.

## Open points

- Which broker implements the port is ADR-0004 and is still open (O1: RabbitMQ vs Kafka).
- Decided on 2026-12-16 when the first events were written: the shared event types live
  individually in `com.uni.paylink` (not in a `com.uni.paylink.event` sub-package), next to
  `EventPublisher` and `FraudCheckService`. The rule above — shared events are not owned by
  a consuming module — is what matters.
