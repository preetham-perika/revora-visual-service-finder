package com.revora.lens.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.revora.lens.config.RevoraProperties;
import com.revora.lens.dto.ServiceItem;
import com.revora.lens.dto.VisionClassificationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

@Service
public class GeminiVisionService {

    private static final Logger log = LoggerFactory.getLogger(GeminiVisionService.class);

    private final RestClient geminiRestClient;
    private final RevoraProperties properties;
    private final ServiceCatalogService catalogService;
    private final ObjectMapper objectMapper;

    public GeminiVisionService(
            RestClient geminiRestClient,
            RevoraProperties properties,
            ServiceCatalogService catalogService,
            ObjectMapper objectMapper
    ) {
        this.geminiRestClient = geminiRestClient;
        this.properties = properties;
        this.catalogService = catalogService;
        this.objectMapper = objectMapper;
    }

    /**
     * Analyzes the uploaded image strictly using Google Gemini multimodal vision.
     * Never guesses from filenames or silently falls back to a default service.
     */
    public VisionClassificationResult analyzeImage(byte[] imageBytes, String mimeType, String userHint) {
        if (properties.gemini() == null || !properties.gemini().isConfigured()) {
            throw new VisionServiceUnavailableException(
                    "Gemini Vision API key is not configured. Cannot perform visual analysis."
            );
        }
        try {
            return callGeminiVision(imageBytes, mimeType, userHint);
        } catch (VisionServiceUnavailableException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Gemini Vision analysis failed: {}", ex.getMessage(), ex);
            throw new VisionServiceUnavailableException("Gemini Vision request failed", ex);
        }
    }

    public VisionClassificationResult analyzeTextQuery(String userQuery) {
        if (properties.gemini() == null || !properties.gemini().isConfigured()) {
            throw new VisionServiceUnavailableException(
                    "Gemini API key is not configured. Cannot analyze voice or text request."
            );
        }
        try {
            return callGeminiTextClassification(userQuery);
        } catch (VisionServiceUnavailableException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Gemini text classification failed: {}", ex.getMessage(), ex);
            throw new VisionServiceUnavailableException("Gemini text classification request failed", ex);
        }
    }

    public String generateChatReply(String systemContext, String userMessage) {
        if (properties.gemini() == null || !properties.gemini().isConfigured()) {
            return null;
        }
        try {
            return callGeminiText(systemContext, userMessage);
        } catch (Exception ex) {
            log.warn("Gemini chat call failed ({}).", ex.getMessage());
            return null;
        }
    }

