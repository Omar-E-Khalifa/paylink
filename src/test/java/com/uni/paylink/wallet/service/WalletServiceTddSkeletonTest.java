package com.uni.paylink.wallet.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.Money;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.dto.WalletBalance;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Sprint 0 test skeleton for TDD feature "Wallet Hold / Release" (Member 1).
 *
 * <p>Commit 1 of the Sprint 1 cycle removes {@code @Disabled}, wires the real Spring service and
 * lets these three cases fail (red). Commit 2 implements the ledger until they pass (green).
 * Commit 3 refactors without changing behaviour. The richer acceptance suite is
 * {@link WalletServiceImplTest}; this skeleton is kept until the refactor commit.
 */
class WalletServiceTddSkeletonTest extends DatabaseTest {

    @Autowired
    private WalletService walletService;

    @Autowired
    private AccountService accounts;

    private UserView walletWith(String balance) {
        UserView user = accounts.register(new RegisterRequest(
                "Skeleton Owner", "skeleton-" + UUID.randomUUID() + "@example.com", null,
                "password123"));
        UUID walletId = walletService.getWalletId(user.id());
        walletService.topUp(walletId, egp(balance), UUID.randomUUID().toString(), "test setup",
                user.id());
        return user;
    }

    @Test
    void holdMovesAmountFromAvailableToHeld() {
        // Given a wallet with 1000.00 available
        UserView user = walletWith("1000.00");
        UUID walletId = walletService.getWalletId(user.id());

        // When 352.50 is held for a payment
        walletService.hold(walletId, UUID.randomUUID(), egp("352.50"), user.id());

        // Then available is 647.50 and held is 352.50
        WalletBalance balance = walletService.getBalance(walletId);
        assertEquals(egp("647.50"), balance.available());
        assertEquals(egp("352.50"), balance.held());
    }

    @Test
    void releaseReturnsTheWholeHoldToAvailable() {
        // Given a wallet with 1000.00 and a 352.50 hold
        UserView user = walletWith("1000.00");
        UUID walletId = walletService.getWalletId(user.id());
        UUID paymentId = UUID.randomUUID();
        walletService.hold(walletId, paymentId, egp("352.50"), user.id());

        // When the hold is released, even if release runs twice
        walletService.release(paymentId, user.id());
        walletService.release(paymentId, user.id());

        // Then the money is back once only
        WalletBalance balance = walletService.getBalance(walletId);
        assertEquals(egp("1000.00"), balance.available());
        assertEquals(egp("0.00"), balance.held());
    }

    @Test
    void holdAboveAvailableIsRejectedAndNothingChanges() {
        // Given a wallet with 100.00 available
        UserView user = walletWith("100.00");
        UUID walletId = walletService.getWalletId(user.id());

        // When 100.01 is held
        // Then the hold is rejected and the balance is unchanged (never negative)
        assertThrows(InsufficientFundsException.class,
                () -> walletService.hold(walletId, UUID.randomUUID(), egp("100.01"), user.id()));
        WalletBalance balance = walletService.getBalance(walletId);
        assertEquals(egp("100.00"), balance.available());
        assertEquals(egp("0.00"), balance.held());
    }

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }
}
