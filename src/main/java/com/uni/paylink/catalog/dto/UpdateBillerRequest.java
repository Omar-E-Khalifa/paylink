package com.uni.paylink.catalog.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Edit of a biller's display name (US-08). The code is immutable: it selects the adapter. */
public record UpdateBillerRequest(
        @NotBlank @Size(max = 200) String name) {
}
