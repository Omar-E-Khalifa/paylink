package com.uni.paylink.wallet.service;

import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.wallet.dto.CaptureSettlement;
import com.uni.paylink.wallet.dto.LedgerEntryView;
import com.uni.paylink.wallet.dto.WalletBalance;
import com.uni.paylink.wallet.entity.LedgerEntry;
import com.uni.paylink.wallet.entity.LedgerEntryType;
import com.uni.paylink.wallet.entity.Wallet;
import com.uni.paylink.wallet.repository.LedgerEntryRepository;
import com.uni.paylink.wallet.repository.WalletRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ledger-backed implementation of {@link WalletService} (Sprint 1, Member 1).
 *
 * <p>Every operation locks the wallet row, reads the newest ledger entry as the current balance,
 * appends exactly one entry per balance movement and never writes a balance column (L1, L4).
 * Capture also books the fee settlement in the same transaction (L8).
 */
@Service
@Transactional
public class WalletServiceImpl implements WalletService {

    private static final int HISTORY_LIMIT = 200;

    private final WalletRepository wallets;
    private final LedgerEntryRepository entries;

    public WalletServiceImpl(WalletRepository wallets, LedgerEntryRepository entries) {
        this.wallets = wallets;
        this.entries = entries;
    }

    @Override
    public UUID createWallet(UUID userId, UserType userType) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(userType, "userType");
        if (userType != UserType.CUSTOMER && userType != UserType.AGENT
                && userType != UserType.SYSTEM) {
            throw new IllegalArgumentException(
                    "Only customers, agents and the system identity have wallets; "
                            + userType + " does not");
        }
        return wallets.findByUserId(userId).map(Wallet::getId).orElseGet(() -> {
            Wallet wallet = Wallet.create(userId, userType);
            wallets.save(wallet);
            return wallet.getId();
        });
    }

    @Override
    @Transactional(readOnly = true)
    public UUID getWalletId(UUID userId) {
        return wallets.findByUserId(userId)
                .map(Wallet::getId)
                .orElseThrow(() -> WalletNotFoundException.forUser(userId));
    }

    @Override
    public void topUp(UUID walletId, Money amount, String reference, String reason, UUID actorId) {
        requirePositive(amount);
        Objects.requireNonNull(reference, "reference");
        Wallet wallet = lock(walletId);

        Optional<LedgerEntry> existing = entries
                .findFirstByWalletIdAndEntryTypeAndReference(walletId, LedgerEntryType.TOP_UP, reference);
        if (existing.isPresent()) {
            if (!existing.get().getAmount().equals(amount)) {
                throw new TopUpConflictException(reference);
            }
            return;
        }
        post(wallet, LedgerEntryType.TOP_UP, amount, null, null, reference, reason, actorId);
    }

    @Override
    public void topUpAsAgent(UUID customerUserId, Money amount, String reference, String reason,
            UUID agentId) {
        Objects.requireNonNull(customerUserId, "customerUserId");
        Wallet wallet = wallets.findByUserId(customerUserId)
                .filter(found -> found.getUserType() == UserType.CUSTOMER)
                .orElseThrow(() -> WalletNotFoundException.forUser(customerUserId));
        topUp(wallet.getId(), amount, reference, reason, agentId);
    }

    @Override
    public void hold(UUID walletId, UUID paymentId, Money amount, UUID actorId) {
        requirePositive(amount);
        Objects.requireNonNull(paymentId, "paymentId");
        Wallet wallet = lock(walletId);

        Optional<LedgerEntry> existing = entries
                .findFirstByPaymentIdAndEntryType(paymentId, LedgerEntryType.HOLD);
        if (existing.isPresent()) {
            LedgerEntry hold = existing.get();
            if (!hold.getWalletId().equals(walletId) || !hold.getAmount().equals(amount)) {
                throw new InvalidHoldStateException(paymentId, "already held with other details");
            }
            return;
        }
        if (isSettled(paymentId)) {
            throw new InvalidHoldStateException(paymentId, "already captured or released");
        }
        if (balanceOf(walletId).available().compareTo(amount) < 0) {
            throw new InsufficientFundsException(walletId);
        }
        post(wallet, LedgerEntryType.HOLD, amount, paymentId, null, null, "Payment hold", actorId);
    }

    @Override
    public void capture(UUID paymentId, CaptureSettlement settlement, UUID actorId) {
        Objects.requireNonNull(settlement, "settlement");
        LedgerEntry hold = entries.findFirstByPaymentIdAndEntryType(paymentId, LedgerEntryType.HOLD)
                .orElseThrow(() -> new HoldNotFoundException(paymentId));
        if (settlement.fee().isGreaterThan(hold.getAmount())) {
            throw new InvalidSettlementException("Fee " + settlement.fee()
                    + " exceeds the held amount " + hold.getAmount() + " of payment " + paymentId);
        }

        List<UUID> walletIds = new ArrayList<>();
        walletIds.add(hold.getWalletId());
        walletIds.add(systemWallet().getId());
        if (settlement.agentCommission().isPositive()) {
            walletIds.add(agentWallet(settlement.agentId()).getId());
        }
        // Lock in a stable order: capture touches up to three wallets, and two captures of
        // different payments must not deadlock on the same pair.
        walletIds.stream().distinct().sorted().forEach(this::lock);

        if (entries.existsByPaymentIdAndEntryType(paymentId, LedgerEntryType.CAPTURE)) {
            return;
        }
        if (entries.existsByPaymentIdAndEntryType(paymentId, LedgerEntryType.RELEASE)) {
            throw new InvalidHoldStateException(paymentId, "hold was already released");
        }

        post(load(hold.getWalletId()), LedgerEntryType.CAPTURE, hold.getAmount(),
                paymentId, null, null, "Payment captured", actorId);

        if (settlement.fee().isPositive()) {
            post(systemWallet(), LedgerEntryType.FEE_INCOME, settlement.fee(),
                    paymentId, null, null, "Service fee", actorId);
        }
        if (settlement.agentCommission().isPositive()) {
            post(systemWallet(), LedgerEntryType.COMMISSION_PAYOUT, settlement.agentCommission(),
                    paymentId, null, null, "Agent commission", actorId);
            post(agentWallet(settlement.agentId()), LedgerEntryType.COMMISSION_CREDIT,
                    settlement.agentCommission(), paymentId, null, null, "Agent commission", actorId);
        }
    }

    @Override
    public void release(UUID paymentId, UUID actorId) {
        LedgerEntry hold = entries.findFirstByPaymentIdAndEntryType(paymentId, LedgerEntryType.HOLD)
                .orElseThrow(() -> new HoldNotFoundException(paymentId));
        Wallet wallet = lock(hold.getWalletId());

        if (entries.existsByPaymentIdAndEntryType(paymentId, LedgerEntryType.RELEASE)) {
            return;
        }
        if (entries.existsByPaymentIdAndEntryType(paymentId, LedgerEntryType.CAPTURE)) {
            throw new InvalidHoldStateException(paymentId, "hold was already captured");
        }
        post(wallet, LedgerEntryType.RELEASE, hold.getAmount(), paymentId, null, null,
                "Payment failed: hold released", actorId);
    }

    @Override
    @Transactional(readOnly = true)
    public WalletBalance getBalance(UUID walletId) {
        if (!wallets.existsById(walletId)) {
            throw new WalletNotFoundException(walletId);
        }
        return balanceOf(walletId);
    }

    @Override
    @Transactional(readOnly = true)
    public Money getAvailableBalance(UUID walletId) {
        return getBalance(walletId).available();
    }

    @Override
    @Transactional(readOnly = true)
    public List<LedgerEntryView> getTransactionHistory(UUID walletId) {
        if (!wallets.existsById(walletId)) {
            throw new WalletNotFoundException(walletId);
        }
        return entries.findByWalletIdOrderByIdDesc(walletId, PageRequest.of(0, HISTORY_LIMIT)).stream()
                .map(entry -> new LedgerEntryView(entry.getId(), entry.getEntryType().name(),
                        entry.getAmount(), entry.getReason(), entry.getPaymentId(), entry.getCreatedAt(),
                        LedgerEntryView.POSTED))
                .toList();
    }

    private WalletBalance balanceOf(UUID walletId) {
        return entries.findFirstByWalletIdOrderByIdDesc(walletId)
                .map(entry -> new WalletBalance(entry.getAvailableAfter(), entry.getHeldAfter()))
                .orElse(WalletBalance.EMPTY);
    }

    private boolean isSettled(UUID paymentId) {
        return entries.existsByPaymentIdAndEntryType(paymentId, LedgerEntryType.CAPTURE)
                || entries.existsByPaymentIdAndEntryType(paymentId, LedgerEntryType.RELEASE);
    }

    private LedgerEntry post(Wallet wallet, LedgerEntryType type, Money amount, UUID paymentId,
            UUID refundId, String reference, String reason, UUID actorId) {
        LedgerEntry last = entries.findFirstByWalletIdOrderByIdDesc(wallet.getId()).orElse(null);
        Money available = last == null ? Money.ZERO : last.getAvailableAfter();
        Money held = last == null ? Money.ZERO : last.getHeldAfter();

        Money newAvailable = available.add(type.availableDelta(amount));
        Money newHeld = held.add(type.heldDelta(amount));
        if (newAvailable.isNegative() || newHeld.isNegative()) {
            throw new IllegalStateException(
                    "Entry " + type + " would make wallet " + wallet.getId() + " negative");
        }
        return entries.save(LedgerEntry.of(wallet.getId(), type, amount, newAvailable, newHeld,
                paymentId, refundId, reference, reason, actorId));
    }

    private Wallet lock(UUID walletId) {
        return wallets.findByIdForUpdate(walletId)
                .orElseThrow(() -> new WalletNotFoundException(walletId));
    }

    private Wallet load(UUID walletId) {
        return wallets.findById(walletId).orElseThrow(() -> new WalletNotFoundException(walletId));
    }

    private Wallet systemWallet() {
        return wallets.findByUserId(SYSTEM_ACTOR_ID)
                .orElseThrow(() -> WalletNotFoundException.forUser(SYSTEM_ACTOR_ID));
    }

    private Wallet agentWallet(UUID agentId) {
        Objects.requireNonNull(agentId, "agentId");
        Wallet wallet = wallets.findByUserId(agentId)
                .orElseThrow(() -> WalletNotFoundException.forUser(agentId));
        if (wallet.getUserType() != UserType.AGENT) {
            throw new InvalidSettlementException(
                    "User " + agentId + " is not an agent; a commission cannot be paid to it");
        }
        return wallet;
    }

    private static void requirePositive(Money amount) {
        Objects.requireNonNull(amount, "amount");
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("Amount must be positive");
        }
    }
}
