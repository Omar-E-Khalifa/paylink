package com.uni.paylink.accounts.enums;

/** Whether an identity may use the system at all. */
public enum UserStatus {

    ACTIVE,

    /** Blocked by support or fraud checks; login is refused with the same error as a bad password. */
    BLOCKED
}
