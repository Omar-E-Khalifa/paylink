# Ledger Rules (Sprint 0, Member 1)

These rules are the contract between the wallet module and everyone else. A test should exist for each rule (see section 6).

## 1. Basic rules

- **L1** Every change of money is one new `ledger_entries` row. There is no `setBalance` and no balance column to update.
- **L2** Ledger rows are never updated or deleted. A mistake is corrected by a new compensating entry (US-26, A-16).
- **L3** `amount` is always positive. The entry type gives the direction (table in the domain design).
- **L4** Balances are computed from the ledger: `available = SUM(availableDelta)`, `held = SUM(heldDelta)`.
- **L5** Every entry has `reason` (why), `created_at` (when) and `created_by` (who; the `actorId` passed to the service, SYSTEM for automatic work). Payment-related entries also have `payment_id`; refund-related ones have `refund_id`.
- **L6** `available >= 0` and `held >= 0` after every entry, always.
- **L7** The ledger entry and the audit record are written in the same transaction as the payment state change they belong to.
- **L8** No money is created or destroyed inside PayLink. For every business operation, the changes of all wallets add up to what really entered or left the system. Example: capturing a 352.50 payment removes 352.50 from the customer, 350.00 leaves for the biller, and the wallets gain exactly the 2.50 fee (FEE_INCOME +2.50, COMMISSION_PAYOUT -1.00, COMMISSION_CREDIT +1.00).

## 2. Operations

| Operation | Preconditions | Entry | After |
|---|---|---|---|
| topUp(amount, reference) | amount > 0, reference not used before in this wallet | TOP_UP | available += amount |
| hold(payment, amount) | amount > 0, available >= amount, no hold yet for this payment | HOLD | available -= amount, held += amount |
| capture(payment, settlement) | hold exists, not released, not captured; `0 <= commission <= fee`; `agentId` present when the commission is > 0 | CAPTURE (amount of the hold), FEE_INCOME(+fee) and COMMISSION_PAYOUT(-commission) on the SYSTEM wallet, COMMISSION_CREDIT(+commission) on the agent wallet | held -= amount; SYSTEM wallet += fee - commission; agent wallet += commission |
| release(payment) | hold exists, not captured, not released | RELEASE (amount of the hold) | available += amount, held -= amount |

Failed top-up (US-04): no entry is written, balance unchanged.

## 3. Idempotency per payment

A payment has at most one HOLD, and then at most one of CAPTURE or RELEASE.

| Call | State of the payment's hold | Result |
|---|---|---|
| hold, same wallet and amount | already held | no-op (no new entry, no error) |
| hold, other wallet or amount | already held | `InvalidHoldStateException` |
| capture | held | CAPTURE entry and the fee settlement entries, in the same transaction |
| capture | already captured | no-op |
| capture | released | `InvalidHoldStateException` |
| capture | no hold | `HoldNotFoundException` |
| release | held | RELEASE entry |
| release | already released | no-op (US-12: "money is returned once only") |
| release | captured | `InvalidHoldStateException` |
| release | no hold | `HoldNotFoundException` |

**Retry after Unknown (rule from section 3 applied):** a payment can be held only once, so a customer retry after Unknown is a **new payment** with a new idempotency key and `retry_of` pointing to the old one (Member 2, in V2.3, the payments migration). The old payment keeps its hold until it is resolved, so while it is Unknown the customer needs enough available balance for the new hold as well.

Top-up: the same `reference` in the same wallet with the same amount is a no-op (a retried confirmation credits once); the same reference in the same wallet with a different amount throws `TopUpConflictException`. Another wallet may reuse the same reference, because the V2.1 unique index is on `(wallet_id, reference)` for `TOP_UP` entries.

An **agent cash top-up** is the same TOP_UP entry: the customer's wallet is credited and `created_by` is the agent, which is the audit trail for the cash. Only a CUSTOMER wallet can be credited this way; a staff or agent wallet is refused (`WalletNotFoundException`).

A **capture** books the fee settlement (FEE_INCOME, COMMISSION_PAYOUT, COMMISSION_CREDIT) in the same transaction as the CAPTURE entry. Repeating a capture is a no-op, so a retried callback or job never posts the fee twice. The commission is calculated by the Fees module (configuration, 40% by default) and only booked here; the wallet rejects `commission > fee` and a positive commission without an `agentId`.

