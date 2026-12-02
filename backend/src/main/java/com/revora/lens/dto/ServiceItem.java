package com.revora.lens.dto;

import java.util.List;

public record ServiceItem(
        String id,
        String slug,
        String name,
        String pillar,
        String tagline,
        String description,
        int startingPriceInr,
        String estimatedDuration,
        String redirectPath,
        String externalUrl,
        List<String> keywords,
        List<String> commonIssues,
        List<String> inclusions
) {
}
