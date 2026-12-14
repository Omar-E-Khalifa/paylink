package com.uni.paylink.wallet.service;

import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.wallet.dto.CaptureSettlement;
import com.uni.paylink.wallet.dto.LedgerEntryView;
import com.uni.paylink.wallet.dto.WalletBalance;
import java.util.List;
import java.util.UUID;

/**
 * Contract of the wallet module. Member 2's payment code depends on this interface only.
 *
 * <p>Rules for every implementation (details in docs/design/ledger-rules.md):
 * <ul>
 *   <li>Each method runs in one database transaction and locks the wallet row first.</li>
 *   <li>Every balance change is a ledger entry. There is no setBalance.</li>
 *   <li>Every ledger entry records who caused it (actorId, ledger_entries.created_by is NOT NULL).</li>
 *   <li>Available and held balances never go below zero.</li>
 *   <li>hold, capture and release are idempotent per paymentId, and topUp per reference:
 *       repeating one with the same arguments changes nothing and does not throw.</li>
 * </ul>
 */
public interface WalletService {

    /**
     * Fixed id of the SYSTEM user (seeded in V2.1, also owner of the PayLink income wallet).
     * Use it as actorId when nobody is logged in: biller callbacks, re-query jobs, RabbitMQ consumers.
     */
    UUID SYSTEM_ACTOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    /**
     * Creates the single EGP wallet of a user, with balance 0.00. Called at registration (US-01).
     * If the user already has a wallet, returns its id.
     *
     * <p>The caller passes the user type instead of the wallet reading {@code users}: the wallet
     * must not depend on the accounts module (that would be a module cycle), and the composite
     * foreign key {@code (user_id, user_type) -> users (id, user_type)} makes a wrong value
     * impossible to store.
     *
     * @return the wallet id
     */
    UUID createWallet(UUID userId, UserType userType);

    /** The wallet id of a user. Controllers use it with the logged-in user, never with a client-sent id. */
    UUID getWalletId(UUID userId);

    /**
     * Adds money after a confirmed top-up (US-04). Writes a TOP_UP entry.
     * A retried top-up with the same reference credits only once.
     *
     * @param amount must be positive
     * @param reference unique id of the top-up from the card or agent step (idempotency key)
     * @param reason why the money was added, e.g. "Card top-up" (stored in the ledger)
     * @param actorId the user who caused it (stored in created_by)
     * @throws TopUpConflictException if this wallet already used the reference with a different
     *         amount; a reference may be reused by another wallet, because the V2 unique index
     *         is on (wallet_id, reference) and only covers TOP_UP entries
     */
    void topUp(UUID walletId, Money amount, String reference, String reason, UUID actorId);

    /**
     * Agent cash top-up (US-04): the agent collected cash and it goes into the customer's wallet.
     *
     * <p>The customer is identified by user id, not by wallet id: the agent never chooses whose
     * ledger to touch, and only a CUSTOMER wallet can be credited this way. The ledger records the
     * agent as the actor, which is the audit trail for the cash.
     *
     * @param customerUserId the customer whose wallet is credited
     * @param reference idempotency key of this top-up, unique per wallet
     * @throws WalletNotFoundException if the user has no wallet or is not a customer
     */
    void topUpAsAgent(UUID customerUserId, Money amount, String reference, String reason,
            UUID agentId);

    /**
     * Reserves the payment total (bill amount + fee) before the biller is called.
     * Moves amount from available to held and writes a HOLD entry linked to paymentId.
     *
     * @param amount must be positive
     * @param actorId the user who caused it (stored in created_by)
     * @throws InsufficientFundsException if available is less than amount (nothing changes)
     * @throws InvalidHoldStateException if paymentId already has a hold on another wallet
     *         or with another amount
     */
    void hold(UUID walletId, UUID paymentId, Money amount, UUID actorId);

    /**
     * Makes the hold a final charge after the biller confirmed and settles the fee in the
     * same transaction (rule L8). Writes the CAPTURE entry, plus:
     * FEE_INCOME(+fee) and COMMISSION_PAYOUT(-commission) on the SYSTEM wallet, and
     * COMMISSION_CREDIT(+commission) on the agent wallet when a commission is paid.
     * The wallet and the captured amount come from the hold of paymentId. The fee and the
     * commission are calculated by the Fees module from configuration; the wallet only books
     * them. Repeating the call is a no-op, so the fee is never posted twice (US-10, US-12).
     *
     * @param settlement fee and agent commission of this payment, never null
     * @throws HoldNotFoundException if the payment has no hold
     * @throws InvalidHoldStateException if the hold was already released
     */
    void capture(UUID paymentId, CaptureSettlement settlement, UUID actorId);

    /**
     * Returns the whole hold to available after the payment failed (A-06).
     * Writes a RELEASE entry. Never called for an Unknown payment.
     *
     * @throws HoldNotFoundException if the payment has no hold
     * @throws InvalidHoldStateException if the hold was already captured
     */
    void release(UUID paymentId, UUID actorId);

    /** Available and held balance, both computed from the ledger (US-02). */
    WalletBalance getBalance(UUID walletId);

    /** Shortcut for getBalance(walletId).available(). */
    Money getAvailableBalance(UUID walletId);

    /**
     * Ledger entries of the wallet, newest first (US-03).
     * No ownership check here: the customer endpoint is /api/wallets/me/transactions and gets the
     * wallet from {@link #getWalletId(UUID)} with the logged-in user, so there is no client-sent
     * wallet id to check. Support uses a separate endpoint protected by its role.
     */
    List<LedgerEntryView> getTransactionHistory(UUID walletId);
}
