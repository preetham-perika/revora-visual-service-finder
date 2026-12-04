package com.revora.lens.controller;

import com.revora.lens.config.RevoraProperties;
import com.revora.lens.dto.BookingRequest;
import com.revora.lens.dto.BookingResponse;
import com.revora.lens.dto.ImageAnalysisResponse;
import com.revora.lens.dto.LensChatRequest;
import com.revora.lens.dto.LensChatResponse;
import com.revora.lens.dto.ServiceItem;
import com.revora.lens.dto.VoiceMatchRequest;
import com.revora.lens.service.BookingService;
import com.revora.lens.service.LensAnalysisService;
import com.revora.lens.service.LensChatService;
import com.revora.lens.service.ServiceCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Revora Lens API", description = "Visual home-problem analysis, service matching & redirection API")
public class RevoraLensController {

    private final LensAnalysisService analysisService;
    private final LensChatService chatService;
    private final ServiceCatalogService catalogService;
    private final BookingService bookingService;
    private final RevoraProperties properties;

    public RevoraLensController(
            LensAnalysisService analysisService,
            LensChatService chatService,
            ServiceCatalogService catalogService,
            BookingService bookingService,
            RevoraProperties properties
    ) {
        this.analysisService = analysisService;
        this.chatService = chatService;
        this.catalogService = catalogService;
        this.bookingService = bookingService;
        this.properties = properties;
    }

    @GetMapping("/health")
    @Operation(summary = "Health and AI mode check")
    public ResponseEntity<Map<String, Object>> health() {
        boolean geminiConfigured = properties.gemini() != null && properties.gemini().isConfigured();
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "service", "revora-lens-backend",
                "visionMode", geminiConfigured ? "GEMINI_VISION" : "UNCONFIGURED",
                "redirectMode", properties.redirectMode() != null ? properties.redirectMode() : "internal",
                "catalogSize", catalogService.getAllServices().size()
        ));
    }

    @PostMapping(value = "/lens/analyze", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Analyze an uploaded/captured home-problem photo and match to a Revora service")
    public ResponseEntity<ImageAnalysisResponse> analyzeImage(
            @RequestPart("image") MultipartFile image,
            @RequestParam(value = "hint", required = false) String hint
    ) throws IOException {
        return ResponseEntity.ok(analysisService.analyze(image, hint));
    }

    @PostMapping("/lens/text-match")
    @Operation(summary = "Analyze a spoken (voice) or typed home-problem description and match to a Revora service")
    public ResponseEntity<ImageAnalysisResponse> analyzeText(@Valid @RequestBody VoiceMatchRequest request) {
        return ResponseEntity.ok(analysisService.analyzeText(request.query()));
    }

    @GetMapping("/lens/analysis/{analysisId}")
    @Operation(summary = "Retrieve a previously computed visual analysis by ID")
    public ResponseEntity<ImageAnalysisResponse> getAnalysis(@PathVariable String analysisId) {
        return analysisService.findAnalysis(analysisId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/lens/chat")
    @Operation(summary = "Ask follow-up questions about the detected issue or matched Revora service")
    public ResponseEntity<LensChatResponse> chat(@Valid @RequestBody LensChatRequest request) {
        return ResponseEntity.ok(chatService.reply(request));
    }

    @GetMapping("/services")
    @Operation(summary = "List all Revora services available for visual matching")
    public ResponseEntity<List<ServiceItem>> listServices() {
        return ResponseEntity.ok(catalogService.getAllServices());
    }

    @GetMapping("/services/{slug}")
    @Operation(summary = "Get full details for a matched Revora service page")
    public ResponseEntity<ServiceItem> getService(@PathVariable String slug) {
        return catalogService.findBySlug(slug)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/bookings")
    @Operation(summary = "Create a service booking request from the redirected service page")
    public ResponseEntity<BookingResponse> createBooking(@Valid @RequestBody BookingRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(bookingService.createBooking(request));
    }
}
