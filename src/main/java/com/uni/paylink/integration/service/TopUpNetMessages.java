package com.uni.paylink.integration.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.FailureReason;

/** TopUpNet wire format: JSON field names, states and error codes, in one place. */
final class TopUpNetMessages {

    /** Field name the catalog defines for TopUpNet (biller_fields); TopUpNet calls it msisdn. */
    static final String PHONE_NUMBER = "phoneNumber";

    record TopUpRequest(String clientRef, String msisdn, String value, String callbackUrl) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Accepted(String clientRef, String txnId, String status) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Rejected(String clientRef, String status, String code, String message) {
    }

    /** Body of GET /v2/topups/{clientRef} and of the callback TopUpNet posts. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record TopUpState(String clientRef, String txnId, String status, String errorCode) {
    }

    private TopUpNetMessages() {
    }

    /**
     * SUCCESS and FAILED are final; PENDING means TopUpNet has not decided yet.
     *
     * @throws IllegalArgumentException for any other status
     */
    static BillerResult toResult(TopUpState state) {
        String status = state.status() == null ? "" : state.status();
        return switch (status) {
            case "SUCCESS" -> BillerResult.success(state.txnId());
            case "FAILED" -> BillerResult.failed(reason(state.errorCode()), state.errorCode());
            case "PENDING" -> BillerResult.pending(state.txnId());
            default -> throw new IllegalArgumentException("Unknown TopUpNet status: " + state.status());
        };
    }

    static FailureReason reason(String code) {
        if (code == null) {
            return FailureReason.UNKNOWN_ERROR;
        }
        return switch (code) {
            case "INVALID_MSISDN" -> FailureReason.INVALID_ACCOUNT;
            case "OPERATOR_REJECTED" -> FailureReason.BILLER_REFUSED;
            case "SYSTEM_ERROR" -> FailureReason.BILLER_UNAVAILABLE;
            default -> FailureReason.UNKNOWN_ERROR;
        };
    }
}
