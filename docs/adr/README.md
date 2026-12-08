# Architecture Decision Records

One file per significant decision. Each record states the context, the decision, the options that were actually considered with their trade-offs, and the consequences we accept.

| ADR | Title | Status |
|---|---|---|
| [0001](0001-architecture-style.md) | Architecture style: modular monolith | Proposed |
| [0002](0002-module-communication.md) | Module communication: sync commands, async side effects | Proposed |
| [0003](0003-data-ownership.md) | Data ownership: one database, one owner per table | Proposed |
| 0004 | Event bus evolution for Notifications and Reconciliation | Planned — Sprint 3 |

Statuses are `Proposed`, `Accepted`, `Rejected`, or `Superseded by ADR-NNNN`. The three above become `Accepted` at the Sprint 0 review.

## Format

- **Status**, **Date**, **Author**, **Deciders**, **Related** — a header block.
- **Context** — the forces at play, including the constraint that actually decided it.
- **Decision** — what we will do, stated in the present tense.
- **Options considered** — at least two, with pros and cons. An option without a downside was not considered seriously.
- **Consequences** — positive, negative and neutral. The negative section is the honest one.
- **Open points** — what is still undecided and which ADR or meeting resolves it.

## Changing a decision

Do not rewrite an accepted ADR to say something different. Write a new one and mark the old one `Superseded by ADR-NNNN`. A *Proposed* ADR may still be edited while it is being agreed.

## Scope

These records cover architecture, not features. Which pattern solves which problem belongs in the pattern catalogue; what the system must do belongs in `docs/Requirements.md`.
