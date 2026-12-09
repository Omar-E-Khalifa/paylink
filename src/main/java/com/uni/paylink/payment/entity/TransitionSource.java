package com.uni.paylink.payment.entity;

/** Who or what caused a status change (used by PaymentStatusHistory, US-15). */
public enum TransitionSource {
    USER, FRAUD_CHECK, WALLET, BILLER_RESPONSE, TIMEOUT, CALLBACK, RETRY, RECONCILIATION, SYSTEM
}
