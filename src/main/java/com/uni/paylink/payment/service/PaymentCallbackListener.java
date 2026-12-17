package com.uni.paylink.payment.service;

import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.service.BillerCallbackHandler;
import org.springframework.stereotype.Component;

/**
 * Payment Processing's side of the biller callback port (US-17). A separate bean rather than
 * {@link PaymentService} itself, so replacing the port in a test does not replace the service.
 */
@Component
public class PaymentCallbackListener implements BillerCallbackHandler {

    private final PaymentService payments;

    public PaymentCallbackListener(PaymentService payments) {
        this.payments = payments;
    }

    @Override
    public void onBillerResult(String paymentReference, BillerResult result) {
        payments.onBillerResult(paymentReference, result);
    }
}
