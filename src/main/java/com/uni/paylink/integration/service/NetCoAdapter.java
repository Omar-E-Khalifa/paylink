package com.uni.paylink.integration.service;

import com.uni.paylink.integration.dto.BillerCode;
import com.uni.paylink.integration.dto.BillerPaymentRequest;
import com.uni.paylink.integration.dto.BillerResult;
import com.uni.paylink.integration.dto.InquiryRequest;
import com.uni.paylink.integration.dto.InquiryResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * NetCo (brief 2.4), the fourth biller, added as HC-08 proves it can be: one adapter class plus
 * one configuration switch, and no other module changes. The registry finds it like the others.
 *
 * <p>NetCo is a batch biller: no live inquiry, and payments go into a daily file whose result
 * comes back the next morning. This minimal adapter accepts each payment for that batch, so
 * Payment Processing keeps the money held and reconciliation settles it. The batch CSV itself
 * (FR-15) is optional and not built.
 */
@Component
@ConditionalOnProperty(name = "billers.netco.enabled", havingValue = "true")
public class NetCoAdapter implements BillerAdapter {

    private static final Logger LOG = LoggerFactory.getLogger(NetCoAdapter.class);

    @Override
    public BillerCode code() {
        return BillerCode.NETCO;
    }

    /** No live inquiry at NetCo: the customer enters the amount from the paper bill. */
    @Override
    public InquiryResult inquire(InquiryRequest request) {
        return InquiryResult.found(null, null);
    }

    /** Queued for tonight's batch; the answer comes with the next settlement file. */
    @Override
    public BillerResult pay(BillerPaymentRequest request) {
        LOG.info("NetCo payment {} queued for the daily batch", request.paymentReference());
        return BillerResult.pending(null);
    }

    /** Nothing to ask until the result file arrives; reconciliation decides. */
    @Override
    public BillerResult queryStatus(String paymentReference) {
        return BillerResult.pending(null);
    }
}
