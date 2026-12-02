package com.revora.lens.dto;

import java.util.List;

public record VisionClassificationResult(
        String serviceSlug,
        List<String> alternativeSlugs,
        String detectedIssue,
        String visualSummary,
        String severity,
        double confidence,
        boolean needsClarification,
        String clarifyingQuestion,
        String recommendedAction,
        String safetyTip,
        String matchReason
) {
}
