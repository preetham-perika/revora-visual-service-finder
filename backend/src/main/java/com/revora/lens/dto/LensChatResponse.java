package com.revora.lens.dto;

import java.util.List;

public record LensChatResponse(
        String reply,
        String suggestedServiceSlug,
        String suggestedServiceName,
        String redirectPath,
        String externalUrl,
        List<String> quickPrompts
) {
}
