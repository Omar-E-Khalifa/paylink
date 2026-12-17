package com.uni.paylink.payment.exception;

import java.util.UUID;

/** The service does not exist, or its biller or the service itself is disabled (US-06). */
public class ServiceNotAvailableException extends RuntimeException {

    public ServiceNotAvailableException(UUID serviceId) {
        super("Service " + serviceId + " is not available for payments");
    }
}
