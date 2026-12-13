package com.uni.paylink.wallet.service;

import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.wallet.dto.CaptureSettlement;
import com.uni.paylink.wallet.dto.LedgerEntryView;
import com.uni.paylink.wallet.dto.WalletBalance;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Red step of the Sprint 1 TDD cycle (Member 1).
 *
 * <p>This is the real bean the application and the tests are wired to, so the Spring context
 * starts and the acceptance tests run. Every method is still unimplemented, therefore
 * {@code WalletServiceImplTest} fails here: that failure is the expected red commit. The next
 * commit implements the ledger-backed behaviour until the suite is green.
 */
@Service
public class WalletServiceImpl implements WalletService {

    private static final String NOT_IMPLEMENTED =
            "Sprint 1 wallet implementation is not written yet (TDD red step)";

    @Override
    public UUID createWallet(UUID userId, UserType userType) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public UUID getWalletId(UUID userId) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public void topUp(UUID walletId, Money amount, String reference, String reason, UUID actorId) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public void hold(UUID walletId, UUID paymentId, Money amount, UUID actorId) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public void capture(UUID paymentId, CaptureSettlement settlement, UUID actorId) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public void release(UUID paymentId, UUID actorId) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public WalletBalance getBalance(UUID walletId) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public Money getAvailableBalance(UUID walletId) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public List<LedgerEntryView> getTransactionHistory(UUID walletId) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }
}
