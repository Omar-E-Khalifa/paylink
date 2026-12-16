# ADR-0003 — Data ownership: one database, one owner per table

- **Status:** Accepted — team sign-off on 2026-12-16 (effective for Phase 2)
- **Date:** 2026-12-08
- **Revised:** 2026-12-09 — enforcement now names `entity` (ADR-0001's package shape), the map
  records which tables exist, and the migration sequence is stated with the decisions frozen
  in `V1`
- **Revised:** 2026-12-10 — the SYSTEM seed states the user and wallet ids separately, the
  in-flight index names its statuses instead of saying "non-terminal", and enforcement covers
  the three module-private packages
- **Revised:** 2026-12-13 — identity and money are separate owners (`accounts` owns `users`,
  `wallet` owns `wallets` and `ledger_entries`); `biller_fields` is restored to the catalog
  map because FR-7/US-07 require it; the Flyway numbers are reserved as `V2_1` … `V2_6` and
  `V3_1` instead of being confirmed at merge
- **Revised:** 2026-12-16 — `V2_1` and `V2_4`-`V2_6` are merged on `main`, so the remaining
  migrations take `V2_7` (catalog + payment), `V2_8` (fraud), `V2_9` (notifications) and
  `V2_10` (reconciliation); `V2_2`/`V2_3` are retired; `reconciliation_diffs` is the
  canonical reconciliation discrepancy table
- **Author:** Omar E. Khalifa
- **Deciders:** the whole team (sign-off), architecture lead owns the record
- **Related:** ADR-0001 (architecture style), ADR-0002 (module communication), NFR-01, NFR-05

## Context

The system has 22 tables and ten module packages, all sharing one PostgreSQL 16 database and one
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

| Module | Tables | Migration |
|---|---|---|
| Accounts | `users` | `V1`, `V2_1` |
| Wallet | `wallets`, `ledger_entries` | `V1`, `V2_1` |
| Payment Processing | `payments`, `payment_status_history`, `refunds` | `V2_7`, `V3_1` |
| Biller Catalog | `billers`, `biller_services`, `biller_fields` | `V2_7` |
| Biller Integration | `processed_callbacks` | `V2_7` if needed |
| Fees & Commissions | `fee_rules`, `fee_promotions`, `fee_rule_changes`, `limit_rules`, `limit_rule_changes` | `V2_4`, `V2_5` |
| Notifications | `notifications` | `V2_9` |
| Fraud Checks | `account_blocks` | `V2_8` |
| Reconciliation | `reconciliation_runs`, `settlement_records`, `reconciliation_diffs` | `V2_10` |
| Platform (cross-cutting) | `system_settings`, `audit_log`, `event_outbox` | `V2_6` for `audit_log` |

The brief's "Accounts & Wallet" is two owners because identity and money are two different
write authorities: `accounts` writes `users`, `wallet` writes `wallets` and `ledger_entries`.
The dependency is one-way (`accounts` → `wallet`); the wallet never reads `users`, so the two
packages cannot form a cycle (ADR-0001).

Notes on the map:

- There is **no `idempotency_keys` table**. The idempotency key lives on `payments` with
  `UNIQUE (customer_id, idempotency_key)`, because the payment row *is* the stored result of
  the original request. If the team later reverses that, the table joins Payment Processing's
  ownership — the map changes, the rule does not.
- There is **no `agent_commissions` table**. A commission is two ledger entries written on
  capture: `COMMISSION_PAYOUT` on the PayLink wallet and `COMMISSION_CREDIT` on the agent
  wallet, both linked to the payment (rule L8). A separate table would be a second source of
  truth for money that the ledger already records.
- `biller_fields` is **not dropped**. FR-7 and US-07/US-08 require every biller service to
  publish its required input fields (meter number for ElectroCo, phone number for TopUpNet) and
  their validation. The Sprint 0 map omitted the table; this revision restores it. The field
  rows belong to `biller_services` and are written only by Biller Catalog.
- `audit_log` is append-only, like the ledger: a trigger rejects `UPDATE` and `DELETE`, so
  US-26's "audit records cannot be edited or deleted" is enforced by the database.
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
| `V2_1` | accounts, wallet | `users.password_hash`; `AUDITOR` added to the user type; SYSTEM user `…0001` and PayLink income wallet `…0002`; `ux_ledger_reference` narrowed from global to `UNIQUE (wallet_id, reference) WHERE entry_type = 'TOP_UP'`; the composite FK `(user_id, user_type) → users (id, user_type)` |
| `V2_7` | catalog, payment | `billers`, `biller_services`, `biller_fields` (fields belong to a service) and the seed of ElectroCo, AquaCo and TopUpNet; `payments`, `payment_status_history` (append-only); `payments.retry_of` self-FK; FKs `customer_id`/`agent_id` → `users`, `wallet_id` → `wallets`, `biller_id` → `billers`, and `(service_id, biller_id)` → `biller_services` so a service is only paid with its own biller; `ux_payments_one_inflight_bill`. Not here: the `ledger_entries.payment_id` FK (see `V2_11`) and `processed_callbacks` (duplicate callbacks are dropped by the payment's final state, so the table is not needed) |
| `V2_4` | fees | `fee_rules`, `fee_promotions` and the brief's five seeded services |
| `V2_5` | fees, accounts | `fee_rule_changes`, `limit_rules`, `limit_rule_changes` and the seeded daily limits (Basic 5,000 / Verified 30,000) |
| `V2_6` | platform | `audit_log` with its append-only trigger |
| `V2_8` | fraud | `account_blocks` and the fraud-check state the daily/velocity rules need |
| `V2_9` | notifications | `notifications` with delivery status, attempts and the next retry instant |
| `V2_10` | reconciliation | `reconciliation_runs`, `settlement_records`, `reconciliation_diffs` |
| `V2_11` | wallet, payment | the `ledger_entries.payment_id` FK promised by `V1`, once the wallet's tests hold against real `payments` rows instead of random ids (moved out of `V2_7` on 2026-12-16 so those tests keep passing) |
| `V3_1` | payment | `refunds` and the promised `refund_id` FK |

A file that creates tables from more than one module is the exception the FK directions force
(`payments` cannot reference `billers` before it exists), and the header comment lists every
owner rather than pretending one module wrote it. **Versions are reserved in the table above.**
A PR that needs a new migration appends a row in the same PR and takes the next free version;
an applied file is never edited. This replaces the Sprint 0 rule "numbers are confirmed at
merge": with three people writing in parallel, merge-day renumbering is the conflict we are
trying to prevent. Reserving numbers does not change Flyway's rule: it applies the chain in
order and refuses a version lower than the highest already applied. Step 0 merged
`feature/sprint1-accounts-wallet` (which already carries `V2_1`, `V2_4`, `V2_5` and `V2_6`)
before the remaining branches, so `V2_2`/`V2_3` stay retired and never appear, and the next
files are `V2_7`-`V2_10`. Each remaining file has one owning module (except `V2_7`, where the
payments FK to `billers`/`biller_services` forces catalog and payment into the same file).

`ux_ledger_reference` is the one `V1` decision this plan reverses: it is globally unique today,
so two customers cannot both top up with `"topup-1"`. The replacement is
`UNIQUE (wallet_id, reference) WHERE entry_type = 'TOP_UP'`, which is what the idempotency
requirement actually means.

### Enforcement

1. **ArchUnit** — no class outside a module may depend on that module's `entity`,
   `repository`, `exception`, `enums`, `strategy` or `controller` packages.
   `ModuleBoundaryTest` (ADR-0001; the Sprint 1 PR adds `accounts`, the extra private packages
   and `platform`).
2. **Flyway** — one owning module per table, the creating file names it, and the version is
   reserved in the table above before the file is written.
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
- Migration history shows ownership: `V1` is the wallet module's, and each `V2_x` file names
  its owner in the first line. The `V2` series is versioned per owner instead of one file, so
  the catalog, payment, wallet, fees and platform work can land independently.

**Negative**

- No cross-module SQL joins. Reporting and reconciliation go through query ports owned by the
  data's module, which is more code than a `JOIN`.
- Cross-module FKs mean the modules are not independently deployable *today*. That is accepted:
  extraction would replace those FKs with identifiers and events.
- The ownership map is a document that can go stale; it is part of the definition of done for
  any PR that adds a table.
- A migration touching two modules still couples their release order: `V2_7` creates the
  catalog tables before `payments` because `payments.biller_id` references `billers`, and
  `V2_1` must exist before any later file references `users`/`wallets`. The cost is a fixed
  merge order, paid once, instead of a merge-day renumbering conflict.

**Neutral**

- Option C would be the right answer at a larger scale or with separate teams per module. At 19
  tables and three people, the isolation it buys is not worth the migration and FK friction.

## Open points

- `payments`' column list is agreed (meeting 2026-12-09) and is written into `V2_7`; the refund
  columns are not, and belong to `V3_1` alongside the reversal semantics.
- Whether `processed_callbacks` is needed at all depends on how the biller retries callbacks;
  if the answer is "the unique index on `payments` already de-duplicates", the table is dropped
  from the map rather than created unused.
- `audit_log` is written through a platform `AuditService`, never by a feature module's
  repository. The platform module must not depend on any feature module; its API takes ids,
  action names and JSON details, not `User`/`Payment` entities.
