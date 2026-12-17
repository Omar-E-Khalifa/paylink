package com.uni.paylink.catalog.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/**
 * A service added to a biller (US-08): its immutable code, display name, allowed bill range and
 * at least one input field. The code is shared with fees configuration, so it is normalized and
 * unique within the biller.
 */
public record CreateBillerServiceRequest(
        @NotBlank @Size(max = 30) String code,
        @NotBlank @Size(max = 200) String name,
        @NotNull @DecimalMin("0.01") BigDecimal minAmount,
        @NotNull @DecimalMin("0.01") BigDecimal maxAmount,
        @NotEmpty @Valid List<ServiceFieldRequest> fields) {
}
