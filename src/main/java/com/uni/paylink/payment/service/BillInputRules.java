package com.uni.paylink.payment.service;

import com.uni.paylink.Money;
import com.uni.paylink.catalog.dto.BillerServiceView;
import com.uni.paylink.catalog.dto.ServiceFieldView;
import com.uni.paylink.payment.exception.InvalidBillRequestException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The input rules a biller service publishes (US-07, US-10): required fields, their format and
 * the amount range. Shared by inquiry and payment so both reject the same input the same way.
 */
final class BillInputRules {

    private BillInputRules() {
    }

    /** The service's own fields only, so stray keys and null values never reach a biller. */
    static Map<String, String> knownFields(BillerServiceView service, Map<String, String> sent) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (ServiceFieldView field : service.fields()) {
            String value = sent == null ? null : sent.get(field.name());
            if (value != null && !value.isBlank()) {
                fields.put(field.name(), value.trim());
            }
        }
        return fields;
    }

    /**
     * Checks every field (US-07: a missing one is named) and returns the first field's value, the
     * identifier of the bill (meter, account or phone number).
     */
    static String accountIdentifier(BillerServiceView service, Map<String, String> fields) {
        for (ServiceFieldView field : service.fields()) {
            String value = fields.get(field.name());
            if (value == null) {
                if (field.required()) {
                    throw new InvalidBillRequestException(field.name(), "is required");
                }
                continue;
            }
            if (field.pattern() != null && !Pattern.matches(field.pattern(), value)) {
                throw new InvalidBillRequestException(field.name(), "has an invalid format");
            }
        }
        return service.fields().stream()
                .map(field -> fields.get(field.name()))
                .filter(Objects::nonNull)
                .findFirst()
                .orElseThrow(() -> new InvalidBillRequestException("fields", "must identify the bill"));
    }

    static void requireInRange(BillerServiceView service, Money amount) {
        if (amount.compareTo(service.minAmount()) < 0 || amount.isGreaterThan(service.maxAmount())) {
            throw new InvalidBillRequestException("amount", "must be between "
                    + service.minAmount().amount() + " and " + service.maxAmount().amount() + " EGP");
        }
    }
}
