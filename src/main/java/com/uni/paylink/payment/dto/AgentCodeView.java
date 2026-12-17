package com.uni.paylink.payment.dto;

import java.time.Instant;

/**
 * The confirmation code a customer gives an agent (A-08). It confirms one bill and one amount
 * for this customer, and stops working at {@code expiresAt}.
 */
public record AgentCodeView(String code, Instant expiresAt) {
}
