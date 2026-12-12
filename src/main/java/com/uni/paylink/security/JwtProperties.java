package com.uni.paylink.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Externalized JWT signing and expiration configuration.
 */
@ConfigurationProperties(prefix = "paylink.security.jwt")
public record JwtProperties(String secret, long expirationSeconds) {
}
