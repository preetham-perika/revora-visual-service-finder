package com.revora.lens.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record VisionClassificationResult(
        AnalysisStatus status,
        String serviceSlug,
        List<String> alternativeSlugs,
        String detectedIssue,
        List<String> detectedIssues,
        String visualSummary,
        String severity,
        double confidence,
        boolean dangerous,
        List<String> clarifyingQuestions,
        String recommendedAction,
        String safetyTip,
        String matchReason
) {
}
