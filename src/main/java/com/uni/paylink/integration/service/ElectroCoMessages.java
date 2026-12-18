package com.uni.paylink.integration.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.uni.paylink.Money;
import com.uni.paylink.integration.dto.FailureReason;
import java.math.BigDecimal;

/**
 * ElectroCo API v2 wire format: field names, piaster amounts, signature headers and error codes,
 * in one place. v2 is the Phase 2 change request (brief 2.4); absorbing it changed this class,
 * the adapter and the ElectroCo configuration only. Inside PayLink the catalog field is still
 * {@code meterNumber} and amounts are still pounds.
 */
final class ElectroCoMessages {

    /** Field name the catalog defines for ElectroCo (biller_fields); v2 calls it meterId. */
    static final String METER_NUMBER = "meterNumber";

    static final String TIMESTAMP_HEADER = "X-EC-Timestamp";
    static final String SIGNATURE_HEADER = "X-EC-Signature";

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Bill(String meterId, Long dueAmountPiasters, String currency) {
    }

    record PayRequest(String clientReference, String meterId, long amountPiasters) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PayResponse(String clientReference, String paymentStatus, String receiptId, String reasonCode,
            String message) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ErrorBody(String reasonCode, String message) {
    }

    private ElectroCoMessages() {
    }

    /** Pounds to whole piasters; Money always has two decimals, so this is exact. */
    static long toPiasters(Money amount) {
        return amount.amount().movePointRight(2).longValueExact();
    }

    static Money fromPiasters(long piasters) {
        return new Money(BigDecimal.valueOf(piasters, 2));
    }

    static FailureReason reason(String reasonCode) {
        if (reasonCode == null) {
            return FailureReason.UNKNOWN_ERROR;
        }
        return switch (reasonCode) {
            case "EC_INVALID_METER" -> FailureReason.INVALID_ACCOUNT;
            case "EC_BILL_ALREADY_PAID" -> FailureReason.BILL_ALREADY_PAID;
            case "EC_PAYMENT_REFUSED" -> FailureReason.BILLER_REFUSED;
            case "EC_SYSTEM_ERROR" -> FailureReason.BILLER_UNAVAILABLE;
            default -> FailureReason.UNKNOWN_ERROR;
        };
    }
}
