package com.revora.lens.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record VoiceMatchRequest(
        @NotBlank(message = "Please describe or speak your home issue first.")
        @Size(max = 500, message = "Description must be 500 characters or fewer.")
        String query
) {
}
