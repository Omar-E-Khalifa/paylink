# ADR-0003 — Data ownership: one database, one owner per table

- **Status:** Proposed — pending team sign-off at the Sprint 0 review
- **Date:** 2026-12-08
- **Revised:** 2026-12-09 — enforcement now names `entity` (ADR-0001's package shape), the map
  records which tables exist, and the migration sequence is stated with the decisions frozen
  in `V1`
- **Revised:** 2026-12-10 — the SYSTEM seed states the user and wallet ids separately, the
  in-flight index names its statuses instead of saying "non-terminal", and enforcement covers
  the three module-private packages
- **Author:** Omar E. Khalifa
- **Deciders:** the whole team (sign-off), architecture lead owns the record
- **Related:** ADR-0001 (architecture style), ADR-0002 (module communication), NFR-01, NFR-05

## Context

The system has 19 tables and eight modules, all sharing one PostgreSQL 16 database and one
Flyway migration chain; three of those tables exist today (`V1`). Money correctness (NFR-01)
and auditability (NFR-05) both depend on knowing **who is allowed to write a row**, not just
who reads it.

Without a rule, the default outcome is that any module reaches any table. That is the fastest
way to build in week one and the fastest way to break in week two: the ledger gets written from
the payment module, the balance gets updated from a controller, and no one can say which code
is responsible for a constraint.

## Decision

One database, one schema, and **exactly one owning module per table**.

- Only the owning module writes to its tables.
- Other modules read through the owner's `service` port — never through its `entity` package,
  never through a Spring Data repository, and never with raw SQL.
- Cross-module **foreign keys are allowed and deliberate**. Referential integrity is a
  correctness requirement; an FK is a constraint, not an access path.
- All DDL stays in the single `db/migration` chain. Each file carries a header comment naming
  the module(s) that own the tables it creates or alters, so ownership is readable from the
  history rather than inferred from a document.

### Ownership map

| Module | Tables | Exists |
|---|---|---|
| Accounts & Wallet | `users`, `wallets`, `ledger_entries` | `V1` |
| Payment Processing | `payments`, `payment_status_history`, `refunds` | — |
| Biller Catalog | `billers`, `biller_services` | — |
| Biller Integration | `processed_callbacks` | — |
| Fees & Commissions | `fee_rules`, `fee_promotions` | — |
| Notifications | `notifications` | — |
| Fraud Checks | `account_blocks` | — |
| Reconciliation | `reconciliation_runs`, `settlement_records`, `reconciliation_diffs` | — |
| Platform (cross-cutting) | `system_settings`, `audit_log`, `event_outbox` | — |

Notes on the map:

- There is **no `idempotency_keys` table**. The idempotency key lives on `payments` with
  `UNIQUE (customer_id, idempotency_key)`, because the payment row *is* the stored result of
  the original request. If the team later reverses that, the table joins Payment Processing's
  ownership — the map changes, the rule does not.
- There is **no `holds` table**. A hold is a `HOLD` row in `ledger_entries`, guarded by a
  partial unique index, so a second hold for the same payment cannot exist. The same mechanism
  gives **one in-flight payment per bill**: `ux_payments_one_inflight_bill` on
  `(biller_id, service_id, account_identifier)` where
  `status IN ('INITIATED','FUNDS_HELD','SENT_TO_BILLER','UNKNOWN')`. The list is explicit on
  purpose: `FAILED` is not final (it still goes to `REFUNDED`), so "non-terminal" would block a
  retry of the same bill after a failed payment even though the hold was released. Because
  `INITIATED` is in the list, creating the payment and holding its funds must be one
  transaction, or a row stuck at `INITIATED` blocks that bill. It lives on
  `payments` so that it excludes `customer_id` — the constraint is about the bill, not about
  who is paying it, and an agent must not be able to double-pay a bill a customer already
  started.
- **`payments.retry_of` is a self-referencing FK**, not a pointer to a separate attempt table.
  A retry after `UNKNOWN` resolves is a new payment row with its own idempotency key; `V1`
  allows at most one `HOLD` per payment id, so a payment id can never be re-held.
- `wallets` gains a **SYSTEM-owned row** for the platform's fee and commission income. `users`
  already admits `user_type = 'SYSTEM'`; `wallets` does not, so the check is re-created. `V2`
  seeds two different rows: the SYSTEM user `00000000-0000-0000-0000-000000000001`
  (= `WalletService.SYSTEM_ACTOR_ID`, so `created_by` can reference it) and its PayLink income
  wallet `00000000-0000-0000-0000-000000000002`. A wallet is a different row, so it carries a
  different id; the seed and the constant are reviewed together.
- `audit_log` and `event_outbox` are infrastructure: written through platform services, never
  by a feature module directly.

### Migration sequence

`V1` is applied and frozen: its contents cannot change, only be superseded. It also contains
two forward promises that constrain us — `ledger_entries.payment_id` "FK added in V2" and
`refund_id` "FK added in V3" — so the numbering below is not free.

| File | Owners | Content |
|---|---|---|
| `V1` | wallet | `users`, `wallets`, `ledger_entries`, the append-only trigger, the two per-payment unique indexes |
| `V2` | catalog, payment, wallet | `billers` and `biller_services`; `payments` and `payment_status_history`; `payments.retry_of` self-FK and the FKs `customer_id`/`agent_id` → `users`, `wallet_id` → `wallets`, `biller_id`/`service_id` → `billers`/`biller_services`; `ux_payments_one_inflight_bill`; `wallets` SYSTEM check + seed (user `…0001`, wallet `…0002`); `users.user_type` widened for `AUDITOR`; `ux_ledger_reference` narrowed from global to per-wallet for `TOP_UP`; the promised `ledger_entries.payment_id` FK |
| `V3` | payment, reconciliation | `refunds` and the promised `refund_id` FK; `reconciliation_diffs` |

A file that creates tables from more than one module is the exception the FK directions force
(`payments` cannot reference `billers` before it exists), and the header comment lists every
owner rather than pretending one module wrote it. Numbers are confirmed at merge, not reserved
in advance.

`ux_ledger_reference` is the one `V1` decision this plan reverses: it is globally unique today,
so two customers cannot both top up with `"topup-1"`. The replacement is
`UNIQUE (wallet_id, reference) WHERE entry_type = 'TOP_UP'`, which is what the idempotency
requirement actually means.

### Enforcement

1. **ArchUnit** — no class outside a module may depend on that module's `entity`,
   `repository` or `exception` packages. `ModuleBoundaryTest` (ADR-0001).
2. **Flyway** — one owning module per table, and the creating file names it.
3. **Review** — a pull request that writes another module's table is rejected, and the
   ownership map is updated in the same PR that adds a table.

## Options considered

| Option | Pros | Cons |
|---|---|---|
| **A. Shared tables, anyone reads or writes** | Fastest to write; joins are trivial; no coordination | No ownership; a change breaks unknown callers; the ledger can be written from anywhere, which makes NFR-05 unprovable; unmaintainable by December |
| **B. Shared database, one owner per table** ← **chosen** | Cheap; real write authority; one migration chain; cross-module FKs still work | Needs discipline and review; no cross-module SQL joins; the map must be maintained |
| **C. Schema per module** (`wallet.*`, `payment.*`, …) | Physical boundary; per-module grants are possible; ownership is visible in the DDL | 19 tables across 9 schemas; Flyway needs per-schema history or configuration; cross-schema FKs are awkward; more setup than the remaining schedule allows |
| **D. Database per module** | True isolation; independent evolution | Distributed transactions across money movements — directly contradicts NFR-01; operationally impossible for this team |

## Consequences

**Positive**

- Every table has one answer to "who writes this?", which is what NFR-05 and the individual
  discussion both probe.
- A module can be extracted later (ADR-0004) because its data is already conceptually its own.
- Migration history shows ownership: `V1` is the wallet module's, `V2` names its three owners
  in the first line of the file.

**Negative**

- No cross-module SQL joins. Reporting and reconciliation go through query ports owned by the
  data's module, which is more code than a `JOIN`.
- Cross-module FKs mean the modules are not independently deployable *today*. That is accepted:
  extraction would replace those FKs with identifiers and events.
- The ownership map is a document that can go stale; it is part of the definition of done for
  any PR that adds a table.
- A migration touching two modules couples their release order: `V2` cannot be split because
  `payments.biller_id` must reference a table created in the same file. The cost is that one
  reviewer must understand two modules' schema, not one.

**Neutral**

- Option C would be the right answer at a larger scale or with separate teams per module. At 19
  tables and three people, the isolation it buys is not worth the migration and FK friction.

## Open points

- `payments`' column list is agreed (meeting 2026-12-09) and is written into `V2`; the refund
  columns are not, and belong to `V3` alongside the reversal semantics.
- Whether `processed_callbacks` is needed at all depends on how the biller retries callbacks;
  if the answer is "the unique index on `payments` already de-duplicates", the table is dropped
  from the map rather than created unused.
