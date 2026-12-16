package com.uni.paylink.payment.service;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Payment Processing configuration (brief section 7: values are configuration, never code).
 *
 * @param businessZone  where a day starts for the daily limit (A-04: Africa/Cairo)
 * @param requeryDelays when an Unknown payment is asked about again, counted from the moment it
 *                      became Unknown (brief section 7: after 1, 5 and 15 minutes, then reconciliation)
 * @param callbackWait  how long a payment the biller accepted may wait for its callback before it
 *                      is treated as Unknown (A-11)
 */
@ConfigurationProperties("paylink.payments")
public record PaymentProperties(String businessZone, List<Duration> requeryDelays, Duration callbackWait) {

    public PaymentProperties {
        businessZone = businessZone == null || businessZone.isBlank() ? "Africa/Cairo" : businessZone;
        requeryDelays = requeryDelays == null || requeryDelays.isEmpty()
                ? List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15))
                : List.copyOf(requeryDelays);
        callbackWait = callbackWait == null ? Duration.ofMinutes(5) : callbackWait;
        ZoneId.of(businessZone);
    }

    public ZoneId zone() {
        return ZoneId.of(businessZone);
    }
}
