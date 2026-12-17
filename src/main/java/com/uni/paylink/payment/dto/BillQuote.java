package com.uni.paylink.payment.dto;

import com.uni.paylink.Money;
import java.util.UUID;

/** What the customer would pay, before anything is held (US-09): bill, fee and total. */
public record BillQuote(
        UUID serviceId,
        String billerCode,
        String serviceCode,
        String accountIdentifier,
        Money billAmount,
        Money fee,
        Money totalAmount,
        String billerReference) {
}
