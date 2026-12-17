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
 * Edit of a service's display data, limits and fields (US-08). The service code stays unchanged
 * because fee rules and existing payments reference it.
 */
public record UpdateBillerServiceRequest(
        @NotBlank @Size(max = 200) String name,
        @NotNull @DecimalMin("0.01") BigDecimal minAmount,
        @NotNull @DecimalMin("0.01") BigDecimal maxAmount,
        @NotEmpty @Valid List<ServiceFieldRequest> fields) {
}
