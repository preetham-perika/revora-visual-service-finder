package com.revora.lens.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record BookingRequest(
        @NotBlank(message = "Service slug is required")
        String serviceSlug,
        String analysisId,
        String detectedIssue,
        @NotBlank(message = "Customer name is required")
        String customerName,
        @NotBlank(message = "Phone number is required")
        @Pattern(regexp = "^[0-9+\\-\\s]{10,15}$", message = "Enter a valid phone number")
        String phone,
        @NotBlank(message = "Hyderabad locality / community is required")
        String locality,
        String preferredSlot,
        String notes
) {
}
