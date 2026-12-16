package com.uni.paylink.accounts.enums;

/** How much of a customer's identity was checked. Drives the daily limits (A-13). */
public enum VerificationLevel {

    /** Phone/e-mail level. Every customer starts here at registration. */
    BASIC,

    /** National id / documents checked. Required for the higher daily limit. */
    VERIFIED
}
