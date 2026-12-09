package com.uni.paylink.integration.service;

import com.uni.paylink.integration.dto.BillerResult;

/**
 * Asynchronous results (TopUpNet callback). The biller-specific controller parses/validates the
 * payload and calls this; Payment Processing implements it and must ignore duplicates (Hard case 6).
 */
public interface BillerCallbackHandler {
    void onBillerResult(String paymentReference, BillerResult result);
}
