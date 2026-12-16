package com.uni.paylink.catalog.exception;

/** US-08: a biller code/name or a service code already exists in the catalog. */
public class DuplicateCatalogEntryException extends RuntimeException {

    public DuplicateCatalogEntryException(String message) {
        super(message);
    }
}
