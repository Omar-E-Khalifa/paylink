# Wallet Domain Design (Sprint 0, Member 1)

Status: **Draft for the Sprint 0 meeting.** Items marked **[AGREE]** must be confirmed with the other members before Sprint 1.
Sources: Requirements.md (US-01 to US-05, US-10, US-12, US-13, US-26, NFR-01, NFR-02, A-06, A-07, A-16), domain class diagram, ER diagram.

## 1. Scope of the wallet module

Package `com.uni.paylink.wallet` (controller, service, repository, entity, dto).
It owns: `wallets`, `ledger_entries`. It does not own payments, fees or fraud rules; it only moves money when asked.

## 2. Model

```
User 1 ---- 1 Wallet 1 ---- 0..* LedgerEntry
```

| Concept | Fields (ER diagram names) | Notes |
|---|---|---|
| Wallet | `id uuid`, `user_id uuid` (unique), `currency` ("EGP"), `created_at` | **No balance column.** One wallet per user (assumption in section 8 of the requirements). Customers, agents and one PayLink income wallet all use the same table. |
| LedgerEntry | `id`, `wallet_id`, `payment_id` (nullable), `refund_id` (nullable), `entry_type`, `amount`, `reason`, `created_at` | Append-only. `amount` is always positive; the type decides the sign. |
| Money | `BigDecimal`, scale 2, HALF_UP | Existing `com.uni.paylink.Money`. Column type `NUMERIC(19,2)`. No `double` anywhere (NFR-02). |

### What V1 already has, and what V2.1 must change

V1 is `db/migration/V1__wallet_core.sql` (branch `feature/sprint0-infra`) and is frozen once merged. Checked against it: `ledger_entries` already has `reference TEXT`, `available_after` / `held_after` with `CHECK (>= 0)`, `created_by uuid NOT NULL` (FK users), the append-only trigger `trg_ledger_append_only`, `ux_ledger_one_hold`, `ux_ledger_one_settlement` and the `(wallet_id, created_at)` index. No new ledger columns are needed. `V2_1__accounts_wallet.sql` changes only:

1. `ux_ledger_reference` is UNIQUE on `reference` alone (global). Replace it with `UNIQUE (wallet_id, reference) WHERE entry_type = 'TOP_UP'`, same mistake as the global idempotency key.
2. `wallets.user_type` allows only CUSTOMER and AGENT. Add `'SYSTEM'` to the CHECK and seed one SYSTEM user and its wallet using **different ids**: the user is `00000000-0000-0000-0000-000000000001` (= `WalletService.SYSTEM_ACTOR_ID`, so `created_by` can reference it) and the wallet is `00000000-0000-0000-0000-000000000002`. V1 already allows `'SYSTEM'` in `users.user_type`, so only the wallet side changes, and that account must not be usable for login. Without it the PayLink income wallet (FEE_INCOME, COMMISSION_PAYOUT) and `created_by` of automatic entries are impossible.
3. `payments.retry_of uuid` (owned by Member 2, in V2.3, the payments migration), see the retry rule in ledger-rules section 3.

Because `created_by` is NOT NULL, every money operation of `WalletService` takes an `actorId`. Automatic work (callbacks, re-query jobs, consumers) passes `WalletService.SYSTEM_ACTOR_ID`.

## 3. Balances

```
available = SUM(availableDelta of every entry)
held      = SUM(heldDelta of every entry)
```

`availableDelta` and `heldDelta` come from `LedgerEntryType` (code: `wallet/entity/LedgerEntryType.java`, locked by `LedgerEntryTypeTest`).

