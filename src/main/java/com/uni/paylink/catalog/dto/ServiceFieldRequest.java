package com.uni.paylink.catalog.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** One input field of a new or edited biller service (US-07, US-08). */
public record ServiceFieldRequest(
        @NotBlank @Size(max = 50) String name,
        @NotBlank @Size(max = 200) String label,
        boolean required,
        @Size(max = 500) String pattern) {
}
