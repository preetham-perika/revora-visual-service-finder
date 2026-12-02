package com.revora.lens.dto;

import jakarta.validation.constraints.NotBlank;

public record LensChatRequest(
        String analysisId,
        String currentServiceSlug,
        @NotBlank(message = "Message must not be blank")
        String message
) {
}
