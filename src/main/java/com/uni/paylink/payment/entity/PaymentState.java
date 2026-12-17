package com.uni.paylink.payment.entity;

/**
 * State pattern: how a payment reacts to a biller outcome depends on the state it is in.
 *
 * <p>{@link PaymentStatus} stays the only table of allowed transitions; a state object decides
 * <em>which</em> allowed transition an outcome means, and every move still goes through the
 * aggregate's {@code transitionTo}/{@code fail}, so the table is checked on each step.
 */
interface PaymentState {

    OutcomeEffect onBillerOutcome(Payment payment, BillerOutcome outcome, TransitionSource source);

    static PaymentState of(PaymentStatus status) {
        return switch (status) {
            case SENT_TO_BILLER -> AwaitingBiller.INSTANCE;
            case UNKNOWN -> AwaitingConfirmation.INSTANCE;
            case COMPLETED, FAILED, REFUNDED, REJECTED -> Finished.INSTANCE;
            case INITIATED, FUNDS_HELD -> NotSent.INSTANCE;
        };
    }

    /** SENT_TO_BILLER: every outcome means something, including silence. */
    final class AwaitingBiller implements PaymentState {

        static final AwaitingBiller INSTANCE = new AwaitingBiller();

        private AwaitingBiller() {
        }

        @Override
        public OutcomeEffect onBillerOutcome(Payment payment, BillerOutcome outcome,
                TransitionSource source) {
            return switch (outcome.kind()) {
                case CONFIRMED -> payment.complete(outcome, source);
                case REFUSED -> payment.refuse(outcome, source);
                case NO_ANSWER -> {
                    payment.transitionTo(PaymentStatus.UNKNOWN, source,
                            "No answer from the biller; the money stays held until it is confirmed");
                    yield OutcomeEffect.KEEP_HOLD;
                }
                case ACCEPTED -> {
                    payment.rememberBillerReference(outcome.billerReference());
                    yield OutcomeEffect.WAIT;
                }
            };
        }
    }

    /** UNKNOWN: only a definite answer moves it; it is never refunded on a guess (US-12). */
    final class AwaitingConfirmation implements PaymentState {

        static final AwaitingConfirmation INSTANCE = new AwaitingConfirmation();

        private AwaitingConfirmation() {
        }

        @Override
        public OutcomeEffect onBillerOutcome(Payment payment, BillerOutcome outcome,
                TransitionSource source) {
            return switch (outcome.kind()) {
                case CONFIRMED -> payment.complete(outcome, source);
                case REFUSED -> payment.refuse(outcome, source);
                case NO_ANSWER, ACCEPTED -> {
                    payment.rememberBillerReference(outcome.billerReference());
                    yield OutcomeEffect.WAIT;
                }
            };
        }
    }

    /** COMPLETED, FAILED, REFUNDED, REJECTED: a late or repeated answer is ignored (HC-06). */
    final class Finished implements PaymentState {

        static final Finished INSTANCE = new Finished();

        private Finished() {
        }

        @Override
        public OutcomeEffect onBillerOutcome(Payment payment, BillerOutcome outcome,
                TransitionSource source) {
            return OutcomeEffect.IGNORED;
        }
    }

    /** INITIATED, FUNDS_HELD: no biller was called, so a biller answer is a programming error. */
    final class NotSent implements PaymentState {

        static final NotSent INSTANCE = new NotSent();

        private NotSent() {
        }

        @Override
        public OutcomeEffect onBillerOutcome(Payment payment, BillerOutcome outcome,
                TransitionSource source) {
            throw new IllegalStateException("Payment " + payment.getReference() + " is "
                    + payment.getStatus() + " and was never sent to a biller");
        }
    }
}
