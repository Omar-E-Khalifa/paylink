package com.uni.paylink.payment.service;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Registers {@link PaymentProperties} and runs the Unknown re-query job on a schedule. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(PaymentProperties.class)
class PaymentConfig {
}
