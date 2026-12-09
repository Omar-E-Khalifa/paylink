package com.uni.paylink.integration.api;

import java.math.BigDecimal;

/** amountDue is always in EGP (pounds) with 2 decimals, whatever the biller uses internally. */
public record InquiryResult(boolean found, BigDecimal amountDue, String billerReference,
                            FailureReason reason, String rawCode) {

    public static InquiryResult found(BigDecimal amountDue, String billerReference) {
        return new InquiryResult(true, amountDue, billerReference, null, null);
    }

    public static InquiryResult notFound(FailureReason reason, String rawCode) {
        return new InquiryResult(false, null, null, reason, rawCode);
    }
}
