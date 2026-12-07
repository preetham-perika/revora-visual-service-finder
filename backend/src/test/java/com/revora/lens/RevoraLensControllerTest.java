package com.revora.lens;

import com.revora.lens.dto.AnalysisStatus;
import com.revora.lens.dto.VisionClassificationResult;
import com.revora.lens.service.GeminiVisionService;
import com.revora.lens.service.LensAnalysisService;
import com.revora.lens.service.VisionServiceUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RevoraLensControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GeminiVisionService geminiVisionService;

    private MockMultipartFile samplePhoto(String filename) {
        return new MockMultipartFile(
                "image",
                filename,
                MediaType.IMAGE_JPEG_VALUE,
                new byte[]{1, 2, 3, 4}
        );
    }

    @Test
    void healthAndServicesCatalogWork() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.catalogSize").value(16));

        mockMvc.perform(get("/api/v1/services"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].slug").value("plumbing"));
    }

    @Test
    void matchedVisualIssueReturnsServiceAndRedirectTarget() throws Exception {
        when(geminiVisionService.analyzeImage(any(), any(), any())).thenReturn(
                new VisionClassificationResult(
                        AnalysisStatus.MATCHED,
                        "plumbing",
                        List.of("revora-shield"),
                        "Leaking under-sink PVC P-trap joint",
                        List.of(),
                        "Visible water droplets collecting under sink drain coupling.",
                        "HIGH",
                        0.93,
                        false,
                        List.of(),
                        "Book a Plumbing & Leak Repair visit.",
                        "Close the angle valve under the sink.",
                        "Visual water leak around sink P-trap."
                )
        );

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("IMG_001.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MATCHED"))
                .andExpect(jsonPath("$.matchedService.slug").value("plumbing"))
                .andExpect(jsonPath("$.redirectTarget.internalPath").isNotEmpty())
                .andExpect(jsonPath("$.redirectTarget.autoRedirectSeconds").value(15));
    }

    @Test
    void unrelatedAndBlurryImagesDoNotMatchServices() throws Exception {
        when(geminiVisionService.analyzeImage(any(), any(), any())).thenReturn(
                new VisionClassificationResult(
                        AnalysisStatus.UNRELATED_IMAGE,
                        null,
                        List.of(),
                        "Selfie or food photo",
                        List.of(),
                        "No household maintenance issue visible.",
                        "LOW",
                        0.95,
                        false,
                        List.of(),
                        "Upload a relevant photo.",
                        "",
                        "Image is not home-maintenance related."
                )
        );

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("plumbing-filename-bait.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNRELATED_IMAGE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_UNRELATED))
                .andExpect(jsonPath("$.matchedService").doesNotExist())
                .andExpect(jsonPath("$.redirectTarget").doesNotExist());

        when(geminiVisionService.analyzeImage(any(), any(), any())).thenReturn(
                new VisionClassificationResult(
                        AnalysisStatus.BLURRY_IMAGE,
                        null,
                        List.of(),
                        "Out-of-focus photo",
                        List.of(),
                        "Too dark and blurry to inspect.",
                        "LOW",
                        0.20,
                        false,
                        List.of(),
                        "Retake photo with better lighting.",
                        "",
                        "Insufficient visual clarity."
                )
        );

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("blur.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLURRY_IMAGE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_BLURRY))
                .andExpect(jsonPath("$.matchedService").doesNotExist());
    }

    @Test
    void multipleIssuesUnsupportedAndLowConfidenceHandledProperly() throws Exception {
        when(geminiVisionService.analyzeImage(any(), any(), any())).thenReturn(
                new VisionClassificationResult(
                        AnalysisStatus.MULTIPLE_ISSUES,
                        null,
                        List.of(),
                        "Multiple issues visible",
                        List.of("Leaking sink pipe", "Broken wall switchboard"),
                        "Two distinct problems seen in one photo.",
                        "MEDIUM",
                        0.88,
                        false,
                        List.of(),
                        "Upload one photo per issue.",
                        "",
                        "Multiple separate services detected."
                )
        );

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("multi.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MULTIPLE_ISSUES"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_MULTIPLE))
                .andExpect(jsonPath("$.detectedIssues.length()").value(2));

        when(geminiVisionService.analyzeImage(any(), any(), any())).thenReturn(
                new VisionClassificationResult(
                        AnalysisStatus.UNSUPPORTED_SERVICE,
                        null,
                        List.of(),
                        "Termite / pest damage on exterior beam",
                        List.of(),
                        "Pest infestation detected.",
                        "MEDIUM",
                        0.90,
                        false,
                        List.of(),
                        "Contact a pest control specialist.",
                        "",
                        "Pest control is outside REVORA catalog."
                )
        );

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("pest.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNSUPPORTED_SERVICE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_UNSUPPORTED))
                .andExpect(jsonPath("$.matchedService").doesNotExist());

        when(geminiVisionService.analyzeImage(any(), any(), any())).thenReturn(
                new VisionClassificationResult(
                        AnalysisStatus.MATCHED,
                        "plumbing",
                        List.of(),
                        "Ambiguous moisture spot",
                        List.of(),
                        "Unclear whether condensation or pipe leak.",
                        "MEDIUM",
                        0.45,
                        false,
                        List.of("Is water actively dripping?"),
                        "Clarify source of moisture.",
                        "",
                        "Low visual certainty."
                )
        );

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("unclear.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LOW_CONFIDENCE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_LOW_CONFIDENCE))
                .andExpect(jsonPath("$.needsClarification").value(true))
                .andExpect(jsonPath("$.redirectTarget").doesNotExist());
    }

    @Test
    void dangerousIssueDisablesAutoRedirectAndShowsUrgentWarning() throws Exception {
        when(geminiVisionService.analyzeImage(any(), any(), any())).thenReturn(
                new VisionClassificationResult(
                        AnalysisStatus.DANGEROUS_ISSUE,
                        "electrical",
                        List.of(),
                        "Exposed sparking electrical wires near wet wall",
                        List.of(),
                        "Visible charred insulation and exposed copper conductors.",
                        "URGENT",
                        0.95,
                        true,
                        List.of(),
                        "Do not touch; request urgent electrician.",
                        "Avoid touching wires.",
                        "Hazardous live electrical fault."
                )
        );

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("spark.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DANGEROUS_ISSUE"))
                .andExpect(jsonPath("$.dangerous").value(true))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_DANGEROUS))
                .andExpect(jsonPath("$.redirectTarget").doesNotExist());
    }

    @Test
    void aiFailureReturns503WithoutDefaultServiceGuessing() throws Exception {
        when(geminiVisionService.analyzeImage(any(), any(), any()))
                .thenThrow(new VisionServiceUnavailableException("Gemini unavailable"));

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("pipe.jpg")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("AI_FAILURE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_AI_FAILURE))
                .andExpect(jsonPath("$.matchedService").doesNotExist());
    }

    @Test
    void rejectEmptyOrInvalidFile() throws Exception {
        MockMultipartFile invalid = new MockMultipartFile(
                "image",
                "script.txt",
                MediaType.TEXT_PLAIN_VALUE,
                "not-an-image".getBytes()
        );

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"));
    }

    @Test
    void chatAndBookingEndpointsWork() throws Exception {
        mockMvc.perform(post("/api/v1/lens/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currentServiceSlug": "bathroom-care",
                                  "message": "How much does it cost for hard water stains?"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestedServiceSlug").value("bathroom-care"));

        mockMvc.perform(post("/api/v1/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "serviceSlug": "plumbing",
                                  "customerName": "Hruday",
                                  "phone": "9876543210",
                                  "locality": "Gachibowli, Hyderabad"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED_REQUEST"))
                .andExpect(jsonPath("$.serviceSlug").value("plumbing"));

        // Instant text/voice matching (<2ms, no Gemini key needed)
        mockMvc.perform(post("/api/v1/lens/text-match")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\": \"plumber\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MATCHED"))
                .andExpect(jsonPath("$.analysisMode").value("LOCAL_TEXT_MATCH"))
                .andExpect(jsonPath("$.matchedService.slug").value("plumbing"));

        mockMvc.perform(post("/api/v1/lens/text-match")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\": \"dog hair cutting\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MATCHED"))
                .andExpect(jsonPath("$.matchedService.slug").value("pet-care"));
    }
}
