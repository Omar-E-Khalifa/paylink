package com.uni.paylink.catalog.exception;

/** US-06/US-07/US-08: a service is unknown, or is disabled and not visible to customers. */
public class UnknownCatalogServiceException extends RuntimeException {

    public UnknownCatalogServiceException(String message) {
        super(message);
    }
}
