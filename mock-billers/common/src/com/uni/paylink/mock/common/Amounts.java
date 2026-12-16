package com.uni.paylink.mock.common;

import java.math.BigDecimal;

/** Exact EGP amounts with 2 decimals. Never floating point (brief section 2.6). */
public final class Amounts {

    private Amounts() {
    }

    public static BigDecimal parse(String text, String field) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Missing field " + field);
        }
        BigDecimal value;
        try {
            value = new BigDecimal(text.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + " is not a number: " + text);
        }
        if (value.signum() <= 0 || value.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(field + " must be > 0 with at most 2 decimals");
        }
        return value.setScale(2);
    }
}
