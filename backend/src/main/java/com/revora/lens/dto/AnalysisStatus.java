package com.revora.lens.dto;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum AnalysisStatus {
    MATCHED,
    UNRELATED_IMAGE,
    ILLUSTRATION_IMAGE,
    UNRELATED_INPUT,
    BLURRY_IMAGE,
    MULTIPLE_ISSUES,
    UNSUPPORTED_SERVICE,
    LOW_CONFIDENCE,
    DANGEROUS_ISSUE,
    AI_FAILURE;

    @JsonCreator
    public static AnalysisStatus fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return AnalysisStatus.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
