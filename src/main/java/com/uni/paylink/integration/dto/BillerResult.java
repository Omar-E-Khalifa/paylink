package com.uni.paylink.integration.dto;

public record BillerResult(BillerStatus status, String billerReference, FailureReason reason, String rawCode) {

    public static BillerResult success(String billerReference) {
        return new BillerResult(BillerStatus.SUCCESS, billerReference, null, null);
    }

    public static BillerResult failed(FailureReason reason, String rawCode) {
        return new BillerResult(BillerStatus.FAILED, null, reason, rawCode);
    }

    public static BillerResult pending(String billerReference) {
        return new BillerResult(BillerStatus.PENDING, billerReference, null, null);
    }

    public static BillerResult timeout() {
        return new BillerResult(BillerStatus.TIMEOUT, null, null, null);
    }
}
