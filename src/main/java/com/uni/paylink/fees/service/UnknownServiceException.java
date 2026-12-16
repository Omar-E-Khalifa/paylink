package com.uni.paylink.fees.service;

/** No fee rule for this service code. */
public class UnknownServiceException extends RuntimeException {

    public UnknownServiceException(String serviceCode) {
        super("No fee rule for service " + serviceCode);
    }
}
