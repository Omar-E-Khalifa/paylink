package com.uni.paylink.catalog.dto;

import com.uni.paylink.Money;
import java.util.List;
import java.util.UUID;

/**
 * A payable service as Payment Processing needs it: who the biller is, the amount range, the
 * fields in display order, and whether new payments are allowed (US-06 to US-08).
 *
 * @param billerCode  the biller code, e.g. {@code ELECTROCO}; selects the adapter
 * @param serviceCode the service code, e.g. {@code ELECTRICITY}; selects the fee rule
 * @param active      false when the biller or the service is disabled
 * @param fields      the service's input fields, in display order
 */
public record BillerServiceView(
        UUID billerId,
        String billerCode,
        String billerName,
        UUID serviceId,
        String serviceCode,
        String serviceName,
        Money minAmount,
        Money maxAmount,
        boolean active,
        List<ServiceFieldView> fields) {

    public BillerServiceView {
        fields = List.copyOf(fields);
    }
}
