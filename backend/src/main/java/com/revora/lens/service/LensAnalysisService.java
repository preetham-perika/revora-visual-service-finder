package com.revora.lens.service;

import com.revora.lens.config.RevoraProperties;
import com.revora.lens.dto.AnalysisStatus;
import com.revora.lens.dto.ImageAnalysisResponse;
import com.revora.lens.dto.ImageAnalysisResponse.RedirectTarget;
import com.revora.lens.dto.ImageAnalysisResponse.ServiceMatch;
import com.revora.lens.dto.ServiceItem;
import com.revora.lens.dto.VisionClassificationResult;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class LensAnalysisService {

    public static final double CONFIDENCE_THRESHOLD = 0.65;

    public static final String MSG_UNRELATED =
            "This image doesn't appear to show a home maintenance or care-related issue. Please upload a relevant image.";
    public static final String MSG_ILLUSTRATION =
            "This looks like an illustration or graphic rather than a real photo. Please upload a real photo of the issue for accurate diagnosis, or choose a depicted service below.";
    public static final String MSG_UNRELATED_INPUT =
            "This doesn't appear to be a home maintenance or care-related request. Please describe a home issue or upload a photo.";
    public static final String MSG_BLURRY =
            "We couldn't clearly identify the issue. Please upload a clearer picture with adequate lighting.";
    public static final String MSG_MULTIPLE =
            "We've detected multiple possible issues. Please upload a separate picture of each issue for better assistance.";
    public static final String MSG_MULTIPLE_TEXT =
            "We've detected multiple possible issues. Please mention one issue at a time or upload separate photos for better assistance.";
    public static final String MSG_UNSUPPORTED =
            "We've identified a possible issue, but REVORA does not currently provide this service.";
    public static final String MSG_LOW_CONFIDENCE =
            "We need a little more information to identify the issue. Please answer the following questions.";
    public static final String MSG_AI_FAILURE =
            "We're temporarily unable to analyse your image. Please try again or browse our services manually.";
    public static final String MSG_DANGEROUS =
            "This issue may require urgent professional attention. Please avoid attempting repairs yourself.";

    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp",
            "image/heic",
            "image/heif"
    );

    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024; // 10 MB

    private static final int MAX_CACHE_ENTRIES = 500;

    private final GeminiVisionService geminiVisionService;
    private final ServiceCatalogService catalogService;
    private final RevoraProperties properties;
    private final Map<String, ImageAnalysisResponse> analysisCache = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ImageAnalysisResponse> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            }
    );

    public LensAnalysisService(
            GeminiVisionService geminiVisionService,
            ServiceCatalogService catalogService,
            RevoraProperties properties
    ) {
        this.geminiVisionService = geminiVisionService;
        this.catalogService = catalogService;
        this.properties = properties;
    }

    public ImageAnalysisResponse analyze(MultipartFile image, String userHint) throws IOException {
        validateImage(image);

        String mimeType = resolveMimeType(image);
        byte[] bytes = image.getBytes();

        VisionClassificationResult vision = geminiVisionService.analyzeImage(bytes, mimeType, userHint);
        return buildAnalysisResponse(vision, "GEMINI_VISION", false);
    }

    public ImageAnalysisResponse analyzeText(String userQuery) {
        if (userQuery == null || userQuery.isBlank()) {
            throw new IllegalArgumentException("Please describe or speak your home issue first.");
        }
        String trimmed = userQuery.trim();

        // Fast-path (< 2ms): instant local classification for clear single-service or dangerous queries
        Optional<ImageAnalysisResponse> fastMatch = tryFastTextClassification(trimmed);
        if (fastMatch.isPresent()) {
            return fastMatch.get();
        }

        // For nuanced/multi-clause queries, use Gemini if configured; otherwise classify safely without failing
        if (properties.gemini() != null && properties.gemini().isConfigured()) {
            VisionClassificationResult vision = geminiVisionService.analyzeTextQuery(trimmed);
            return buildAnalysisResponse(vision, "GEMINI_VOICE_TEXT", true);
        }
        return buildLocalUnmatchedTextResponse(trimmed);
    }

    private Optional<ImageAnalysisResponse> tryFastTextClassification(String query) {
        String lower = query.toLowerCase();

        // 1. Detect immediate dangerous hazards
        if (containsAny(lower, "sparking", "sparks", "electrical fire", "on fire", "smoke", "gas leak", "burning wire", "live wire")) {
            boolean electrical = containsAny(lower, "wire", "switch", "socket", "mcb", "breaker", "spark");
            boolean fireOrGas = containsAny(lower, "fire", "smoke", "gas leak");
            VisionClassificationResult danger = new VisionClassificationResult(
                    AnalysisStatus.DANGEROUS_ISSUE,
                    fireOrGas ? null : (electrical ? "electrical" : null),
                    List.of(),
                    "Urgent safety hazard reported: " + query,
                    List.of(),
                    query,
                    "URGENT",
                    0.95,
                    true,
                    List.of(),
                    fireOrGas
                            ? "Shut off the main power/gas supply from a safe distance and move to safety immediately."
                            : "Turn off the main MCB breaker and avoid touching any exposed or burnt fittings.",
                    MSG_DANGEROUS,
                    "Safety hazard keywords detected in request."
            );
            return Optional.of(buildAnalysisResponse(danger, "LOCAL_TEXT_MATCH", true));
        }

        // 2. Rank catalog matches in < 2ms
        List<ServiceCatalogService.ScoredMatch> ranked = catalogService.rankTextMatches(query);
        if (ranked.isEmpty()) {
            return Optional.empty();
        }

        // If user explicitly mentions two distinct services joined by "and" / ",", let full classifier handle MULTIPLE_ISSUES
        if (ranked.size() >= 2 && (lower.contains(" and ") || lower.contains(","))
                && ranked.get(1).score() >= 2) {
            return Optional.empty();
        }

        ServiceCatalogService.ScoredMatch top = ranked.get(0);
        // If query is short/direct (<= 4 words) or clearly matches one service, return immediately
        int wordCount = query.split("\\s+").length;
        if (wordCount <= 4 || top.score() >= 4) {
            List<String> alts = ranked.stream()
                    .skip(1)
                    .limit(2)
                    .map(m -> m.service().slug())
                    .toList();
            VisionClassificationResult matched = new VisionClassificationResult(
                    AnalysisStatus.MATCHED,
                    top.service().slug(),
                    alts,
                    top.service().name() + " — " + query,
                    List.of(),
                    "Matched your request directly to " + top.service().name() + ".",
                    "MEDIUM",
                    Math.min(0.96, 0.78 + (top.score() * 0.03)),
                    false,
                    List.of(),
                    "Proceed to " + top.service().name() + " to book your Hyderabad visit.",
                    "",
                    "Instant keyword & catalog match."
            );
            return Optional.of(buildAnalysisResponse(matched, "LOCAL_TEXT_MATCH", true));
        }
        return Optional.empty();
    }

    private ImageAnalysisResponse buildLocalUnmatchedTextResponse(String query) {
        String lower = query.toLowerCase();
        List<ServiceCatalogService.ScoredMatch> ranked = catalogService.rankTextMatches(query);

        if (ranked.size() >= 2 && (lower.contains(" and ") || lower.contains(","))) {
            List<String> issues = ranked.stream().limit(3).map(m -> m.service().name()).toList();
            return buildAnalysisResponse(new VisionClassificationResult(
                    AnalysisStatus.MULTIPLE_ISSUES,
                    null,
                    List.of(),
                    "Multiple separate services mentioned",
                    issues,
                    query,
                    "MEDIUM",
                    0.85,
                    false,
                    List.of(),
                    "Please describe one issue at a time.",
                    "",
                    "Multiple distinct services detected."
            ), "LOCAL_TEXT_MATCH", true);
        }

        if (containsAny(lower, "car", "bike", "vehicle", "mechanic", "pest", "termite", "cockroach", "roof", "painting", "painter", "construction", "masonry")) {
            return buildAnalysisResponse(new VisionClassificationResult(
                    AnalysisStatus.UNSUPPORTED_SERVICE,
                    null,
                    List.of(),
                    "Requested service outside REVORA catalog",
                    List.of(),
                    query,
                    "LOW",
                    0.85,
                    false,
                    List.of(),
                    "Browse available REVORA services below.",
                    "",
                    "Service is not in THE REVORA Hyderabad catalog."
            ), "LOCAL_TEXT_MATCH", true);
        }

        return buildAnalysisResponse(new VisionClassificationResult(
                AnalysisStatus.UNRELATED_INPUT,
                null,
                List.of(),
                "Not a recognized home care request",
                List.of(),
                query,
                "LOW",
                0.85,
                false,
                List.of(),
                "Describe a home repair, cleaning, pet grooming, or care need, or upload a photo.",
                "",
                "No REVORA service intent detected."
        ), "LOCAL_TEXT_MATCH", true);
    }

    private boolean containsAny(String text, String... terms) {
        for (String term : terms) {
            if (text.contains(term)) {
                return true;
            }
        }
        return false;
    }

    private ImageAnalysisResponse buildAnalysisResponse(
            VisionClassificationResult vision,
            String analysisMode,
            boolean isTextQuery
    ) {
        double normalizedConfidence = normalizeConfidence(vision.confidence());
        AnalysisStatus resolvedStatus = resolveStatus(vision, normalizedConfidence);

        String analysisId = "rev-" + UUID.randomUUID().toString().substring(0, 8);
        boolean dangerous = vision.dangerous() || resolvedStatus == AnalysisStatus.DANGEROUS_ISSUE;

        Optional<ServiceItem> resolvedService = Optional.empty();
        if (resolvedStatus == AnalysisStatus.MATCHED || resolvedStatus == AnalysisStatus.DANGEROUS_ISSUE) {
            resolvedService = catalogService.findBySlug(vision.serviceSlug());
            if (resolvedService.isEmpty() && resolvedStatus == AnalysisStatus.MATCHED) {
                resolvedStatus = AnalysisStatus.UNSUPPORTED_SERVICE;
            }
        }

        ServiceMatch primaryMatch = resolvedService
                .map(s -> toServiceMatch(s, normalizedConfidence, vision.matchReason()))
                .orElse(null);

        List<ServiceMatch> alternatives = List.of();
        if (resolvedStatus == AnalysisStatus.MATCHED && primaryMatch != null) {
            alternatives = buildAlternatives(vision.alternativeSlugs(), primaryMatch.slug(), normalizedConfidence, 2);
        } else if (resolvedStatus == AnalysisStatus.MULTIPLE_ISSUES) {
            alternatives = buildAlternatives(vision.alternativeSlugs(), null, normalizedConfidence, 3);
        } else if (resolvedStatus == AnalysisStatus.ILLUSTRATION_IMAGE) {
            List<String> depictedSlugs = new ArrayList<>();
            if (vision.serviceSlug() != null && !vision.serviceSlug().isBlank()) {
                depictedSlugs.add(vision.serviceSlug());
            }
            if (vision.alternativeSlugs() != null) {
                depictedSlugs.addAll(vision.alternativeSlugs());
            }
            alternatives = buildAlternatives(depictedSlugs, null, normalizedConfidence, 2);
        }

        RedirectTarget redirectTarget = buildRedirectTarget(resolvedStatus, dangerous, primaryMatch, analysisId);

        List<String> questions = (resolvedStatus == AnalysisStatus.LOW_CONFIDENCE)
                ? normalizeClarifyingQuestions(vision.clarifyingQuestions())
                : List.of();

        List<String> detectedIssues = (resolvedStatus == AnalysisStatus.MULTIPLE_ISSUES && vision.detectedIssues() != null)
                ? vision.detectedIssues()
                : List.of();

        ImageAnalysisResponse response = new ImageAnalysisResponse(
                analysisId,
                resolvedStatus,
                customerMessageFor(resolvedStatus, isTextQuery),
                analysisMode,
                vision.detectedIssue(),
                detectedIssues,
                vision.visualSummary(),
                dangerous ? "URGENT" : normalizeSeverity(vision.severity()),
                normalizedConfidence,
                dangerous,
                resolvedStatus == AnalysisStatus.LOW_CONFIDENCE,
                questions,
                vision.recommendedAction(),
                dangerous ? MSG_DANGEROUS : vision.safetyTip(),
                primaryMatch,
                alternatives,
                redirectTarget,
                Instant.now()
        );

        cacheAnalysis(analysisId, response);
        return response;
    }

    public ImageAnalysisResponse buildFailureResponse() {
        return new ImageAnalysisResponse(
                "err-" + UUID.randomUUID().toString().substring(0, 8),
                AnalysisStatus.AI_FAILURE,
                MSG_AI_FAILURE,
                "GEMINI_VISION",
                "Analysis unavailable",
                List.of(),
                "",
                "MEDIUM",
                0.0,
                false,
                false,
                List.of(),
                "Try uploading the photo again or browse REVORA services below.",
                "",
                null,
                List.of(),
                null,
                Instant.now()
        );
    }

    public Optional<ImageAnalysisResponse> findAnalysis(String analysisId) {
        if (analysisId == null || analysisId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(analysisCache.get(analysisId));
    }

    private AnalysisStatus resolveStatus(VisionClassificationResult vision, double confidence) {
        if (vision.status() == null) {
            return confidence < CONFIDENCE_THRESHOLD ? AnalysisStatus.LOW_CONFIDENCE : AnalysisStatus.UNSUPPORTED_SERVICE;
        }
        if (vision.dangerous() || vision.status() == AnalysisStatus.DANGEROUS_ISSUE) {
            return AnalysisStatus.DANGEROUS_ISSUE;
        }
        if (vision.status() == AnalysisStatus.MATCHED && confidence < CONFIDENCE_THRESHOLD) {
            return AnalysisStatus.LOW_CONFIDENCE;
        }
        return vision.status();
    }

    private String customerMessageFor(AnalysisStatus status, boolean isTextQuery) {
        return switch (status) {
            case UNRELATED_IMAGE -> MSG_UNRELATED;
            case ILLUSTRATION_IMAGE -> MSG_ILLUSTRATION;
            case UNRELATED_INPUT -> MSG_UNRELATED_INPUT;
            case BLURRY_IMAGE -> MSG_BLURRY;
            case MULTIPLE_ISSUES -> isTextQuery ? MSG_MULTIPLE_TEXT : MSG_MULTIPLE;
            case UNSUPPORTED_SERVICE -> MSG_UNSUPPORTED;
            case LOW_CONFIDENCE -> MSG_LOW_CONFIDENCE;
            case AI_FAILURE -> MSG_AI_FAILURE;
            case DANGEROUS_ISSUE -> MSG_DANGEROUS;
            case MATCHED -> "We found the right REVORA service for your issue.";
        };
    }

    private RedirectTarget buildRedirectTarget(
            AnalysisStatus status,
            boolean dangerous,
            ServiceMatch primaryMatch,
            String analysisId
    ) {
        if (status != AnalysisStatus.MATCHED || dangerous || primaryMatch == null) {
            return null;
        }
        String redirectMode = (properties.redirectMode() != null && !properties.redirectMode().isBlank())
                ? properties.redirectMode()
                : "internal";
        int autoRedirectSeconds = properties.autoRedirectSeconds() > 0 ? properties.autoRedirectSeconds() : 15;
        String internalPath = primaryMatch.redirectPath() + "?analysisId=" + analysisId;
        return new RedirectTarget(redirectMode, internalPath, primaryMatch.externalUrl(), autoRedirectSeconds);
    }

    private List<String> normalizeClarifyingQuestions(List<String> raw) {
        if (raw != null && !raw.isEmpty()) {
            return raw.stream().filter(q -> q != null && !q.isBlank()).limit(3).toList();
        }
        return List.of(
                "Which room or appliance is shown in the photo?",
                "Is there active water dripping, electrical sparking, or surface staining?"
        );
    }

    private void validateImage(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw new IllegalArgumentException("Please upload or capture a photo before running Revora Lens.");
        }
        if (image.getSize() > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("Image size exceeds the 10 MB limit.");
        }
        String contentType = resolveMimeType(image);
        if (!ALLOWED_MIME_TYPES.contains(contentType)) {
            throw new IllegalArgumentException("Unsupported file type '" + contentType + "'. Please upload a JPG, PNG, or WEBP image.");
        }
    }

    private String resolveMimeType(MultipartFile image) {
        String contentType = image.getContentType();
        if (contentType != null && !contentType.isBlank() && !"application/octet-stream".equalsIgnoreCase(contentType)) {
            String normalized = contentType.toLowerCase();
            return "image/jpg".equals(normalized) ? "image/jpeg" : normalized;
        }
        String name = image.getOriginalFilename() != null ? image.getOriginalFilename().toLowerCase() : "";
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".webp")) return "image/webp";
        if (name.endsWith(".heic")) return "image/heic";
        if (name.endsWith(".heif")) return "image/heif";
        return "application/octet-stream";
    }

    private List<ServiceMatch> buildAlternatives(
            List<String> alternativeSlugs,
            String primarySlug,
            double primaryConfidence,
            int maxMatches
    ) {
        List<ServiceMatch> matches = new ArrayList<>();
        if (alternativeSlugs != null) {
            double scoreOffset = 0.18;
            for (String slug : alternativeSlugs) {
                if (slug == null || slug.equalsIgnoreCase(primarySlug)) continue;
                Optional<ServiceItem> found = catalogService.findBySlug(slug);
                if (found.isPresent() && matches.size() < maxMatches) {
                    double altScore = Math.max(0.25, Math.min(0.85, primaryConfidence - scoreOffset));
                    matches.add(toServiceMatch(
                            found.get(),
                            altScore,
                            "Related Revora service if the issue involves " + found.get().tagline().toLowerCase()
                    ));
                    scoreOffset += 0.12;
                }
            }
        }
        return matches;
    }

    private ServiceMatch toServiceMatch(ServiceItem item, double score, String reason) {
        return new ServiceMatch(
                item.id(),
                item.slug(),
                item.name(),
                item.pillar(),
                item.tagline(),
                item.description(),
                item.startingPriceInr(),
                item.estimatedDuration(),
                Math.round(score * 100.0) / 100.0,
                reason,
                item.redirectPath(),
                item.externalUrl(),
                item.inclusions()
        );
    }

    private String normalizeSeverity(String severity) {
        if (severity == null || severity.isBlank()) return "MEDIUM";
        String upper = severity.trim().toUpperCase();
        return switch (upper) {
            case "LOW", "MEDIUM", "HIGH", "URGENT" -> upper;
            default -> "MEDIUM";
        };
    }

    private double normalizeConfidence(double raw) {
        if (Double.isNaN(raw) || Double.isInfinite(raw)) {
            return 0.0;
        }
        double scaled = (raw > 1.0 && raw <= 100.0) ? raw / 100.0 : raw;
        return Math.max(0.0, Math.min(1.0, scaled));
    }

    private void cacheAnalysis(String analysisId, ImageAnalysisResponse response) {
        analysisCache.put(analysisId, response);
    }
}
