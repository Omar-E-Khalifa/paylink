package com.uni.paylink.integration.dto;

import com.uni.paylink.Money;

/** amountDue is always in EGP (pounds) whatever the biller uses internally. */
public record InquiryResult(boolean found, Money amountDue, String billerReference,
                            FailureReason reason, String rawCode) {

    public static InquiryResult found(Money amountDue, String billerReference) {
        return new InquiryResult(true, amountDue, billerReference, null, null);
    }

    public static InquiryResult notFound(FailureReason reason, String rawCode) {
        return new InquiryResult(false, null, null, reason, rawCode);
    }
}
