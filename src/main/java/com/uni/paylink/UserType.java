package com.uni.paylink;

/**
 * Who an identity in the system is. Shared kernel type: accounts stores it in {@code users},
 * wallet copies it into {@code wallets} (the database keeps the two in sync with a composite
 * foreign key), and security turns it into an authority.
 *
 * <p>The names are stored in the database, so do not rename them after the first migration.
 * The list matches the CHECK constraints widened by {@code V2_1} (AUDITOR comes from A-13).
 */
public enum UserType {

    CUSTOMER,
    AGENT,
    SUPPORT,
    ADMIN,
    AUDITOR,

    /** The PayLink income account. Cannot log in; owns the fee wallet. */
    SYSTEM
}
