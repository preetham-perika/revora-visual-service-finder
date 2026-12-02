package com.revora.lens.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "revora")
public record RevoraProperties(
        String siteBaseUrl,
        String redirectMode,
        int autoRedirectSeconds,
        List<String> corsAllowedOrigins,
        GeminiProperties gemini
) {
    public record GeminiProperties(
            String apiKey,
            String model,
            String baseUrl,
            int timeoutSeconds
    ) {
        public boolean isConfigured() {
            return apiKey != null && !apiKey.isBlank();
        }
    }
}
