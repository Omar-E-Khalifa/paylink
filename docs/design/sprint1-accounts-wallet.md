# Sprint 1 — Accounts, Wallet and Fees (Member 1)

Scope: the three modules Member 1 owns in Sprint 1, implemented on branch
`feature/sprint1-accounts-wallet`. This note records the decisions that the code and the migrations
follow; the rules themselves stay in `ledger-rules.md` and `wallet-domain-design.md`.

## Modules and packages

```
accounts/   controller, dto, entity, enums, repository, service
wallet/     controller, dto, entity, repository, service
fees/       controller, dto, entity, repository, service, strategy
platform/   audit (controller, dto, entity, repository, service)
```

`UserType` (CUSTOMER, AGENT, SUPPORT, ADMIN, AUDITOR, SYSTEM) moved to the shared kernel
(`com.uni.paylink`) next to `Money`: accounts stores it, wallet copies it into `wallets`, and the
future security module turns it into an authority. It is the only way to keep the wallet from
depending on accounts, which would be a module cycle.

`controller`, `enums` and `strategy` are additions to the ADR-0001 package shape; ADR-0001 was
revised on 2026-12-13. `platform` is the tenth module and owns the cross-cutting `audit_log`
(ADR-0003). `entity`, `repository`, `exception`, `enums`, `strategy` and `controller` are
module-private; `dto` and `service` are the published surface. `ModuleBoundaryTest` includes
`accounts`, `platform` and the extra private packages.

The shared kernel at `com.uni.paylink` holds `Money`, `UserType`, `FraudCheckService`
(`Command`/`Decision`), `EventPublisher`, `PaymentEvent`, `PaymentCompletedEvent` and
`PaymentFailedEvent`. These contracts import no module package, so the ArchUnit cycle check
stays green while `payment`, `fraud` and `notification` can be built in parallel.

## Accounts

- Registration (US-01) creates the `users` row and the wallet in **one transaction**. The wallet
  gets the user type from the caller, so it never reads `users`; the composite foreign key
  `(user_id, user_type) -> users (id, user_type)` rejects a wrong value.
- `verification_level` is **BASIC at registration** because V1 requires every customer to have a
  level. `POST /api/admin/accounts/{userId}/verify` is the upgrade to VERIFIED, not the first
  verification; an ADMIN or SUPPORT performs it and the decision is audited (US-26).
- Passwords are BCrypt hashes only (`password_hash`, added by V2.1). A wrong password and a blocked
  account return the same `InvalidCredentialsException`, so accounts cannot be enumerated.
- Name, phone and email are required (US-01), and a rejected body answers **400 with the list of
  fields** (`ValidationError`) before anything is created. The phone is normalised and unique.
- Role management is **who exists with which role**. `users.user_type` is immutable: it is part of
  the wallet foreign key, and the brief has no promote/demote operation.
  `POST /api/admin/accounts` creates agents and staff; `GET /api/admin/accounts` lists them. Both
  require the ADMIN role; `POST /api/admin/accounts/{userId}/verify` is the one decision SUPPORT
  shares with ADMIN.
- Login currently returns the account view. The JWT filter and validation are merged with the
  security owner's Sprint 1 work; issuing a token from `POST /api/auth/login` is the remaining
  security piece. Controllers already take the user id from the `AuthenticatedUser` principal,
  which the filter builds from the token subject.

## Wallet

- `WalletService.createWallet` now takes `(userId, userType)`. The signature change is what removes
  the accounts dependency described above.
- Every operation locks the wallet row (`SELECT ... FOR UPDATE`) and computes the new balances in
  the application from `LedgerEntryType.availableDelta / heldDelta`, then writes one immutable row
  with `available_after` and `held_after`. The current balance is the newest row; the CHECK
  constraints make a negative balance impossible even if the application has a bug.
- Capture locks up to three wallets (customer, income, agent) in sorted id order, so two captures
  cannot deadlock. Idempotency is checked after the lock: a second capture is a no-op.
- Zero amounts are not written: the ledger requires `amount > 0`, so a zero fee or zero commission
  simply produces no fee entry (a promoted payment books only CAPTURE).
- `hold`, `capture` and `release` are idempotent per payment id, and `topUp` per
  `(wallet_id, reference)` (the partial unique index from V2.1 backs the application check).
- **Agent cash top-up** (US-04): `topUpAsAgent(customerUserId, ...)` credits only a CUSTOMER wallet
  and records the agent in `created_by`. The agent never sends a wallet id, so one customer's ledger
  cannot be confused with another's.
- Transaction history returns amount, date, type and **status** (US-03); every ledger row is
  `POSTED`, because the ledger is append-only and an existing row has already been applied.

## Fees and commissions

- `fee_rules` holds one row per service with its strategy (`FIXED`, `PERCENTAGE`, `TIERED`) and
  that strategy's parameters; `fee_promotions` holds campaign windows. The brief's table is seeded
  by V2.4: electricity 2.50, water 2.50, mobile 1.5% with a 1.00 minimum, internet 2.00 up to
  200.00 and 4.00 above.
- Strategy pattern: `FixedFeeStrategy`, `PercentageFeeStrategy`, `TieredFeeStrategy`, and
  `PromotionFeeStrategy` as a decorator that overrides the base fee while a window is open. A new
  pricing model is a class plus a strategy value, not a branch in the service.
- Agent commission is 40% of the fee, configured as `paylink.fees.commission-rate`. The wallet
  books it on capture (`COMMISSION_PAYOUT` and `COMMISSION_CREDIT`), so no money is created (L8).
- Fee lookup is by **service code**, not by biller id, so fees do not depend on the catalog
  module. Biller Catalog seeds the same codes.
