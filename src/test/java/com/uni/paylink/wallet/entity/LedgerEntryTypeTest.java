package com.uni.paylink.wallet.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.uni.paylink.Money;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Locks the ledger table of docs/design/ledger-rules.md. This test runs now, it is not a skeleton. */
class LedgerEntryTypeTest {

    private static final Money HUNDRED = new Money(new BigDecimal("100.00"));

    private static void assertDeltas(LedgerEntryType type, String available, String held) {
        assertEquals(new Money(new BigDecimal(available)), type.availableDelta(HUNDRED), type + " available");
        assertEquals(new Money(new BigDecimal(held)), type.heldDelta(HUNDRED), type + " held");
    }

    @Test
    void topUpAddsToAvailableOnly() {
        assertDeltas(LedgerEntryType.TOP_UP, "100.00", "0.00");
    }

    @Test
    void holdMovesFromAvailableToHeld() {
        assertDeltas(LedgerEntryType.HOLD, "-100.00", "100.00");
    }

    @Test
    void captureRemovesFromHeldOnly() {
        assertDeltas(LedgerEntryType.CAPTURE, "0.00", "-100.00");
    }

    @Test
    void releaseMovesFromHeldBackToAvailable() {
        assertDeltas(LedgerEntryType.RELEASE, "100.00", "-100.00");
    }

    @Test
    void holdThenReleaseLeavesBalancesUnchanged() {
        Money available = LedgerEntryType.HOLD.availableDelta(HUNDRED)
                .add(LedgerEntryType.RELEASE.availableDelta(HUNDRED));
        Money held = LedgerEntryType.HOLD.heldDelta(HUNDRED)
                .add(LedgerEntryType.RELEASE.heldDelta(HUNDRED));
        assertEquals(Money.ZERO, available);
        assertEquals(Money.ZERO, held);
    }

    @Test
    void holdThenCaptureLeavesHeldEmpty() {
        Money held = LedgerEntryType.HOLD.heldDelta(HUNDRED)
                .add(LedgerEntryType.CAPTURE.heldDelta(HUNDRED));
        assertEquals(Money.ZERO, held);
    }

    @Test
    void sprint2TypesAffectAvailableOnly() {
        assertDeltas(LedgerEntryType.REFUND_CREDIT, "100.00", "0.00");
        assertDeltas(LedgerEntryType.COMMISSION_CREDIT, "100.00", "0.00");
        assertDeltas(LedgerEntryType.COMMISSION_REVERSAL, "-100.00", "0.00");
        assertDeltas(LedgerEntryType.FEE_INCOME, "100.00", "0.00");
        assertDeltas(LedgerEntryType.COMMISSION_PAYOUT, "-100.00", "0.00");
    }

    /** Rule L8: on capture, the wallets together gain exactly the fee, never more. */
    @Test
    void agentCommissionIsPaidFromTheFeeAndCreatesNoMoney() {
        Money fee = new Money(new BigDecimal("2.50"));
        Money commission = new Money(new BigDecimal("1.00"));

        Money walletsGain = LedgerEntryType.FEE_INCOME.availableDelta(fee)
                .add(LedgerEntryType.COMMISSION_PAYOUT.availableDelta(commission))
                .add(LedgerEntryType.COMMISSION_CREDIT.availableDelta(commission));

        assertEquals(fee, walletsGain);
    }
}
