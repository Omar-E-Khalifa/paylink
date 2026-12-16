package com.uni.paylink.catalog.exception;

/** US-08: a catalog request breaks a domain rule (code shape, amount range, field definitions). */
public class InvalidCatalogEntryException extends RuntimeException {

    public InvalidCatalogEntryException(String message) {
        super(message);
    }
}
