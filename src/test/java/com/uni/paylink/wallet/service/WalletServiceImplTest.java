package com.uni.paylink.wallet.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.uni.paylink.Money;
import com.uni.paylink.UserType;
import com.uni.paylink.accounts.dto.RegisterRequest;
import com.uni.paylink.accounts.dto.UserView;
import com.uni.paylink.accounts.service.AccountService;
import com.uni.paylink.support.DatabaseTest;
import com.uni.paylink.wallet.dto.CaptureSettlement;
import com.uni.paylink.wallet.dto.LedgerEntryView;
import com.uni.paylink.wallet.dto.WalletBalance;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * TDD of the wallet contract (Sprint 1, Member 1) on a real PostgreSQL: every balance is a ledger
 * entry, holds serialise on the wallet row, and the fee settlement is booked on capture (L8).
 */
class WalletServiceImplTest extends DatabaseTest {

    @Autowired
    private AccountService accounts;

    @Autowired
    private WalletService wallets;

    @Test
    void topUpWritesALedgerEntryAndRaisesTheAvailableBalance() {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());

        wallets.topUp(walletId, egp("500.00"), reference(), "Card top-up", user.id());

        assertEquals(egp("500.00"), wallets.getAvailableBalance(walletId));
        List<LedgerEntryView> history = wallets.getTransactionHistory(walletId);
        assertEquals(1, history.size());
        assertEquals("TOP_UP", history.get(0).type());
        assertEquals(egp("500.00"), history.get(0).amount());
        assertEquals(LedgerEntryView.POSTED, history.get(0).status(),
                "US-03: every history row carries its status");
    }

    @Test
    void topUpWithTheSameReferenceCreditsOnce() {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());
        String reference = reference();

        wallets.topUp(walletId, egp("100.00"), reference, "Card top-up", user.id());
        wallets.topUp(walletId, egp("100.00"), reference, "Card top-up", user.id());

        assertEquals(egp("100.00"), wallets.getAvailableBalance(walletId));
        assertEquals(1, wallets.getTransactionHistory(walletId).size());
    }

    @Test
    void topUpWithTheSameReferenceAndAnotherAmountIsRejected() {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());
        String reference = reference();
        wallets.topUp(walletId, egp("100.00"), reference, "Card top-up", user.id());

        assertThrows(TopUpConflictException.class,
                () -> wallets.topUp(walletId, egp("200.00"), reference, "Card top-up", user.id()));
        assertEquals(egp("100.00"), wallets.getAvailableBalance(walletId));
    }

    @Test
    void holdMovesTheAmountFromAvailableToHeld() {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());
        wallets.topUp(walletId, egp("1000.00"), reference(), "Setup", user.id());

        wallets.hold(walletId, UUID.randomUUID(), egp("352.50"), user.id());

        WalletBalance balance = wallets.getBalance(walletId);
        assertEquals(egp("647.50"), balance.available());
        assertEquals(egp("352.50"), balance.held());
    }

    @Test
    void releaseReturnsTheWholeHoldToAvailableOnceOnly() {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());
        wallets.topUp(walletId, egp("1000.00"), reference(), "Setup", user.id());
        UUID paymentId = UUID.randomUUID();
        wallets.hold(walletId, paymentId, egp("352.50"), user.id());

        wallets.release(paymentId, user.id());
        wallets.release(paymentId, user.id());

        WalletBalance balance = wallets.getBalance(walletId);
        assertEquals(egp("1000.00"), balance.available());
        assertEquals(egp("0.00"), balance.held());
    }

    @Test
    void holdAboveTheAvailableBalanceIsRejectedAndNothingChanges() {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());
        wallets.topUp(walletId, egp("100.00"), reference(), "Setup", user.id());

        assertThrows(InsufficientFundsException.class,
                () -> wallets.hold(walletId, UUID.randomUUID(), egp("100.01"), user.id()));

        WalletBalance balance = wallets.getBalance(walletId);
        assertEquals(egp("100.00"), balance.available());
        assertEquals(egp("0.00"), balance.held());
    }

    @Test
    void captureFinalisesTheHoldAndBooksTheFeeSettlement() {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());
        wallets.topUp(walletId, egp("1000.00"), reference(), "Setup", user.id());
        UUID paymentId = UUID.randomUUID();
        wallets.hold(walletId, paymentId, egp("352.50"), user.id());

        UserView agent = accounts.createAccount(request("Commission Agent"), UserType.AGENT,
                WalletService.SYSTEM_ACTOR_ID);
        Money incomeBefore = wallets.getAvailableBalance(wallets.getWalletId(WalletService.SYSTEM_ACTOR_ID));
        wallets.capture(paymentId, new CaptureSettlement(egp("2.50"), egp("1.00"), agent.id()),
                user.id());

        WalletBalance customerBalance = wallets.getBalance(walletId);
        assertEquals(egp("647.50"), customerBalance.available());
        assertEquals(egp("0.00"), customerBalance.held());

        // L8: 2.50 fee in, 1.00 commission out, so the income wallet gains exactly 1.50.
        Money incomeAfter = wallets.getAvailableBalance(wallets.getWalletId(WalletService.SYSTEM_ACTOR_ID));
        assertEquals(egp("1.50"), incomeAfter.subtract(incomeBefore));
        assertEquals(egp("1.00"), wallets.getAvailableBalance(wallets.getWalletId(agent.id())));
    }

    @Test
    void captureIsIdempotentSoTheFeeIsNeverBookedTwice() {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());
        wallets.topUp(walletId, egp("1000.00"), reference(), "Setup", user.id());
        UUID paymentId = UUID.randomUUID();
        wallets.hold(walletId, paymentId, egp("352.50"), user.id());
        CaptureSettlement settlement = new CaptureSettlement(egp("2.50"), Money.ZERO, null);
        Money incomeBefore = wallets.getAvailableBalance(wallets.getWalletId(WalletService.SYSTEM_ACTOR_ID));

        wallets.capture(paymentId, settlement, user.id());
        int historyAfterFirstCapture = wallets.getTransactionHistory(walletId).size();
        wallets.capture(paymentId, settlement, user.id());

        assertEquals(historyAfterFirstCapture, wallets.getTransactionHistory(walletId).size());
        Money incomeAfter = wallets.getAvailableBalance(wallets.getWalletId(WalletService.SYSTEM_ACTOR_ID));
        assertEquals(egp("2.50"), incomeAfter.subtract(incomeBefore));
    }

    @Test
    void releaseAfterCaptureIsRejected() {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());
        wallets.topUp(walletId, egp("1000.00"), reference(), "Setup", user.id());
        UUID paymentId = UUID.randomUUID();
        wallets.hold(walletId, paymentId, egp("100.00"), user.id());
        wallets.capture(paymentId, new CaptureSettlement(egp("2.50"), Money.ZERO, null), user.id());

        assertThrows(InvalidHoldStateException.class, () -> wallets.release(paymentId, user.id()));
    }

    @Test
    void twoConcurrentHoldsCannotOverdrawTheWallet() throws Exception {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());
        wallets.topUp(walletId, egp("100.00"), reference(), "Setup", user.id());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger rejected = new AtomicInteger();
        try {
            List<Future<?>> futures = List.of(
                    pool.submit(holdTask(walletId, user.id(), ready, start, rejected)),
                    pool.submit(holdTask(walletId, user.id(), ready, start, rejected)));
            ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            for (Future<?> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, rejected.get(), "exactly one of the two holds must be rejected");
        WalletBalance balance = wallets.getBalance(walletId);
        assertEquals(egp("40.00"), balance.available());
        assertEquals(egp("60.00"), balance.held());
    }

    private Runnable holdTask(UUID walletId, UUID actor, CountDownLatch ready, CountDownLatch start,
            AtomicInteger rejected) {
        return () -> {
            ready.countDown();
            try {
                start.await(10, TimeUnit.SECONDS);
                wallets.hold(walletId, UUID.randomUUID(), egp("60.00"), actor);
            } catch (InsufficientFundsException expected) {
                rejected.incrementAndGet();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        };
    }

    @Test
    void anAgentCashTopUpCreditsTheCustomerAndNotTheAgent() {
        UserView customer = customer();
        UserView agent = accounts.createAccount(request("Cash Agent"), UserType.AGENT,
                WalletService.SYSTEM_ACTOR_ID);

        wallets.topUpAsAgent(customer.id(), egp("250.00"), reference(), "Agent cash", agent.id());

        UUID customerWallet = wallets.getWalletId(customer.id());
        assertEquals(egp("250.00"), wallets.getAvailableBalance(customerWallet));
        assertEquals("TOP_UP",
                wallets.getTransactionHistory(customerWallet).get(0).type());
        assertEquals(Money.ZERO, wallets.getAvailableBalance(wallets.getWalletId(agent.id())),
                "the cash is the customer's money; the agent only performed the top-up");
    }

    @Test
    void anAgentCannotCashTopUpAnotherAgentsWallet() {
        UserView agent = accounts.createAccount(request("Agent One"), UserType.AGENT,
                WalletService.SYSTEM_ACTOR_ID);
        UserView otherAgent = accounts.createAccount(request("Agent Two"), UserType.AGENT,
                WalletService.SYSTEM_ACTOR_ID);

        assertThrows(WalletNotFoundException.class,
                () -> wallets.topUpAsAgent(otherAgent.id(), egp("10.00"), reference(), "Cash",
                        agent.id()));
        assertEquals(Money.ZERO, wallets.getAvailableBalance(wallets.getWalletId(otherAgent.id())));
    }

    @Test
    void captureRejectsAFeeAboveTheHeldAmount() {
        UserView user = customer();
        UUID walletId = wallets.getWalletId(user.id());
        wallets.topUp(walletId, egp("100.00"), reference(), "Setup", user.id());
        UUID paymentId = UUID.randomUUID();
        wallets.hold(walletId, paymentId, egp("10.00"), user.id());

        assertThrows(InvalidSettlementException.class,
                () -> wallets.capture(paymentId,
                        new CaptureSettlement(egp("10.01"), Money.ZERO, null), user.id()));

        assertEquals(egp("10.00"), wallets.getBalance(walletId).held(),
                "the rejected capture changed nothing");
    }

    @Test
    void captureRejectsACommissionToANonAgentWallet() {
        UserView user = customer();
        UserView anotherCustomer = customer();
        UUID walletId = wallets.getWalletId(user.id());
        wallets.topUp(walletId, egp("100.00"), reference(), "Setup", user.id());
        UUID paymentId = UUID.randomUUID();
        wallets.hold(walletId, paymentId, egp("10.00"), user.id());

        assertThrows(InvalidSettlementException.class,
                () -> wallets.capture(paymentId,
                        new CaptureSettlement(egp("2.00"), egp("1.00"), anotherCustomer.id()),
                        user.id()));
    }

    @Test
    void createWalletRejectsARoleWithoutAMoneyAccount() {
        UserView support = accounts.createAccount(request("Support One"), UserType.SUPPORT,
                WalletService.SYSTEM_ACTOR_ID);

        assertThrows(IllegalArgumentException.class,
                () -> wallets.createWallet(support.id(), UserType.SUPPORT));
    }

    private UserView customer() {
        return accounts.register(request("Wallet Owner"));
    }

    private static RegisterRequest request(String name) {
        String email = "wallet-" + UUID.randomUUID() + "@example.com";
        return new RegisterRequest(name, email, phone(), "password123");
    }

    private static String phone() {
        return "+2010" + String.format("%08d",
                Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L));
    }

    private static String reference() {
        return "TOPUP-" + UUID.randomUUID();
    }

    private static Money egp(String value) {
        return new Money(new BigDecimal(value));
    }
}
