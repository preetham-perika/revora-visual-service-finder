package com.revora.lens.service;

import com.revora.lens.config.RevoraProperties;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class LensAnalysisService {

    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp",
            "image/heic",
            "image/heif"
    );

    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024; // 10 MB

    private final GeminiVisionService geminiVisionService;
    private final ServiceCatalogService catalogService;
    private final RevoraProperties properties;
    private final Map<String, ImageAnalysisResponse> analysisCache = new ConcurrentHashMap<>();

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

        GeminiVisionService.VisionOutcome outcome = geminiVisionService.analyzeImage(
                bytes,
                mimeType,
                image.getOriginalFilename(),
                userHint
        );

        VisionClassificationResult vision = outcome.result();
        ServiceItem primaryService = catalogService.getBySlugOrDefault(vision.serviceSlug());

        double clampedConfidence = Math.max(0.0, Math.min(1.0, vision.confidence()));
        ServiceMatch primaryMatch = toServiceMatch(primaryService, clampedConfidence, vision.matchReason());

        List<ServiceMatch> alternatives = buildAlternatives(vision.alternativeSlugs(), primaryService.slug(), clampedConfidence);

        String analysisId = "rev-" + UUID.randomUUID().toString().substring(0, 8);
        String redirectMode = (properties.redirectMode() != null && !properties.redirectMode().isBlank())
                ? properties.redirectMode()
                : "internal";
        int autoRedirectSeconds = properties.autoRedirectSeconds() > 0 ? properties.autoRedirectSeconds() : 4;

        String internalPath = primaryService.redirectPath() + "?analysisId=" + analysisId;
        RedirectTarget redirectTarget = new RedirectTarget(
                redirectMode,
                internalPath,
                primaryService.externalUrl(),
                vision.needsClarification() ? 0 : autoRedirectSeconds
        );

        ImageAnalysisResponse response = new ImageAnalysisResponse(
                analysisId,
                outcome.mode(),
                vision.detectedIssue(),
                vision.visualSummary(),
                normalizeSeverity(vision.severity()),
                clampedConfidence,
                vision.needsClarification(),
                vision.clarifyingQuestion(),
                vision.recommendedAction(),
                vision.safetyTip(),
                primaryMatch,
                alternatives,
                redirectTarget,
                Instant.now()
        );

        cacheAnalysis(analysisId, response);
        return response;
    }

    public Optional<ImageAnalysisResponse> findAnalysis(String analysisId) {
        if (analysisId == null || analysisId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(analysisCache.get(analysisId));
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
            return contentType.toLowerCase();
        }
        String name = image.getOriginalFilename() != null ? image.getOriginalFilename().toLowerCase() : "";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".webp")) return "image/webp";
        return "image/jpeg";
    }

    private List<ServiceMatch> buildAlternatives(List<String> alternativeSlugs, String primarySlug, double primaryConfidence) {
        List<ServiceMatch> matches = new ArrayList<>();
        if (alternativeSlugs != null) {
            double scoreOffset = 0.18;
            for (String slug : alternativeSlugs) {
                if (slug == null || slug.equalsIgnoreCase(primarySlug)) continue;
                Optional<ServiceItem> found = catalogService.findBySlug(slug);
                if (found.isPresent() && matches.size() < 2) {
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

    private void cacheAnalysis(String analysisId, ImageAnalysisResponse response) {
        if (analysisCache.size() > 500) {
            analysisCache.clear();
        }
        analysisCache.put(analysisId, response);
    }
}
