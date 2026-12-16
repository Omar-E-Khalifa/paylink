package com.uni.paylink.security;

/**
 * Interactive actor roles permitted to authenticate via JWT.
 *
 * <p>{@code SYSTEM} is intentionally excluded: the seeded platform user exists only for automated
 * ledger entries and must never authenticate over HTTP.
 */
public enum UserRole {
    CUSTOMER,
    AGENT,
    SUPPORT,
    ADMIN,
    AUDITOR;

    public String authority() {
        return "ROLE_" + name();
    }
}