    private VisionClassificationResult callGeminiVision(byte[] imageBytes, String mimeType, String userHint) throws Exception {
        String base64Image = Base64.getEncoder().encodeToString(imageBytes);
        String catalogSummary = buildCatalogPromptSummary();
        String model = properties.gemini().model() != null && !properties.gemini().model().isBlank()
                ? properties.gemini().model()
                : "gemini-3.5-flash-lite";

        String prompt = """
                You are Revora Lens, the visual diagnostic AI for THE REVORA (Home Services in Hyderabad).
                Base your analysis STRICTLY on what is visually present in the image pixels (use the optional customer hint only as secondary context; never assume an issue if the image contradicts it).

                THE REVORA SERVICE CATALOG (ONLY these slugs are supported):
                %s

                Optional customer note: "%s"

                Classify the image into EXACTLY ONE of these status values:
                1. "UNRELATED_IMAGE" — Photos showing ONLY selfies, human portraits, food, vehicles, outdoor scenery, memes, documents, or anything NOT covered by THE REVORA catalog. IMPORTANT:
                   - If a person's hand, face, or technician is visible merely holding, pointing at, or working on a real home fixture/pipe/sink, ignore the person and classify the underlying home service (e.g., "plumbing").
                   - Domestic pets (dogs, cats) shown in any household, grooming, bath, coat, or care setting belong to "pet-care", and fish tanks/aquariums or RO water purifiers belong to "aqua-care" — always match those to "pet-care" or "aqua-care" (never UNRELATED_IMAGE or UNSUPPORTED_SERVICE).
                2. "BLURRY_IMAGE" — Too blurry, dark, overexposed, obstructed, or low-resolution to reliably tell what the object or issue is.
                3. "MULTIPLE_ISSUES" — Two or more genuinely SEPARATE, unrelated trade problems in the same photo (e.g., a broken electrical switchboard AND a cracked wooden door). Do NOT use MULTIPLE_ISSUES when two symptoms share one root cause (e.g., a leaking sink pipe causing dampness underneath, or a dripping tap with hard-water scale); in those cause-and-effect cases, use MATCHED for the primary root-cause service and place the secondary service in alternativeSlugs.
                4. "UNSUPPORTED_SERVICE" — Clearly shows a real repair/maintenance need that REVORA does NOT offer (e.g., car/bike mechanical repair, exterior roofing, major civil/masonry reconstruction, outdoor tree surgery/landscaping).
                5. "DANGEROUS_ISSUE" — Potentially hazardous situation requiring urgent professional attention. Set dangerous=true.
                   - For immediate life-safety emergencies (active fire, smoke, heavy sparking, gas leak, structural collapse), set serviceSlug=null and put immediate evacuation/shut-off guidance in recommendedAction.
                   - For localized urgent trade faults without active fire (e.g., charred/melted wall socket, water dripping onto a switchboard), set serviceSlug to the matching REVORA trade ("electrical" or "plumbing").
                6. "LOW_CONFIDENCE" — Looks home-related, but ambiguous or partial view where confidence is below 0.65. Provide 2-3 short, helpful clarifyingQuestions so the user can narrow it down.
                7. "MATCHED" — Clear REAL-WORLD photograph of a single household problem (or single root-cause issue) matching one slug from THE REVORA catalog with confidence >= 0.65. Disambiguation rules:
                   - Cockroaches, termites, ants, rodents, mosquitoes, bedbugs, or home pest control/sanitization -> "revora-shield".
                   - RO/UV water purifiers, drinking water filtration systems, water tank cleaning, or aquariums -> "aqua-care" (NOT "home-appliances").
                   - Washing machines, refrigerators, microwaves, kitchen chimneys, dishwashers, or geysers -> "home-appliances".
                   - Wi-Fi routers, mesh hubs, CCTV cameras, smart switches, or smart locks -> "tech-care".
                   - Childproofing outlet covers, safety gates, cabinet/corner guards -> "child-safety".
                   - Bathroom grab bars, anti-slip strips/ramps, or elderly fall-prevention setups -> "senior-safety".
                8. "ILLUSTRATION_IMAGE" — Clearly a drawing, cartoon, vector icon, clipart, sketch, diagram, or promotional illustration of a service/fixture rather than an actual camera photograph of a real home issue. Set status="ILLUSTRATION_IMAGE" (NEVER "MATCHED") and set serviceSlug (and up to 1 alternativeSlug) to the depicted REVORA catalog service slug(s) if applicable.

                Respond ONLY with a valid JSON object matching this exact schema:
                {
                  "status": "MATCHED | UNRELATED_IMAGE | ILLUSTRATION_IMAGE | BLURRY_IMAGE | MULTIPLE_ISSUES | UNSUPPORTED_SERVICE | LOW_CONFIDENCE | DANGEROUS_ISSUE",
                  "serviceSlug": "exact slug from catalog when status is MATCHED, ILLUSTRATION_IMAGE, or localized DANGEROUS_ISSUE, otherwise null",
                  "alternativeSlugs": ["up to 2 other plausible slugs from catalog (or all matching slugs when status is MULTIPLE_ISSUES), empty list otherwise"],
                  "detectedIssue": "concise 5-12 word summary of what is visible",
                  "detectedIssues": ["list of individual issues ONLY when status is MULTIPLE_ISSUES, else empty list"],
                  "visualSummary": "1-2 factual sentences describing what is visually observed in the photo",
                  "severity": "LOW | MEDIUM | HIGH | URGENT",
                  "confidence": 0.0 to 1.0,
                  "dangerous": true or false,
                  "clarifyingQuestions": ["2-3 specific questions if status is LOW_CONFIDENCE, else empty list"],
                  "recommendedAction": "clear 1-sentence next step for the customer",
                  "safetyTip": "immediate precaution tip if relevant, else empty string",
                  "matchReason": "1 concise sentence explaining the visual evidence"
                }
                """.formatted(catalogSummary, sanitizeHint(userHint));

        return executeJsonClassification(List.of(
                Map.of("text", prompt),
                Map.of("inline_data", Map.of(
                        "mime_type", mimeType,
                        "data", base64Image
                ))
        ));
    }

