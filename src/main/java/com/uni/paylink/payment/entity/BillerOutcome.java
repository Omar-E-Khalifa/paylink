package com.uni.paylink.payment.entity;

import java.util.Objects;

/**
 * What a biller said about a payment, in Payment Processing's own words. The payment service
 * translates the integration module's {@code BillerResult} into this, so the aggregate never
 * imports integration types (ADR-0002).
 *
 * @param kind            confirmed, refused, accepted for later, or no answer at all
 * @param billerReference the biller's own reference, when it gave one
 * @param failureCode     stable code of a refusal, e.g. {@code AMOUNT_EXCEEDS_BILL}
 * @param failureMessage  customer-facing reason of a refusal
 */
public record BillerOutcome(Kind kind, String billerReference, String failureCode, String failureMessage) {

    public enum Kind {
        /** The biller says the bill is paid. */
        CONFIRMED,
        /** The biller says it did not and will not pay the bill. */
        REFUSED,
        /** The biller took the request and will answer later (TopUpNet). */
        ACCEPTED,
        /** No answer: timeout or an error after the request may have arrived. */
        NO_ANSWER
    }

    public BillerOutcome {
        Objects.requireNonNull(kind, "kind");
        if (kind == Kind.REFUSED) {
            Objects.requireNonNull(failureCode, "failureCode");
        }
    }

    public static BillerOutcome confirmed(String billerReference) {
        return new BillerOutcome(Kind.CONFIRMED, billerReference, null, null);
    }

    public static BillerOutcome refused(String failureCode, String failureMessage) {
        return new BillerOutcome(Kind.REFUSED, null, failureCode, failureMessage);
    }

    public static BillerOutcome accepted(String billerReference) {
        return new BillerOutcome(Kind.ACCEPTED, billerReference, null, null);
    }

    public static BillerOutcome noAnswer() {
        return new BillerOutcome(Kind.NO_ANSWER, null, null, null);
    }
}
