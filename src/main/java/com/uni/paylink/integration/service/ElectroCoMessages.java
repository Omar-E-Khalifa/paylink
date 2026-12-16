package com.uni.paylink.integration.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.uni.paylink.integration.dto.FailureReason;

/**
 * ElectroCo v1 wire format: JSON field names and error codes, in one place. The Phase 2 change
 * request (v2: renamed fields, piasters, signed requests) changes this class and the adapter
 * only (brief 2.4, NFR-04).
 */
final class ElectroCoMessages {

    /** Field name the catalog defines for ElectroCo (biller_fields). */
    static final String METER_NUMBER = "meterNumber";

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Bill(String meterNumber, String amountDue, String currency) {
    }

    record PayRequest(String reference, String meterNumber, String amount) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PayResponse(String reference, String status, String receiptNumber, String errorCode, String message) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ErrorBody(String errorCode, String message) {
    }

    private ElectroCoMessages() {
    }

    static FailureReason reason(String errorCode) {
        if (errorCode == null) {
            return FailureReason.UNKNOWN_ERROR;
        }
        return switch (errorCode) {
            case "EC_INVALID_METER" -> FailureReason.INVALID_ACCOUNT;
            case "EC_BILL_ALREADY_PAID" -> FailureReason.BILL_ALREADY_PAID;
            case "EC_PAYMENT_REFUSED" -> FailureReason.BILLER_REFUSED;
            case "EC_SYSTEM_ERROR" -> FailureReason.BILLER_UNAVAILABLE;
            default -> FailureReason.UNKNOWN_ERROR;
        };
    }
}
