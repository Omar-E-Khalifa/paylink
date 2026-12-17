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
 * @param agentCodeSecret   key that signs the customer's confirmation codes for agent payments
 *                          (A-08); set AGENT_CODE_SECRET outside development
 * @param agentCodeValidity a confirmation code works in the period it was made in and the next
 *                          one, so it lives between one and two of these periods
 */
@ConfigurationProperties("paylink.payments")
public record PaymentProperties(String businessZone, List<Duration> requeryDelays, Duration callbackWait,
        String agentCodeSecret, Duration agentCodeValidity) {

    public PaymentProperties {
        businessZone = businessZone == null || businessZone.isBlank() ? "Africa/Cairo" : businessZone;
        requeryDelays = requeryDelays == null || requeryDelays.isEmpty()
                ? List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15))
                : List.copyOf(requeryDelays);
        callbackWait = callbackWait == null ? Duration.ofMinutes(5) : callbackWait;
        agentCodeSecret = agentCodeSecret == null || agentCodeSecret.isBlank()
                ? "paylink-local-dev-only-agent-code-key" : agentCodeSecret;
        agentCodeValidity = agentCodeValidity == null ? Duration.ofMinutes(10) : agentCodeValidity;
        ZoneId.of(businessZone);
    }

    public ZoneId zone() {
        return ZoneId.of(businessZone);
    }
}
