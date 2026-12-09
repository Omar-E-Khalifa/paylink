package com.uni.paylink.mock.common;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * How the mock misbehaves right now. Changed with POST /admin/mode, cleared with POST /admin/reset.
 * Unknown keys and unknown failure codes are refused, so a typo never silently does nothing.
 */
public final class Mode {

    private final Set<String> failureCodes;
    private final boolean asyncCallbacks;

    private volatile long delayMs = -1;          // -1 = the biller's normal speed
    private volatile boolean down;               // answer 503 to everything except /admin
    private volatile String failWith;            // biller error code for every payment
    private volatile boolean duplicateCallback;  // TopUpNet only: send the callback twice
    private volatile long callbackDelayMs = -1;  // TopUpNet only: -1 = default

    public Mode(Set<String> failureCodes, boolean asyncCallbacks) {
        this.failureCodes = new TreeSet<>(failureCodes);
        this.asyncCallbacks = asyncCallbacks;
    }

    public synchronized void update(Map<String, String> changes) {
        for (Map.Entry<String, String> e : changes.entrySet()) {
            String v = e.getValue();
            switch (e.getKey()) {
                case "delayMs" -> delayMs = v == null ? -1 : nonNegative(v, "delayMs");
                case "down" -> down = bool(v, "down");
                case "failWith" -> failWith = failureCode(v);
                case "duplicateCallback" -> {
                    requireAsync("duplicateCallback");
                    duplicateCallback = bool(v, "duplicateCallback");
                }
                case "callbackDelayMs" -> {
                    requireAsync("callbackDelayMs");
                    callbackDelayMs = v == null ? -1 : nonNegative(v, "callbackDelayMs");
                }
                default -> throw new IllegalArgumentException("Unknown mode key: " + e.getKey());
            }
        }
    }

    public synchronized void reset() {
        delayMs = -1;
        down = false;
        failWith = null;
        duplicateCallback = false;
        callbackDelayMs = -1;
    }

    public long delayMs() {
        return delayMs;
    }

    public boolean isDown() {
        return down;
    }

    public String failWith() {
        return failWith;
    }

    public boolean duplicateCallback() {
        return duplicateCallback;
    }

    public long callbackDelayMs() {
        return callbackDelayMs;
    }

    public String toJson() {
        String base = Json.obj("delayMs", delayMs < 0 ? null : delayMs, "down", down,
                "failWith", failWith, "allowedFailWith", String.join(",", failureCodes));
        if (!asyncCallbacks) {
            return base;
        }
        return base.substring(0, base.length() - 1) + ","
                + Json.obj("duplicateCallback", duplicateCallback,
                        "callbackDelayMs", callbackDelayMs < 0 ? null : callbackDelayMs).substring(1);
    }

    private String failureCode(String v) {
        if (v == null || v.isBlank()) {
            return null;
        }
        if (!failureCodes.contains(v)) {
            throw new IllegalArgumentException("failWith must be one of " + failureCodes);
        }
        return v;
    }

    private void requireAsync(String key) {
        if (!asyncCallbacks) {
            throw new IllegalArgumentException(key + " only applies to TopUpNet");
        }
    }

    private static long nonNegative(String v, String key) {
        try {
            long n = Long.parseLong(v);
            if (n >= 0) {
                return n;
            }
        } catch (NumberFormatException ignored) {
            // fall through
        }
        throw new IllegalArgumentException(key + " must be a whole number >= 0");
    }

    private static boolean bool(String v, String key) {
        if ("true".equals(v) || "false".equals(v)) {
            return Boolean.parseBoolean(v);
        }
        throw new IllegalArgumentException(key + " must be true or false");
    }
}
