package com.revora.lens.dto;

import java.time.Instant;
import java.util.List;

public record ImageAnalysisResponse(
        String analysisId,
        AnalysisStatus status,
        String customerMessage,
        String analysisMode,
        String detectedIssue,
        List<String> detectedIssues,
        String visualSummary,
        String severity,
        double confidence,
        boolean dangerous,
        boolean needsClarification,
        List<String> clarifyingQuestions,
        String recommendedAction,
        String safetyTip,
        ServiceMatch matchedService,
        List<ServiceMatch> alternativeServices,
        RedirectTarget redirectTarget,
        Instant analyzedAt
) {
    public record ServiceMatch(
            String id,
            String slug,
            String name,
            String pillar,
            String tagline,
            String description,
            int startingPriceInr,
            String estimatedDuration,
            double matchScore,
            String matchReason,
            String redirectPath,
            String externalUrl,
            List<String> inclusions
    ) {
    }

    public record RedirectTarget(
            String mode,
            String internalPath,
            String externalUrl,
            int autoRedirectSeconds
    ) {
    }
}
