# Architecture Decision Records

One file per significant decision. Each record states the context, the decision, the options that were actually considered with their trade-offs, and the consequences we accept.

| ADR | Title | Status | Revised |
|---|---|---|---|
| [0001](0001-architecture-style.md) | Architecture style: modular monolith | Proposed | 2026-12-13 |
| [0002](0002-module-communication.md) | Module communication: sync commands, async side effects | Proposed | 2026-12-10 |
| [0003](0003-data-ownership.md) | Data ownership: one database, one owner per table | Proposed | 2026-12-13 |
| 0004 | Event bus evolution for Notifications and Reconciliation | Planned — Sprint 3 | — |

Statuses are `Proposed`, `Accepted`, `Rejected`, or `Superseded by ADR-NNNN`. The three above become `Accepted` at the Sprint 0 review.

The revision of 2026-12-09 replaced the `api`/`internal`/`domain` package split with the team's `<module>/{dto,entity,service}` layout and folded in the schema decisions taken at that meeting. The `api`/`internal` option is still recorded in ADR-0001's option table, with the reason it was not taken.

The revision of 2026-12-10 added `repository` and `exception` as module-internal packages, recorded the persistence port in `repository` rather than `service`, and corrected two statements in ADR-0003 that the Sprint 0 review found ambiguous: the SYSTEM user and wallet ids are now stated separately, and the in-flight index names its statuses instead of saying "non-terminal".

The revision of 2026-12-13 records what Sprint 1 actually built before the records are accepted: identity (`accounts`, owning `users`) is separate from money (`wallet`, owning `wallets`/`ledger_entries`); `controller`, `enums` and `strategy` join the module-private packages; `platform` is the home of `audit_log`; `biller_fields` is restored to the catalog because FR-7/US-07 require it; and the Flyway versions are reserved as `V2_1` … `V2_6` and `V3_1` instead of being confirmed at merge. The updated `ModuleBoundaryTest` lands with the Sprint 1 PR, not this documentation-only PR.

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
