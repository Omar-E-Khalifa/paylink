package com.uni.paylink.integration.dto;

import com.uni.paylink.Money;

/**
 * amountDue is in EGP (pounds), whatever the biller uses internally. It is null
 * for a biller without a bill: a TopUpNet top-up only checks the number, the customer picks the amount.
 */
public record InquiryResult(boolean found, Money amountDue, String billerReference,
                            FailureReason reason, String rawCode) {

    public static InquiryResult found(Money amountDue, String billerReference) {
        return new InquiryResult(true, amountDue, billerReference, null, null);
    }

    public static InquiryResult notFound(FailureReason reason, String rawCode) {
        return new InquiryResult(false, null, null, reason, rawCode);
    }
}
