package com.uni.paylink.integration.dto;

import com.uni.paylink.Money;
import java.util.Map;

/**
 * paymentReference is PayLink's unique reference: the biller uses it to detect duplicates
 * and PayLink uses it to match callbacks and settlement files.
 * amount is the BILL amount in EGP (not including PayLink's fee).
 */
public record BillerPaymentRequest(String paymentReference, BillerCode biller,
                                   Map<String, String> fields, Money amount) {
    public BillerPaymentRequest {
        fields = Map.copyOf(fields);
    }
}
