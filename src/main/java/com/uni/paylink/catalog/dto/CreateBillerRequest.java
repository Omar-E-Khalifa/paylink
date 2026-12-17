package com.uni.paylink.catalog.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * New biller (US-08), optionally with its services in the same request. The code is normalized to
 * upper case; the adapter is selected by the biller code, so services can be added later.
 */
public record CreateBillerRequest(
        @NotBlank @Size(max = 30) String code,
        @NotBlank @Size(max = 200) String name,
        @Valid List<CreateBillerServiceRequest> services) {
}
