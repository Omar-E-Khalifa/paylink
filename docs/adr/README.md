# Architecture Decision Records

One file per significant decision. Each record states the context, the decision, the options that were actually considered with their trade-offs, and the consequences we accept.

| ADR | Title | Status | Revised |
|---|---|---|---|
| [0001](0001-architecture-style.md) | Architecture style: modular monolith | Accepted | 2026-12-16 |
| [0002](0002-module-communication.md) | Module communication: sync commands, async side effects | Accepted | 2026-12-16 |
| [0003](0003-data-ownership.md) | Data ownership: one database, one owner per table | Accepted | 2026-12-16 |
| [0004](0004-event-bus-rabbitmq.md) | Event bus evolution for Notifications and Reconciliation: RabbitMQ | Accepted | 2026-12-17 |

Statuses are `Proposed`, `Accepted`, `Rejected`, or `Superseded by ADR-NNNN`. ADR-0001 to ADR-0003 were accepted at the Phase 2 Step 0 sync on 2026-12-16.

The revision of 2026-12-09 replaced the `api`/`internal`/`domain` package split with the team's `<module>/{dto,entity,service}` layout and folded in the schema decisions taken at that meeting. The `api`/`internal` option is still recorded in ADR-0001's option table, with the reason it was not taken.

The revision of 2026-12-10 added `repository` and `exception` as module-internal packages, recorded the persistence port in `repository` rather than `service`, and corrected two statements in ADR-0003 that the Sprint 0 review found ambiguous: the SYSTEM user and wallet ids are now stated separately, and the in-flight index names its statuses instead of saying "non-terminal".

The revision of 2026-12-13 records what Sprint 1 actually built before the records are accepted: identity (`accounts`, owning `users`) is separate from money (`wallet`, owning `wallets`/`ledger_entries`); `controller`, `enums` and `strategy` join the module-private packages; `platform` is the home of `audit_log`; `biller_fields` is restored to the catalog because FR-7/US-07 require it; and the Flyway versions are reserved as `V2_1` … `V2_6` and `V3_1` instead of being confirmed at merge. The updated `ModuleBoundaryTest` lands with the Sprint 1 PR, not this documentation-only PR.

On 2026-12-16 the team accepted ADR-0001 to ADR-0003: the shared kernel at `com.uni.paylink` gains `FraudCheckService` (`Command`/`Decision` records), `EventPublisher`, `PaymentEvent`, `PaymentCompletedEvent` and `PaymentFailedEvent`, all free of module imports; and with `V2_1` and `V2_4`-`V2_6` already merged on `main`, the remaining migrations are fixed as `V2_7` (catalog + payment), `V2_8` (fraud), `V2_9` (notifications) and `V2_10` (reconciliation), with `V2_2`/`V2_3` retired and `reconciliation_diffs` as the reconciliation discrepancy table.

On 2026-12-17 ADR-0004 chose RabbitMQ as the message broker for payment events, activated by the `rabbit` profile in Docker Compose while the default profile keeps in-process delivery with broker-error fallback.

## Format

- **Status**, **Date**, **Author**, **Deciders**, **Related** — a header block. A **Revised**
  line is added when a *Proposed* record changes before acceptance, with the reason.
- **Context** — the forces at play, including the constraint that actually decided it.
- **Decision** — what we will do, stated in the present tense.
- **Options considered** — at least two, with pros and cons. An option without a downside was not considered seriously. The chosen option is marked, not left implicit.
- **Consequences** — positive, negative and neutral. The negative section is the honest one: it names what we gave up, and the "revisit if" condition that would reopen the decision.
- **Open points** — what is still undecided and which ADR or meeting resolves it.

An ADR that lists only advantages reads like it was written after the fact. The value of the
record is the cost it admits.

## Changing a decision

Do not rewrite an accepted ADR to say something different. Write a new one and mark the old one `Superseded by ADR-NNNN`. A *Proposed* ADR may still be edited while it is being agreed — which is what happened on 2026-12-09, when the package shape changed before the Sprint 0 sign-off and 0001–0003 were edited in place rather than superseded.

## Scope

These records cover architecture, not features. Which pattern solves which problem belongs in the pattern catalogue; what the system must do belongs in `docs/Requirements.md`.
