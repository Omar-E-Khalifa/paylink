# ADR-0003 — Data ownership: one database, one owner per table

- **Status:** Proposed — pending team sign-off at the Sprint 0 review
- **Date:** 2026-12-08
- **Author:** Omar E. Khalifa
- **Deciders:** the whole team (sign-off), architecture lead owns the record
- **Related:** ADR-0001 (architecture style), ADR-0002 (module communication), NFR-01, NFR-05

## Context

The system has 19 tables (18 today; `event_outbox` arrives in Sprint 3) and eight modules, all sharing one PostgreSQL 16 database and one Flyway migration chain. Money correctness (NFR-01) and auditability (NFR-05) both depend on knowing **who is allowed to write a row**, not just who reads it.

Without a rule, the default outcome is that any module reaches any table. That is the fastest way to build in week one and the fastest way to break in week two: the ledger gets written from the payment module, the balance gets updated from a controller, and no one can say which code is responsible for a constraint.

## Decision

One database, one schema, and **exactly one owning module per table**.

- Only the owning module writes to its tables.
- Other modules read through the owner's public `api` or a query port — never through its repository, and never with raw SQL.
- Cross-module **foreign keys are allowed and deliberate**. Referential integrity is a correctness requirement; an FK is a constraint, not an access path.
- All DDL stays in the single `db/migration` chain, one migration file per module (`V1`…`V9`), so ownership is visible in the history.

### Ownership map

| Module | Tables |
|---|---|
| Accounts & Wallet | `users`, `wallets`, `ledger_entries` |
| Payment Processing | `payments`, `payment_status_history`, `refunds` |
| Biller Catalog | `billers`, `biller_services` |
| Biller Integration | `processed_callbacks` |
| Fees & Commissions | `fee_rules`, `fee_promotions` |
| Notifications | `notifications` |
| Fraud Checks | `account_blocks` |
| Reconciliation | `reconciliation_runs`, `settlement_records`, `reconciliation_diffs` |
| Platform (cross-cutting) | `system_settings`, `audit_log`, `event_outbox` |

Notes on the map:

- There is **no `idempotency_keys` table**. The idempotency key lives on `payments` with `UNIQUE (customer_id, idempotency_key)`, because the payment row *is* the stored result of the original request. If the team later reverses that, the table joins Payment Processing's ownership — the map changes, the rule does not.
- There is **no `holds` table**. A hold is a `HOLD` row in `ledger_entries`, guarded by a partial unique index, so a second hold for the same payment cannot exist.
- `audit_log` and `event_outbox` are infrastructure: written through platform services, never by a feature module directly.

### Enforcement

1. **ArchUnit** — a module may not import another module's `internal.repository` package.
2. **Flyway** — one migration file per owning module; a table's owner is readable from the file that created it.
3. **Review** — a pull request that writes another module's table is rejected, and the ownership map is updated in the same PR that adds a table.

## Options considered

| Option | Pros | Cons |
|---|---|---|
| **A. Shared tables, anyone reads or writes** | Fastest to write; joins are trivial; no coordination | No ownership; a change breaks unknown callers; the ledger can be written from anywhere, which makes NFR-05 unprovable; unmaintainable by December |
| **B. Shared database, one owner per table** | Cheap; real write authority; one migration chain; cross-module FKs still work | Needs discipline and review; no cross-module SQL joins; the map must be maintained |
| **C. Schema per module** (`wallet.*`, `payment.*`, …) | Physical boundary; per-module grants are possible; ownership is visible in the DDL | 19 tables across 9 schemas; Flyway needs per-schema history or configuration; cross-schema FKs are awkward; more setup than the remaining schedule allows |
| **D. Database per module** | True isolation; independent evolution | Distributed transactions across money movements — directly contradicts NFR-01; operationally impossible for this team |

## Consequences

**Positive**

- Every table has one answer to "who writes this?", which is what NFR-05 and the individual discussion both probe.
- A module can be extracted later (ADR-0004) because its data is already conceptually its own.
- Migration history shows ownership: `V1` is the wallet module's, `V2` is payments', and so on.

**Negative**

- No cross-module SQL joins. Reporting and reconciliation go through query ports owned by the data's module, which is more code than a `JOIN`.
- Cross-module FKs mean the modules are not independently deployable *today*. That is accepted: extraction would replace those FKs with identifiers and events.
- The ownership map is a document that can go stale; it is part of the definition of done for any PR that adds a table.

**Neutral**

- Option C would be the right answer at a larger scale or with separate teams per module. At 19 tables and three people, the isolation it buys is not worth the migration and FK friction.

## Open points

- The exact split of `payments` columns is pending the review of M2's payment branch. Ownership is unaffected by that outcome.
