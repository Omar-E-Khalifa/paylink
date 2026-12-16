package com.uni.paylink.payment.service;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers {@link PaymentProperties}. */
@Configuration
@EnableConfigurationProperties(PaymentProperties.class)
class PaymentConfig {
}
