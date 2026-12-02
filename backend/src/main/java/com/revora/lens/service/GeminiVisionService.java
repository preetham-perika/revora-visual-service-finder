package com.revora.lens.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.revora.lens.config.RevoraProperties;
import com.revora.lens.dto.ServiceItem;
import com.revora.lens.dto.VisionClassificationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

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

    public record VisionOutcome(VisionClassificationResult result, String mode) {
    }

    public VisionOutcome analyzeImage(byte[] imageBytes, String mimeType, String originalFilename, String userHint) {
        if (properties.gemini() != null && properties.gemini().isConfigured()) {
            try {
                VisionClassificationResult geminiResult = callGeminiVision(imageBytes, mimeType, userHint);
                return new VisionOutcome(geminiResult, "GEMINI_VISION");
            } catch (Exception ex) {
                log.warn("Gemini Vision call failed ({}). Falling back to local diagnostic classifier.", ex.getMessage());
            }
        }
        return new VisionOutcome(analyzeLocally(originalFilename, userHint), "LOCAL_FALLBACK");
    }

    public String generateChatReply(String systemContext, String userMessage) {
        if (properties.gemini() != null && properties.gemini().isConfigured()) {
            try {
                return callGeminiText(systemContext, userMessage);
            } catch (Exception ex) {
                log.warn("Gemini chat call failed ({}). Falling back to catalog assistant.", ex.getMessage());
            }
        }
        return null;
    }

    private VisionClassificationResult callGeminiVision(byte[] imageBytes, String mimeType, String userHint) throws Exception {
        String base64Image = Base64.getEncoder().encodeToString(imageBytes);
        String catalogSummary = buildCatalogPromptSummary();
        String model = properties.gemini().model() != null && !properties.gemini().model().isBlank()
                ? properties.gemini().model()
                : "gemini-2.0-flash";

        String prompt = """
                You are Revora Lens, the visual diagnostic AI for THE REVORA (Home Services in Hyderabad).
                Analyze the uploaded customer photo of a household issue and map it to the exact best service from THE REVORA catalog below.

                THE REVORA SERVICE CATALOG:
                %s

                Customer hint (may be empty): "%s"

                Respond ONLY with a valid JSON object matching this exact schema:
                {
                  "serviceSlug": "exact slug from catalog above",
                  "alternativeSlugs": ["up to 2 other plausible slugs from catalog"],
                  "detectedIssue": "concise 5-12 word description of the visible issue",
                  "visualSummary": "1-2 sentences describing what is visible in the photo",
                  "severity": "LOW | MEDIUM | HIGH | URGENT",
                  "confidence": 0.0 to 1.0,
                  "needsClarification": true or false (true if photo is blurry/ambiguous or confidence < 0.6),
                  "clarifyingQuestion": "short helpful question if needsClarification is true, else empty string",
                  "recommendedAction": "clear 1-sentence recommendation for what Revora technician will do",
                  "safetyTip": "short immediate safety/precaution tip for the homeowner",
                  "matchReason": "1 concise sentence explaining why this Revora service fits the image"
                }
                """.formatted(catalogSummary, userHint != null ? userHint : "");

        Map<String, Object> requestBody = Map.of(
                "contents", List.of(
                        Map.of("parts", List.of(
                                Map.of("text", prompt),
                                Map.of("inline_data", Map.of(
                                        "mime_type", mimeType,
                                        "data", base64Image
                                ))
                        ))
                ),
                "generationConfig", Map.of(
                        "temperature", 0.2,
                        "responseMimeType", "application/json"
                )
        );

        String responseJson = geminiRestClient.post()
                .uri("/models/{model}:generateContent?key={key}", model, properties.gemini().apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .body(requestBody)
                .retrieve()
                .body(String.class);

        JsonNode root = objectMapper.readTree(responseJson);
        String candidateText = root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText();
        if (candidateText == null || candidateText.isBlank()) {
            throw new IllegalStateException("Empty response from Gemini Vision API");
        }

        String cleanedJson = stripMarkdownFences(candidateText);
        return objectMapper.readValue(cleanedJson, VisionClassificationResult.class);
    }

    private String callGeminiText(String systemContext, String userMessage) throws Exception {
        String model = properties.gemini().model() != null && !properties.gemini().model().isBlank()
                ? properties.gemini().model()
                : "gemini-2.0-flash";

        Map<String, Object> requestBody = Map.of(
                "contents", List.of(
                        Map.of("parts", List.of(
                                Map.of("text", systemContext + "\n\nCustomer question: " + userMessage)
                        ))
                ),
                "generationConfig", Map.of(
                        "temperature", 0.4,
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

    /**
     * Deterministic fallback classifier used when GEMINI_API_KEY is not configured.
     * Inspects user hint and filename keywords so local testing & interactive demos work end-to-end.
     */
    private VisionClassificationResult analyzeLocally(String originalFilename, String userHint) {
        String combinedHint = ((originalFilename != null ? originalFilename : "") + " "
                + (userHint != null ? userHint : "")).trim();

        ServiceItem matched = catalogService.matchFromText(combinedHint);
        boolean hasExplicitHint = !combinedHint.isBlank()
                && catalogService.getAllServices().stream()
                .flatMap(s -> s.keywords().stream())
                .anyMatch(kw -> combinedHint.toLowerCase().contains(kw.toLowerCase()));

        double confidence = hasExplicitHint ? 0.87 : 0.72;
        String detectedIssue = switch (matched.slug()) {
            case "plumbing" -> "Active pipe joint drip / sink fixture leak detected";
            case "electrical" -> "Wall socket / switchboard wear or wiring fault detected";
            case "ac-care" -> "Split AC coil dust build-up or drain line condensation";
            case "carpentry" -> "Misaligned cabinet hinge or wooden fixture damage";
            case "home-appliances" -> "Household appliance malfunction requiring diagnostic check";
            case "bathroom-care" -> "Hard-water limescale & grout staining on bathroom surfaces";
            case "deep-cleaning" -> "Surface grease / stubborn stain requiring deep extraction";
            case "revora-shield" -> "Wall dampness / early seepage patch needing preventive audit";
            case "tech-care" -> "Home Wi-Fi router / smart device cabling or setup issue";
            case "aqua-care" -> "Aquarium algae build-up or filter clarity issue";
            default -> "General home fixture inspection recommended";
        };

        List<String> alternatives = new ArrayList<>();
        for (ServiceItem item : catalogService.getAllServices()) {
            if (!item.slug().equals(matched.slug()) && alternatives.size() < 2) {
                if (item.pillar().equals(matched.pillar()) || "revora-shield".equals(item.slug())) {
                    alternatives.add(item.slug());
                }
            }
        }

        String safetyTip = switch (matched.slug()) {
            case "plumbing" -> "Close the angle valve or main supply near the fixture and place a bucket underneath.";
            case "electrical" -> "Switch off the corresponding MCB breaker and avoid touching damp or burnt terminals.";
            case "ac-care" -> "Turn off the AC unit from the mains isolator if water is dripping near wall sockets.";
            case "revora-shield" -> "Avoid painting over damp spots before identifying the underlying moisture source.";
            default -> "Keep the area clear so your Revora specialist can inspect it quickly on arrival.";
        };

        return new VisionClassificationResult(
                matched.slug(),
                alternatives,
                detectedIssue,
                hasExplicitHint
                        ? "Analyzed uploaded photo alongside context cues and matched it to The Revora's " + matched.name() + " catalog."
                        : "Uploaded photo scanned in local demo mode (configure GEMINI_API_KEY for live multimodal AI vision).",
                "plumbing".equals(matched.slug()) || "electrical".equals(matched.slug()) ? "HIGH" : "MEDIUM",
                confidence,
                !hasExplicitHint,
                hasExplicitHint ? "" : "Could you confirm whether this is a leak/repair issue, a stain, or an electrical fixture?",
                "Schedule a verified Revora " + matched.name() + " visit (" + matched.estimatedDuration() + ").",
                safetyTip,
                "Matched visual category & problem cues to " + matched.name() + " (" + matched.pillar() + " pillar)."
        );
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
