package com.uni.paylink.wallet.service;

/**
 * Thrown when a settlement cannot be applied to the hold it claims to settle: the fee exceeds the
 * amount that was held, or the agent the commission points at is not an agent.
 */
public class InvalidSettlementException extends WalletException {

    public InvalidSettlementException(String message) {
        super(message);
    }
}
