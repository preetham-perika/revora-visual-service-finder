package com.revora.lens.service;

import com.revora.lens.dto.ImageAnalysisResponse;
import com.revora.lens.dto.LensChatRequest;
import com.revora.lens.dto.LensChatResponse;
import com.revora.lens.dto.ServiceItem;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class LensChatService {

    private final GeminiVisionService geminiVisionService;
    private final LensAnalysisService analysisService;
    private final ServiceCatalogService catalogService;

    public LensChatService(
            GeminiVisionService geminiVisionService,
            LensAnalysisService analysisService,
            ServiceCatalogService catalogService
    ) {
        this.geminiVisionService = geminiVisionService;
        this.analysisService = analysisService;
        this.catalogService = catalogService;
    }

    public LensChatResponse reply(LensChatRequest request) {
        Optional<ImageAnalysisResponse> analysisOpt = analysisService.findAnalysis(request.analysisId());
        Optional<ServiceItem> contextualService = resolveTargetService(request, analysisOpt);

        String systemContext = buildSystemContext(analysisOpt.orElse(null), contextualService.orElse(null));
        String aiReply = geminiVisionService.generateChatReply(systemContext, request.message());

        if (aiReply == null || aiReply.isBlank()) {
            aiReply = buildDeterministicReply(request.message(), contextualService.orElse(null), analysisOpt.orElse(null));
        }

        if (contextualService.isPresent()) {
            ServiceItem service = contextualService.get();
            return new LensChatResponse(
                    aiReply,
                    service.slug(),
                    service.name(),
                    service.redirectPath(),
                    service.externalUrl(),
                    List.of(
                            "What is included in " + service.name() + "?",
                            "How much does the visit start at?",
                            "Is this urgent before the technician arrives?"
                    )
            );
        }

        return new LensChatResponse(
                aiReply,
                null,
                null,
                null,
                null,
                List.of(
                        "Is water leaking from a pipe or AC?",
                        "Is it a burnt switch or electrical fault?",
                        "Are you looking for deep bathroom cleaning?"
                )
        );
    }

    private Optional<ServiceItem> resolveTargetService(LensChatRequest request, Optional<ImageAnalysisResponse> analysisOpt) {
        Optional<ServiceItem> textMatched = catalogService.matchFromText(request.message());
        if (textMatched.isPresent()) {
            return textMatched;
        }
        if (request.currentServiceSlug() != null && !request.currentServiceSlug().isBlank()) {
            return catalogService.findBySlug(request.currentServiceSlug());
        }
        return analysisOpt
                .map(ImageAnalysisResponse::matchedService)
                .flatMap(m -> catalogService.findBySlug(m.slug()));
    }

    private String buildSystemContext(ImageAnalysisResponse analysis, ServiceItem service) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are the helpful Revora Home Care assistant for THE REVORA in Hyderabad. ")
                .append("Keep answers concise (2-4 sentences), reassuring, and practical. ")
                .append("Never guess a service if the customer hasn't described a supported home issue.\n");

        if (analysis != null) {
            sb.append("Visual scan status: ").append(analysis.status())
                    .append(" | Observation: ").append(analysis.visualSummary())
                    .append(" | Dangerous: ").append(analysis.dangerous()).append("\n");
        }
        if (service != null) {
            sb.append("Candidate service: ").append(service.name())
                    .append(" (Starts at ₹").append(service.startingPriceInr())
                    .append(", duration: ").append(service.estimatedDuration()).append("). ")
                    .append("Inclusions: ").append(String.join(", ", service.inclusions())).append(".");
        }
        return sb.toString();
    }

    private String buildDeterministicReply(String message, ServiceItem service, ImageAnalysisResponse analysis) {
        if (service == null) {
            return "Could you share a bit more detail—for example, whether this involves plumbing, electrical wiring, AC cooling, carpentry, or bathroom/home cleaning—so I can point you to the right REVORA service?";
        }
        String lower = message.toLowerCase();
        if (lower.contains("price") || lower.contains("cost") || lower.contains("charge") || lower.contains("much")) {
            return service.name() + " visits start at ₹" + service.startingPriceInr()
                    + " for an estimated " + service.estimatedDuration()
                    + " appointment in Hyderabad. Final spare parts (if needed) are quoted transparently before repair.";
        }
        if (lower.contains("include") || lower.contains("what") || lower.contains("cover")) {
            return service.name() + " includes: " + String.join(", ", service.inclusions())
                    + ". You can proceed directly to the " + service.name() + " booking page to pick a slot.";
        }
        if (lower.contains("urgent") || lower.contains("safe") || lower.contains("before")) {
            String tip = analysis != null && analysis.safetyTip() != null && !analysis.safetyTip().isBlank()
                    ? analysis.safetyTip()
                    : "Turn off the affected fixture or valve if safe to do so until our technician arrives.";
            return tip + " Once you confirm on the " + service.name() + " page, our Western Hyderabad team dispatches the nearest verified specialist.";
        }
        return "Based on your details, " + service.name() + " (" + service.pillar()
                + " — starting at ₹" + service.startingPriceInr() + ") is the right Revora service. "
                + service.description();
    }
}
