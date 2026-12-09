package com.uni.paylink.integration.api;

/**
 * One implementation per biller. Hides protocol, field names, units, signing and error codes.
 * Timeout and retry policy live OUTSIDE the adapter (Payment Processing / retry command);
 * an adapter only translates. On a network timeout it returns BillerResult.timeout().
 */
public interface BillerAdapter {

    BillerCode code();

    InquiryResult inquire(InquiryRequest request);

    BillerResult pay(BillerPaymentRequest request);

    /** Used by the Unknown re-query (after 1, 5 and 15 minutes). */
    BillerResult queryStatus(String paymentReference);
}
