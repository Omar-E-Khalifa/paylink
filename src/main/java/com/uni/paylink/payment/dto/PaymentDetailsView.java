package com.uni.paylink.payment.dto;

import com.uni.paylink.wallet.dto.LedgerEntryView;
import java.util.List;
import java.util.UUID;

/**
 * What support sees for one payment reference (US-15, FR-20): the payment, every state change in
 * order, and the ledger entries of the customer's wallet that belong to this payment.
 */
public record PaymentDetailsView(
        PaymentView payment,
        UUID customerId,
        UUID walletId,
        List<StatusChangeView> history,
        List<LedgerEntryView> ledgerEntries) {

    public PaymentDetailsView {
        history = List.copyOf(history);
        ledgerEntries = List.copyOf(ledgerEntries);
    }
}
