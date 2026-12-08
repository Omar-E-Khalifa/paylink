# ADR-0002 — Module communication: synchronous commands, asynchronous side effects

- **Status:** Proposed — pending team sign-off at the Sprint 0 review
- **Date:** 2026-12-08
- **Author:** Omar E. Khalifa
- **Deciders:** the whole team (sign-off), architecture lead owns the record
- **Related:** ADR-0001 (architecture style), ADR-0004 (event bus evolution), HC-02, HC-04, HC-05, NFR-05

## Context

Two flows in PayLink pull in opposite directions.

**Paying a bill must be synchronous where money is involved.** A payment may not be sent to a biller unless the wallet hold already succeeded, and the caller needs that answer immediately. HC-04 makes this concrete: two concurrent payments, the balance covers only one — exactly one must succeed, the other must be rejected, and the balance must never go negative.

**Everything else must not be able to break a payment.** If the SMS provider is down when a payment completes, the payment still completes; the message is retried and eventually marked undelivered (HC-05).

The brief also requires Notifications and Reconciliation to evolve onto a broker or event bus in Phase 2 (§3), so whatever we choose now has to leave room for that.

## Decision

Two lanes and one rule: **money moves synchronously, side effects are events.**

**Lane 1 — synchronous calls.** A module calls another module's `api` and waits for the result. Used where the caller cannot continue without the answer.

**Lane 2 — domain events.** The producing module publishes an event through an `EventPublisher` port; interested modules subscribe. Used where the producer must not care whether a consumer succeeds.

The `EventPublisher` port has an in-process implementation now and a broker-backed implementation in Sprint 3 (ADR-0004). Events are published **after commit**, not inside the transaction, so a rolled-back payment never emits "completed". Consumers are idempotent because a broker may deliver twice.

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

## Options considered

| Option | Pros | Cons |
|---|---|---|
| **A. Direct calls only** | Simplest; immediate consistency; easy to debug | Everything is temporally coupled; a slow or failing notifier can fail a payment (violates HC-05); no path to the required evolution |
| **B. Events only** | Fully decoupled; natural fit for the broker evolution | Commands that need an answer cannot be modelled; HC-04 becomes impossible to guarantee; eventual consistency on money |
| **C. Broker for everything** | Real async, retry, dead-lettering, replay | Operational weight for flows that must be synchronous anyway; every call becomes a correlation problem; much harder to explain at the discussion |
| **D. Hybrid — sync commands, async side effects** | Each flow gets the consistency it actually needs; leaves a clean seam for ADR-0004 | Two consistency models in one codebase; the team must know which flow is which; events are not durable until the outbox exists |

## Consequences

**Positive**

- Money correctness stays inside a single transaction; no saga, no compensation logic.
- Notification and reconciliation failures are isolated from the payment path, which is exactly what HC-05 grades.
- ADR-0004 replaces one implementation of `EventPublisher`; call sites do not change.

**Negative**

- Two mental models. The table above is the contract; a new flow must be added to it deliberately.
- In-process events are lost if the process dies between commit and handling. That gap is accepted until the transactional outbox lands in Sprint 3, and it is why notifications are retried rather than trusted.
- Event handlers must be idempotent from day one, because the broker will eventually deliver duplicates.

**Neutral**

- Spring's `@TransactionalEventListener(AFTER_COMMIT)` is the mechanism for "publish after commit". It is an implementation detail of the port, not part of this decision.

## Open points

- Which broker implements the port is ADR-0004 and is still open (O1: RabbitMQ vs Kafka).
