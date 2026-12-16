package com.uni.paylink.integration.service;

import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.FailureReason;

/** What a payment call means when the biller answers with a status its contract does not list. */
final class BillerResults {

    private BillerResults() {
    }

    /**
     * 503: the biller says it is down and did not take the payment, so it fails and the hold is
     * released. Any other 5xx is ambiguous, so the payment becomes Unknown and is re-queried
     * rather than refunded. A 4xx means the request was refused before any money moved.
     */
    static BillerResult forUnexpectedStatus(int status) {
        if (status == 503) {
            return BillerResult.failed(FailureReason.BILLER_UNAVAILABLE, "HTTP_503");
        }
        if (status >= 500) {
            return BillerResult.timeout();
        }
        return BillerResult.failed(FailureReason.UNKNOWN_ERROR, "HTTP_" + status);
    }
}
