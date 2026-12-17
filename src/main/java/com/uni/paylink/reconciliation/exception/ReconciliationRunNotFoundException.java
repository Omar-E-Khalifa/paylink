package com.uni.paylink.reconciliation.exception;

import java.util.UUID;

/** No reconciliation run exists with the requested id. */
public class ReconciliationRunNotFoundException extends RuntimeException {

    public ReconciliationRunNotFoundException(UUID runId) {
        super("Reconciliation run " + runId + " not found");
    }
}