- **Admin configuration (US-21)**: `GET/POST/PUT /admin/fees` and `GET /admin/fees/{code}/changes`
  change a fee and list its history. `PUT /admin/limits/{level}` changes a daily limit. Every write
  saves a row in `fee_rule_changes` / `limit_rule_changes` with the author and the before/after
  values, so no rule moves silently. A mixed or negative shape is rejected before the database
  CHECK, and the change applies to the next quote, i.e. to new payments.
- `LimitService.dailyLimit(level)` is the published read for Payment Processing: 5,000.00 for BASIC
  and 30,000.00 for VERIFIED, both changeable without a deployment (US-05).

## Migrations

Numbering follows the V2 series agreed after the V1 forward promises:

| File | Owner | Content |
|---|---|---|
| `V2_1__accounts_wallet.sql` | Member 1 | password hash, AUDITOR, SYSTEM wallet, per-wallet top-up reference |
| `V2_4__fees.sql` | Member 1 | fee_rules, fee_promotions and their seed rows |
| `V2_5__fee_and_limit_changes.sql` | Member 1 | fee/limit audit tables and the seeded daily limits |
| `V2_6__audit_log.sql` | Member 3 | append-only `audit_log` and its trigger (US-26) |
| `V2_7` | Member 2 | `billers`, `biller_services`, `biller_fields`, `payments`, `payment_status_history`, ledger payment FK, `retry_of` |
| `V2_8` | Member 1 | Fraud: `account_blocks` and fraud-check state |
| `V2_9` | Member 3 | Notifications: `notifications` with delivery status and retries |
| `V2_10` | Member 1 | Reconciliation: `reconciliation_runs`, `settlement_records`, `reconciliation_diffs` |

V1 stays untouched; every correction is an ALTER in V2.1. These files (`V2_1`, `V2_4`-`V2_6`)
are already merged on `main`; Flyway applies `V2_7`-`V2_10` next in order, so `V2_2`/`V2_3`
are retired and never reused.

## Tests

The Sprint 1 tests run against a **real PostgreSQL** started by the test JVM
(`io.zonky.test:embedded-postgres`), so Flyway, the append-only trigger and the CHECK constraints
are exercised locally as in CI. `DatabaseTest` is the shared base.

| Requirement | Test |
|---|---|
| Registration creates wallet | `AccountServiceTest.registrationCreatesTheWalletInTheSameTransaction` |
| Top-up creates ledger entry | `WalletServiceImplTest.topUpWritesALedgerEntryAndRaisesTheAvailableBalance` |
| Hold reduces available | `holdMovesTheAmountFromAvailableToHeld` |
| Release restores available | `releaseReturnsTheWholeHoldToAvailableOnceOnly` |
| Capture finalises the hold | `captureFinalisesTheHoldAndBooksTheFeeSettlement` |
| Available cannot go negative | `twoConcurrentHoldsCannotOverdrawTheWallet` and `holdAboveTheAvailableBalanceIsRejectedAndNothingChanges` |
| Fixed fee | `FeeStrategyTest` and `FeeServiceTest.electricityAndWaterAreFixedFees` |
| Percentage fee | `FeeServiceTest.mobileIsOnePointFivePercentWithAMinimumOfOnePound` |
| Promotion fee | `FeeServiceTest.anOpenPromotionWindowMakesTheServiceFree` |
| Agent commission | `FeeServiceTest.mobileIsOnePointFivePercentWithAMinimumOfOnePound` and the capture test |
| Required fields and phone (US-01) | `RegisterRequestTest` |
| Status in history (US-03) | `WalletServiceImplTest.topUpWritesALedgerEntryAndRaisesTheAvailableBalance` |
| Agent cash top-up (US-04) | `WalletServiceImplTest.anAgentCashTopUpCreditsTheCustomerAndNotTheAgent` |
| Admin changes a fee and it is recorded (US-21) | `FeeAdminServiceTest` |
| Admin changes a limit and it is recorded (US-21) | `LimitServiceTest` |
| Admin actions are audited (US-26) | `AuditServiceTest.creatingAnIdentityIsAuditedInTheSameTransaction` |
| Verification is an audited admin decision (US-05, US-26) | `HttpApiTest.supportAndAdminApproveVerificationAndTheDecisionIsAudited` |
| Role rules on the HTTP edge | `HttpApiTest.onlyAnAdminCreatesIdentityAccounts` and `HttpApiTest.auditIsReadableByAuditorAndAdminOnly` |
| Top-up idempotency from the client reference | `HttpApiTest.aTopUpNeedsAClientReferenceAndTheSameReferenceCreditsOnce` |
| Settlement guards | `WalletServiceImplTest.captureRejectsAFeeAboveTheHeldAmount` and `captureRejectsACommissionToANonAgentWallet` |
| Only money roles get a wallet | `WalletServiceImplTest.createWalletRejectsARoleWithoutAMoneyAccount` |
| The audit trail cannot be edited or deleted (US-26) | `AuditLogAppendOnlyTest` |

## Open items for the team

1. JWT issuing (security owner): the filter and validation are merged, but `POST /api/auth/login`
   must still return a signed token. `CurrentUser` now reads the `AuthenticatedUser` principal from
   that filter, and the ADMIN/AGENT/SUPPORT matchers rely on the role claim.
2. `V2_7` must add `ledger_entries.payment_id` as a foreign key. Wallet tests then need a payment
   fixture, because a hold may not reference a missing payment.
3. Payment Processing should call `LimitService.dailyLimit(level)` (Basic 5,000 / Verified 30,000)
   when it enforces the daily limit, and `FeeService.quote` when it quotes a bill.
