package com.uni.paylink.payment.service;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Payment Processing configuration (brief section 7: values are configuration, never code).
 *
 * @param businessZone  where a day starts for the daily limit (A-04: Africa/Cairo)
 * @param requeryDelays when an Unknown payment is asked about again (FR-13: 1, 5 and 15 minutes)
 */
@ConfigurationProperties("paylink.payments")
public record PaymentProperties(String businessZone, List<Duration> requeryDelays) {

    public PaymentProperties {
        businessZone = businessZone == null || businessZone.isBlank() ? "Africa/Cairo" : businessZone;
        requeryDelays = requeryDelays == null || requeryDelays.isEmpty()
                ? List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15))
                : List.copyOf(requeryDelays);
        ZoneId.of(businessZone);
    }

    public ZoneId zone() {
        return ZoneId.of(businessZone);
    }

    /** Delay before the first re-query of a payment that just became Unknown. */
    public Duration firstRequeryDelay() {
        return requeryDelays.get(0);
    }
}
