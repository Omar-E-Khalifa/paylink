package com.uni.paylink.payment.service;

import com.uni.paylink.catalog.dto.BillerServiceView;
import java.util.Map;

/**
 * A bill as a request names it, after the service's input rules were applied: only the
 * service's own fields, every required one present and well formed, and the value that
 * identifies the bill (meter, account or phone number).
 */
record RequestedBill(BillerServiceView service, Map<String, String> fields, String account) {

    RequestedBill {
        fields = Map.copyOf(fields);
    }

    static RequestedBill of(BillerServiceView service, Map<String, String> sentFields) {
        Map<String, String> fields = BillInputRules.knownFields(service, sentFields);
        return new RequestedBill(service, fields, BillInputRules.accountIdentifier(service, fields));
    }
}
