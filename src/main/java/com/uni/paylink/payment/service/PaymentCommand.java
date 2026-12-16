package com.uni.paylink.payment.service;

/**
 * Command pattern: one piece of scheduled payment work, as an object. The job (the invoker)
 * collects the commands that are due and runs each one on its own, so a failure in one payment
 * is logged and does not stop the others; PaymentService (the receiver) does the work.
 */
interface PaymentCommand {

    /** What the command does, for the log. */
    String describe();

    void execute();
}
