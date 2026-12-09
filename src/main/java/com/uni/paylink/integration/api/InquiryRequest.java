package com.uni.paylink.integration.api;

import java.util.Map;

/** fields = required input fields of the service, e.g. {"meterNumber":"123"} or {"phoneNumber":"0100..."}. */
public record InquiryRequest(BillerCode biller, Map<String, String> fields) {
    public InquiryRequest {
        fields = Map.copyOf(fields);
    }
}