An **Unknown** payment keeps its hold. Neither capture nor release is called until the payment is Completed or Failed (A-11). This rule belongs to the payment module (Member 2), but the wallet must not offer a shortcut that does it automatically.

## 4. Database support

V1 is `db/migration/V1__wallet_core.sql` (branch `feature/sprint0-infra`) and is frozen once merged. It already contains `reference`, `available_after` / `held_after` with `CHECK >= 0`, `created_by NOT NULL`, the append-only trigger `trg_ledger_append_only`, `ux_ledger_one_hold`, `ux_ledger_one_settlement`, and the `(wallet_id, created_at)` index. No ledger column is added. `V2_1__accounts_wallet.sql` only fixes the top-up reference and makes the SYSTEM wallet possible:

```sql
-- V2.1 (accounts + wallet modules)
DROP INDEX ux_ledger_reference;  -- V1 made `reference` globally unique, so two wallets cannot use the same reference
CREATE UNIQUE INDEX ux_ledger_topup_reference
    ON ledger_entries (wallet_id, reference) WHERE entry_type = 'TOP_UP';

ALTER TABLE wallets DROP CONSTRAINT wallets_user_type_check;
ALTER TABLE wallets ADD CONSTRAINT ck_wallets_user_type
    CHECK (user_type IN ('CUSTOMER','AGENT','SYSTEM'));
-- users.user_type already allows 'SYSTEM' in V1, so the user side needs no change here.

INSERT INTO users (id, user_type, full_name)
    VALUES ('00000000-0000-0000-0000-000000000001', 'SYSTEM', 'PayLink System');  -- = WalletService.SYSTEM_ACTOR_ID
INSERT INTO wallets (id, user_id, user_type)
    VALUES ('00000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', 'SYSTEM');
-- a wallet is a different row from its user, so it gets a different id
```

## 5. Concurrency

- Each service method is `@Transactional` and starts by locking the wallet row (`PESSIMISTIC_WRITE`).
- `capture` and `release` find the wallet through the HOLD entry of the payment, then lock that wallet.
- When one transaction touches more than one wallet (capture: customer, PayLink income, agent), it locks them in ascending id order, so two captures can never deadlock on the same pair. This is live in Sprint 1 because capture already books the fee settlement.

## 6. Test map

| Rule | Test | Where / when |
|---|---|---|
| Type table (L3, L4) | `LedgerEntryTypeTest` | runs now |
| hold moves available to held | `WalletServiceImplTest.holdMovesTheAmountFromAvailableToHeld` | Sprint 1 |
| release restores once | `WalletServiceImplTest.releaseReturnsTheWholeHoldToAvailableOnceOnly` | Sprint 1 |
| no negative (L6) | `WalletServiceImplTest.holdAboveTheAvailableBalanceIsRejectedAndNothingChanges` | Sprint 1 |
| top-up creates entry; same reference twice credits once | `WalletServiceImplTest.topUpWritesALedgerEntryAndRaisesTheAvailableBalance`, `topUpWithTheSameReferenceCreditsOnce` | Sprint 1 |
| agent cash top-up credits the customer | `WalletServiceImplTest.anAgentCashTopUpCreditsTheCustomerAndNotTheAgent` | Sprint 1 |
| capture finalizes hold | `WalletServiceImplTest.captureFinalisesTheHoldAndBooksTheFeeSettlement` | Sprint 1 |
| repeated hold/capture/release (section 3) | `WalletServiceImplTest.captureIsIdempotentSoTheFeeIsNeverBookedTwice`, `releaseReturnsTheWholeHoldToAvailableOnceOnly`, `releaseAfterCaptureIsRejected` | Sprint 1 |
| two parallel payments, balance covers one | `WalletServiceImplTest.twoConcurrentHoldsCannotOverdrawTheWallet` | Sprint 1 (parallel threads) |
| commission is paid from the fee (L8) | `LedgerEntryTypeTest.agentCommissionIsPaidFromTheFeeAndCreatesNoMoney` and `WalletServiceImplTest.captureFinalisesTheHoldAndBooksTheFeeSettlement` | runs now / Sprint 1 |
| every movement has an audit record (L5, L7) | Sprint 3 |  |