| Entry type | Available | Held | Used by |
|---|---|---|---|
| TOP_UP | +amount | 0 | Sprint 1 |
| HOLD | -amount | +amount | Sprint 1 (payment total = bill + fee, A-06) |
| CAPTURE | 0 | -amount | Sprint 1 |
| RELEASE | +amount | -amount | Sprint 1 |
| REFUND_CREDIT | +amount | 0 | Sprint 2 (A-16, compensating entry) |
| COMMISSION_CREDIT | +amount | 0 | Sprint 2 (agent wallet, 40% of fee) |
| COMMISSION_REVERSAL | -amount | 0 | Sprint 2 (A-07) |
| FEE_INCOME | +amount | 0 | Sprint 2 (PayLink wallet, the full fee) |
| COMMISSION_PAYOUT | -amount | 0 | Sprint 2 (PayLink wallet, pays the agent's commission out of the fee) |

Decision: balances are **computed from the ledger on every read** (SUM with index on `wallet_id`). No cached balance column in Sprint 1. If the 100 payments/second test (Sprint 3) shows it is too slow, add a cached balance that is only changed in the same transaction as the entry, and keep a test that compares it with the SUM.

## 4. Contract (`WalletService`)

Code: `wallet/service/WalletService.java`. Summary:

| Method | Purpose |
|---|---|
| `UUID createWallet(UUID userId, UserType userType)` | Registration. Returns existing wallet if there is one. The caller supplies the type so the wallet never reads `users`. |
| `UUID getWalletId(UUID userId)` | Lets controllers use the logged-in user instead of a client-sent wallet id. |
| `void topUp(walletId, Money, reference, reason, actorId)` | TOP_UP entry. Idempotent per `reference`. |
| `void topUpAsAgent(customerUserId, Money, reference, reason, agentId)` | Cash top-up (US-04) into a CUSTOMER wallet; the agent is the ledger actor. |
| `void hold(walletId, paymentId, Money, actorId)` | HOLD entry. Throws `InsufficientFundsException`. |
| `void capture(paymentId, CaptureSettlement, actorId)` | CAPTURE entry plus the fee settlement. Wallet and amount come from the hold. |
| `void release(paymentId, actorId)` | RELEASE entry. |
| `WalletBalance getBalance(walletId)` | available + held. |
| `Money getAvailableBalance(walletId)` | shortcut. |
| `List<LedgerEntryView> getTransactionHistory(walletId)` | newest first. |

`capture` settles the fee in the same transaction as the charge (rule L8): CAPTURE on the customer
wallet, FEE_INCOME(+fee) and COMMISSION_PAYOUT(-commission) on the SYSTEM wallet, and
COMMISSION_CREDIT(+commission) on the agent wallet when `settlement.agentId() != null`. The
`CaptureSettlement(fee, agentCommission, agentId)` value object is built by the Fees module
(configuration, 40% by default); the wallet only books it and rejects `commission > fee` or a
positive commission without an agent. Repeating a capture is a no-op, so the fee is posted once
(US-10, US-12).

### Differences from the plan's first sketch **[AGREE with Member 2]**

| Plan | This design | Reason |
|---|---|---|
| `BigDecimal amount` | `Money amount` | One type for money everywhere; scale and rounding cannot be forgotten (NFR-02). |
| `hold(walletId, amount, paymentId)` | `hold(walletId, paymentId, amount)` | Same arguments, ids first. Member 2 may keep the old order if they prefer. |
| Only hold/capture/release/getAvailableBalance | adds `createWallet`, `topUp`, `getBalance`, `getTransactionHistory` | Needed by registration, US-02, US-03, US-04, and by the tests. |

Not in the Sprint 1 interface, added in Sprint 2 when needed: `refund(paymentId, refundId, amount)`, `creditCommission(agentWalletId, paymentId, amount)`, `reverseCommission(...)`, `creditFeeIncome(...)`.

### Errors

`WalletNotFoundException`, `InsufficientFundsException`, `HoldNotFoundException`, `InvalidHoldStateException`, `TopUpConflictException`, all extending `WalletException` (unchecked). Member 2 maps `InsufficientFundsException` to the payment state **Rejected** (US-10); the other three are bugs or conflicts, not business outcomes.

## 5. How the balance can never be negative

Three layers, because money is the most expensive thing to get wrong (NFR-01):

1. **Service check.** `hold` reads `available` and throws `InsufficientFundsException` if `available < amount`.
2. **Row lock.** Every operation first runs `SELECT ... FOR UPDATE` on the wallet row (JPA `PESSIMISTIC_WRITE`) inside the transaction. Two parallel holds on the same wallet run one after the other, so the second one sees the first one's entry. This is Hard Case 4 (tested in Sprint 1 with parallel threads: `WalletServiceImplTest.twoConcurrentHoldsCannotOverdrawTheWallet`).
3. **Database check.** `CHECK (available_after >= 0 AND held_after >= 0)` on each ledger row; a bug in 1 and 2 still cannot commit a negative balance.

Other guards: amounts must be positive; there is no update or delete on `ledger_entries` (only insert).

## 6. Decisions to confirm in the Sprint 0 meeting

| # | Question | Proposal |
|---|---|---|
| 1 | Money type in contracts | `Money`, not `BigDecimal`. |
| 2 | Id type | `UUID` everywhere (as in the ER diagram). |
| 3 | PayLink income | One wallet owned by the SYSTEM user: user `00000000-0000-0000-0000-000000000001` (user_type SYSTEM, no login) and wallet `00000000-0000-0000-0000-000000000002`, seeded in V2.1 (V1 only allows CUSTOMER/AGENT on wallets). Fee goes there on capture (US-10). **Agreed.** |
| 4 | Can a commission reversal (A-07) push an agent below zero? | The reversal must be allowed to fail visibly or be limited to available; needs a TA answer (A-07 is "Confirm"). Sprint 2. |
| 5 | `created_by`, `available_after` / `held_after`, `reference` | Already in V1. Nothing to add. |
| 7 | Money-conservation of the other Sprint 2 flows | On capture the fee flow is FEE_INCOME (+fee) and COMMISSION_PAYOUT (-commission) on the PayLink wallet, plus COMMISSION_CREDIT (+commission) on the agent wallet (rule L8). Still open: the counterpart entries of COMMISSION_REVERSAL (A-07) and REFUND_CREDIT (A-14, PayLink pays the customer back), because today they also add or remove money on one wallet only. Decide with the TA answers before Sprint 2. |
| 8 | Who may read a history | Customer: `/api/wallets/me/transactions` (wallet taken from the logged-in user). Support/Admin/Auditor: separate endpoint with a role check. The service has no ownership check, because no client-sent wallet id exists on the customer path. |
| 9 | Capture and fee settlement | One atomic `capture(paymentId, CaptureSettlement, actorId)`: the wallet books CAPTURE + FEE_INCOME + COMMISSION_PAYOUT + COMMISSION_CREDIT in one transaction, and repeating it is a no-op. The Fees module calculates the fee and the commission from configuration; the wallet only validates and books them. **Agreed.** |
| 6 | Package of `Money` | Stay in `com.uni.paylink` for now; moving it to `common` later is one refactor, but only do it when nobody has open branches. |
