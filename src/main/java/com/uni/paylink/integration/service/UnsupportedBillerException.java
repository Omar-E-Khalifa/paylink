package com.uni.paylink.integration.service;

import com.uni.paylink.integration.dto.BillerCode;

public class UnsupportedBillerException extends RuntimeException {
    public UnsupportedBillerException(BillerCode code) {
        super("No adapter registered for biller " + code);
    }
}
