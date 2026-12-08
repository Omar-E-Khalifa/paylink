package com.uni.paylink.wallet.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.Money;
import com.uni.paylink.wallet.dto.WalletBalance;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/**
 * Sprint 0 test skeleton for TDD feature "Wallet Hold / Release" (Member 1).
 *
 * <p>The 3 cases are written against the WalletService contract, so they already compile.
 * They are disabled only because no implementation exists yet. In Sprint 1:
 * commit 1 = remove @Disabled and wire a real service (tests go red),
 * commit 2 = implement until green, commit 3 = refactor. Keep the three commits (no squash).
 */
@Disabled("Sprint 1: WalletService implementation does not exist yet")
class WalletServiceTddSkeletonTest {

    // Sprint 1: replace with the real implementation (e.g. @SpringBootTest + @Autowired).
    private WalletService walletService;

    private final UUID actor = UUID.randomUUID();

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }

    private UUID walletWith(String balance) {
        UUID walletId = walletService.createWallet(UUID.randomUUID());
        walletService.topUp(walletId, egp(balance), UUID.randomUUID().toString(), "test setup", actor);
        return walletId;
    }

    @Test
    void holdMovesAmountFromAvailableToHeld() {
        // Given a wallet with 1000.00 available
        UUID walletId = walletWith("1000.00");

        // When 352.50 is held for a payment
        walletService.hold(walletId, UUID.randomUUID(), egp("352.50"), actor);

        // Then available is 647.50 and held is 352.50
        WalletBalance balance = walletService.getBalance(walletId);
        assertEquals(egp("647.50"), balance.available());
        assertEquals(egp("352.50"), balance.held());
    }

    @Test
    void releaseReturnsTheWholeHoldToAvailable() {
        // Given a wallet with 1000.00 and a 352.50 hold
        UUID walletId = walletWith("1000.00");
        UUID paymentId = UUID.randomUUID();
        walletService.hold(walletId, paymentId, egp("352.50"), actor);

        // When the hold is released, even if release runs twice
        walletService.release(paymentId, actor);
        walletService.release(paymentId, actor);

        // Then the money is back once only
        WalletBalance balance = walletService.getBalance(walletId);
        assertEquals(egp("1000.00"), balance.available());
        assertEquals(egp("0.00"), balance.held());
    }

    @Test
    void holdAboveAvailableIsRejectedAndNothingChanges() {
        // Given a wallet with 100.00 available
        UUID walletId = walletWith("100.00");

        // When 100.01 is held
        // Then the hold is rejected and the balance is unchanged (never negative)
        assertThrows(InsufficientFundsException.class,
                () -> walletService.hold(walletId, UUID.randomUUID(), egp("100.01"), actor));
        WalletBalance balance = walletService.getBalance(walletId);
        assertEquals(egp("100.00"), balance.available());
        assertEquals(egp("0.00"), balance.held());
    }
}