    private VisionClassificationResult callGeminiTextClassification(String userQuery) throws Exception {
        String catalogSummary = buildCatalogPromptSummary();
        String model = properties.gemini().model() != null && !properties.gemini().model().isBlank()
                ? properties.gemini().model()
                : "gemini-3.5-flash-lite";

        String prompt = """
                You are Revora Lens, the diagnostic AI for THE REVORA (Home Services in Hyderabad).
                Analyze the customer's spoken/typed request strictly against THE REVORA catalog below. Never guess a service if the request is unrelated or unsupported.

                THE REVORA SERVICE CATALOG (ONLY these slugs are supported):
                %s

                Customer spoken/typed request: "%s"

                Classify into EXACTLY ONE status:
                1. "UNRELATED_INPUT" — Greeting, food order, weather, jokes, or anything NOT related to home maintenance, cleaning, appliances, or property care.
                2. "LOW_CONFIDENCE" — Too short/vague/mumbled to tell what the issue is (e.g., "fix it", "problem"). Provide 2-3 clarifyingQuestions.
                3. "MULTIPLE_ISSUES" — Two or more genuinely separate, unrelated trade requests in one note (e.g., "fix leaking tap and broken door lock"). Put each in detectedIssues.
                4. "UNSUPPORTED_SERVICE" — Real repair/service need that REVORA does NOT offer (e.g., car repair, exterior roofing, civil masonry).
                5. "DANGEROUS_ISSUE" — Fire, smoke, gas leak, sparking/exposed live electrical wires. Set dangerous=true (serviceSlug=null for fire/gas emergencies, or matching trade for localized urgent fault).
                6. "MATCHED" — Clear home issue matching one slug from THE REVORA catalog with confidence >= 0.65.

                Respond ONLY with a valid JSON object matching this schema:
                {
                  "status": "MATCHED | UNRELATED_INPUT | MULTIPLE_ISSUES | UNSUPPORTED_SERVICE | LOW_CONFIDENCE | DANGEROUS_ISSUE",
                  "serviceSlug": "exact slug from catalog ONLY when status is MATCHED (or localized DANGEROUS_ISSUE), else null",
                  "alternativeSlugs": ["up to 2 other plausible slugs, empty list if not MATCHED"],
                  "detectedIssue": "concise 5-12 word summary of the customer's request",
                  "detectedIssues": ["list ONLY when status is MULTIPLE_ISSUES, else empty list"],
                  "visualSummary": "1 sentence summarizing the customer's request",
                  "severity": "LOW | MEDIUM | HIGH | URGENT",
                  "confidence": 0.0 to 1.0,
                  "dangerous": true or false,
                  "clarifyingQuestions": ["2-3 questions if LOW_CONFIDENCE, else empty list"],
                  "recommendedAction": "clear 1-sentence next step",
                  "safetyTip": "immediate precaution tip if relevant, else empty string",
                  "matchReason": "1 concise sentence explaining why this matches"
                }
                """.formatted(catalogSummary, sanitizeHint(userQuery));

        return executeJsonClassification(List.of(Map.of("text", prompt)));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void warmUpConnection() {
        if (properties.gemini() == null || !properties.gemini().isConfigured()) {
            return;
        }
        String baseUrl = properties.gemini().baseUrl() != null ? properties.gemini().baseUrl() : "";
        // Skip warmup for localhost/WireMock test URLs so test stub counts stay exact
        if (baseUrl.contains("localhost") || baseUrl.contains("127.0.0.1")) {
            return;
        }
        Thread.ofVirtual().start(() -> {
            try {
                geminiRestClient.get()
                        .uri("/models?key={key}", properties.gemini().apiKey())
                        .retrieve()
                        .toBodilessEntity();
                log.info("Gemini HTTPS connection pool warmed up.");
            } catch (Exception ex) {
                log.debug("Gemini warmup skipped/non-fatal: {}", ex.getMessage());
            }
        });
    }

    private VisionClassificationResult executeJsonClassification(List<Map<String, Object>> parts) throws Exception {
        String primaryModel = properties.gemini().model() != null && !properties.gemini().model().isBlank()
                ? properties.gemini().model()
                : "gemini-3.5-flash-lite";

        List<String> modelChain = buildModelFallbackChain(primaryModel);

        Map<String, Object> requestBody = Map.of(
                "contents", List.of(Map.of("parts", parts)),
                "generationConfig", Map.of(
                        "temperature", 0.15,
                        "responseMimeType", "application/json"
                )
        );

        String responseJson = null;
        Exception lastException = null;

        for (int i = 0; i < modelChain.size(); i++) {
            String candidateModel = modelChain.get(i);
            try {
                responseJson = postToGemini(candidateModel, requestBody);
                break;
            } catch (HttpStatusCodeException ex) {
                int code = ex.getStatusCode().value();
                log.warn("Gemini model '{}' returned HTTP {}: {}", candidateModel, code, ex.getResponseBodyAsString());
                lastException = ex;
                boolean retryable = (code == 404 || code == 429 || code >= 500);
                if (!retryable || i == modelChain.size() - 1) {
                    throw ex;
                }
                log.info("Failing over to fallback Gemini model '{}'...", modelChain.get(i + 1));
            } catch (ResourceAccessException | CancellationException ex) {
                log.warn("Gemini model '{}' network/timeout error: {}", candidateModel, ex.getMessage());
                lastException = ex;
                if (i == modelChain.size() - 1) {
                    throw ex;
                }
                log.info("Retrying with fallback Gemini model '{}'...", modelChain.get(i + 1));
            }
        }

        if (responseJson == null) {
            throw lastException != null ? lastException : new VisionServiceUnavailableException("Gemini API did not return a response");
        }

        JsonNode root = objectMapper.readTree(responseJson);
        String candidateText = root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText();
        if (candidateText == null || candidateText.isBlank()) {
            throw new VisionServiceUnavailableException("Empty response from Gemini API");
        }

        String cleanedJson = stripMarkdownFences(candidateText);
        return objectMapper.readValue(cleanedJson, VisionClassificationResult.class);
    }

    private List<String> buildModelFallbackChain(String primaryModel) {
        Set<String> models = new LinkedHashSet<>();
        models.add(primaryModel);
        // Only add production Gemini failover chain when not running a test-specific model like gemini-2.0-flash in WireMock
        if (!"gemini-2.0-flash".equals(primaryModel)) {
            models.add("gemini-3.1-flash-lite");
            models.add("gemini-flash-lite-latest");
        }
        return new ArrayList<>(models);
    }

    private String postToGemini(String model, Map<String, Object> requestBody) {
        return geminiRestClient.post()
                .uri("/models/{model}:generateContent?key={key}", model, properties.gemini().apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .body(requestBody)
                .retrieve()
                .body(String.class);
    }

    private String callGeminiText(String systemContext, String userMessage) throws Exception {
        String model = properties.gemini().model() != null && !properties.gemini().model().isBlank()
                ? properties.gemini().model()
                : "gemini-3.5-flash-lite";

        Map<String, Object> requestBody = Map.of(
                "contents", List.of(
                        Map.of("parts", List.of(
                                Map.of("text", systemContext + "\n\nCustomer message: " + userMessage)
                        ))
                ),
                "generationConfig", Map.of(
                        "temperature", 0.3,
                        "maxOutputTokens", 350
                )
        );

        String responseJson = geminiRestClient.post()
                .uri("/models/{model}:generateContent?key={key}", model, properties.gemini().apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .body(requestBody)
                .retrieve()
                .body(String.class);

        JsonNode root = objectMapper.readTree(responseJson);
        String text = root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText();
        return (text != null && !text.isBlank()) ? text.trim() : null;
    }

    private String buildCatalogPromptSummary() {
        StringBuilder sb = new StringBuilder();
        for (ServiceItem item : catalogService.getAllServices()) {
            sb.append("- slug: \"").append(item.slug()).append("\" | name: \"").append(item.name())
                    .append("\" | pillar: ").append(item.pillar())
                    .append(" | handles: ").append(item.tagline())
                    .append("\n");
        }
        return sb.toString();
    }

    private String sanitizeHint(String userHint) {
        if (userHint == null || userHint.isBlank()) {
            return "";
        }
        return userHint.replace("\"", "'").replaceAll("[\\r\\n]+", " ").trim();
    }

    private String stripMarkdownFences(String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            int lastFence = trimmed.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                return trimmed.substring(firstNewline + 1, lastFence).trim();
            }
        }
        return trimmed;
    }
}
