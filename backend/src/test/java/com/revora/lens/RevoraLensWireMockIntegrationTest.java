package com.revora.lens;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.revora.lens.service.LensAnalysisService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import com.github.tomakehurst.wiremock.client.WireMock;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RevoraLensWireMockIntegrationTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void registerGeminiProperties(DynamicPropertyRegistry registry) {
        registry.add("revora.gemini.api-key", () -> "test-wiremock-gemini-key");
        registry.add("revora.gemini.model", () -> "gemini-2.0-flash");
        registry.add("revora.gemini.base-url", () -> wireMock.baseUrl());
    }

    @Autowired
    private MockMvc mockMvc;

    private MockMultipartFile samplePhoto(String name) {
        return new MockMultipartFile("image", name, MediaType.IMAGE_JPEG_VALUE, new byte[]{10, 20, 30, 40});
    }

    private String geminiEnvelope(String innerJsonText) throws Exception {
        String escaped = innerJsonText
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n");
        return """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "text": "%s" }
                        ]
                      }
                    }
                  ]
                }
                """.formatted(escaped);
    }

    private void stubGeminiResponse(String innerJson) throws Exception {
        wireMock.stubFor(WireMock.post(urlPathEqualTo("/models/gemini-2.0-flash:generateContent"))
                .withQueryParam("key", equalTo("test-wiremock-gemini-key"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(geminiEnvelope(innerJson))));
    }

    @Test
    void healthReportsGeminiVisionConfigured() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visionMode").value("GEMINI_VISION"));
    }

    @Test
    void endToEndMatchedImageWithMarkdownFencesAndPercentageConfidence() throws Exception {
        String fencedJson = """
                ```json
                {
                  "status": "matched",
                  "serviceSlug": "plumbing",
                  "alternativeSlugs": ["revora-shield"],
                  "detectedIssue": "Leaking chrome kitchen faucet neck",
                  "detectedIssues": [],
                  "visualSummary": "Water pooling around faucet base on stainless sink.",
                  "severity": "HIGH",
                  "confidence": 92,
                  "dangerous": false,
                  "clarifyingQuestions": [],
                  "recommendedAction": "Book Plumbing & Leak Repair.",
                  "safetyTip": "Turn off the sink angle valve.",
                  "matchReason": "Active water leak visible at faucet coupling.",
                  "extraIgnoredField": "should-not-fail-jackson"
                }
                ```
                """;
        stubGeminiResponse(fencedJson);

        MvcResult mvcResult = mockMvc.perform(multipart("/api/v1/lens/analyze")
                        .file(samplePhoto("IMG_8899.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MATCHED"))
                .andExpect(jsonPath("$.confidence").value(0.92))
                .andExpect(jsonPath("$.matchedService.slug").value("plumbing"))
                .andExpect(jsonPath("$.redirectTarget.autoRedirectSeconds").value(15))
                .andReturn();

        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/models/gemini-2.0-flash:generateContent")));

        // Verify cached analysis lookup works
        String body = mvcResult.getResponse().getContentAsString();
        String analysisId = com.jayway.jsonpath.JsonPath.read(body, "$.analysisId");
        mockMvc.perform(get("/api/v1/lens/analysis/{id}", analysisId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchedService.slug").value("plumbing"));
    }

    @Test
    void endToEndUnrelatedBlurryMultipleUnsupportedAndDangerousScenarios() throws Exception {
        // 1. Unrelated image (filename bait ignored)
        stubGeminiResponse("""
                {
                  "status": "UNRELATED_IMAGE",
                  "serviceSlug": null,
                  "detectedIssue": "Plate of biryani",
                  "visualSummary": "Food photograph with no home fixture.",
                  "severity": "LOW",
                  "confidence": 0.96,
                  "dangerous": false
                }
                """);
        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("leaking-pipe-bait.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNRELATED_IMAGE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_UNRELATED))
                .andExpect(jsonPath("$.matchedService").doesNotExist());

        // 1b. Illustration image depicting a service -> warning + manual option, NO auto-redirect
        stubGeminiResponse("""
                {
                  "status": "ILLUSTRATION_IMAGE",
                  "serviceSlug": "plumbing",
                  "alternativeSlugs": [],
                  "detectedIssue": "Cartoon illustration of a leaking faucet",
                  "visualSummary": "Digital vector graphic depicting a dripping tap.",
                  "severity": "LOW",
                  "confidence": 0.90,
                  "dangerous": false
                }
                """);
        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("tap-cartoon.png")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ILLUSTRATION_IMAGE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_ILLUSTRATION))
                .andExpect(jsonPath("$.redirectTarget").doesNotExist())
                .andExpect(jsonPath("$.alternativeServices[0].slug").value("plumbing"));

        // 2. Blurry image
        stubGeminiResponse("""
                {
                  "status": "BLURRY_IMAGE",
                  "serviceSlug": null,
                  "detectedIssue": "Motion-blurred indoor wall",
                  "visualSummary": "Image is severely out of focus.",
                  "severity": "LOW",
                  "confidence": 0.18,
                  "dangerous": false
                }
                """);
        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("blur.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLURRY_IMAGE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_BLURRY));

        // 3. Multiple problems in one image
        stubGeminiResponse("""
                {
                  "status": "MULTIPLE_ISSUES",
                  "serviceSlug": null,
                  "detectedIssue": "Multiple home issues detected",
                  "detectedIssues": ["Dripping washbasin trap", "Cracked wall switch plate"],
                  "visualSummary": "Two distinct faults visible.",
                  "severity": "MEDIUM",
                  "confidence": 0.85,
                  "dangerous": false
                }
                """);
        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("multi.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MULTIPLE_ISSUES"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_MULTIPLE))
                .andExpect(jsonPath("$.detectedIssues.length()").value(2));

        // 4. Unsupported service
        stubGeminiResponse("""
                {
                  "status": "UNSUPPORTED_SERVICE",
                  "serviceSlug": "pest-control",
                  "detectedIssue": "Termite mud tubes on wooden beam",
                  "visualSummary": "Pest infestation visible.",
                  "severity": "MEDIUM",
                  "confidence": 0.89,
                  "dangerous": false
                }
                """);
        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("termite.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNSUPPORTED_SERVICE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_UNSUPPORTED))
                .andExpect(jsonPath("$.matchedService").doesNotExist());

        // 5. Potentially dangerous issue
        stubGeminiResponse("""
                {
                  "status": "DANGEROUS_ISSUE",
                  "serviceSlug": "electrical",
                  "detectedIssue": "Charred exposed live wires",
                  "visualSummary": "Melted socket exposing live copper conductors.",
                  "severity": "URGENT",
                  "confidence": 0.94,
                  "dangerous": true
                }
                """);
        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("spark.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DANGEROUS_ISSUE"))
                .andExpect(jsonPath("$.dangerous").value(true))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_DANGEROUS))
                .andExpect(jsonPath("$.matchedService.slug").value("electrical"))
                .andExpect(jsonPath("$.redirectTarget").doesNotExist());

        // 6. Life-safety emergency (fire/gas leak -> no service booking redirect)
        stubGeminiResponse("""
                {
                  "status": "DANGEROUS_ISSUE",
                  "serviceSlug": null,
                  "detectedIssue": "Active electrical fire and heavy smoke",
                  "visualSummary": "Visible flames around wall mains board.",
                  "severity": "URGENT",
                  "confidence": 0.97,
                  "dangerous": true,
                  "recommendedAction": "Shut off main breaker from a safe distance and evacuate immediately."
                }
                """);
        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("fire.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DANGEROUS_ISSUE"))
                .andExpect(jsonPath("$.dangerous").value(true))
                .andExpect(jsonPath("$.matchedService").doesNotExist())
                .andExpect(jsonPath("$.redirectTarget").doesNotExist());
    }

    @Test
    void lowConfidenceTriggersClarificationAndChatFollowUpUsesWireMock() throws Exception {
        stubGeminiResponse("""
                {
                  "status": "MATCHED",
                  "serviceSlug": "plumbing",
                  "detectedIssue": "Damp mark near skirting",
                  "visualSummary": "Small wet patch near baseboard.",
                  "severity": "MEDIUM",
                  "confidence": 0.42,
                  "dangerous": false,
                  "clarifyingQuestions": ["Is water dripping from an overhead pipe?", "Is there an AC unit mounted above?"]
                }
                """);

        MvcResult result = mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("damp.jpg")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LOW_CONFIDENCE"))
                .andExpect(jsonPath("$.needsClarification").value(true))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_LOW_CONFIDENCE))
                .andExpect(jsonPath("$.redirectTarget").doesNotExist())
                .andReturn();

        String analysisId = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.analysisId");

        // Now stub Gemini text reply for clarifying follow-up chat
        wireMock.stubFor(WireMock.post(urlPathEqualTo("/models/gemini-2.0-flash:generateContent"))
                .withQueryParam("key", equalTo("test-wiremock-gemini-key"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(geminiEnvelope("Since water is dripping from the indoor split AC unit, AC Care & Power-Jet Service is the right match."))));

        mockMvc.perform(post("/api/v1/lens/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "analysisId": "%s",
                                  "message": "Yes, water is dripping from my split AC unit above it."
                                }
                                """.formatted(analysisId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestedServiceSlug").value("ac-care"))
                .andExpect(jsonPath("$.redirectPath").value("/services/ac-care"));
    }

    @Test
    void geminiServerErrorAndMalformedJsonReturn503AiFailure() throws Exception {
        // 1. Upstream 500 error
        wireMock.stubFor(WireMock.post(urlPathEqualTo("/models/gemini-2.0-flash:generateContent"))
                .willReturn(aResponse().withStatus(500).withBody("{\"error\":\"Internal\"}")));

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("pipe.jpg")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("AI_FAILURE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_AI_FAILURE))
                .andExpect(jsonPath("$.matchedService").doesNotExist());

        // 2. Malformed non-JSON text from Gemini
        stubGeminiResponse("Sorry, I cannot output JSON right now.");

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(samplePhoto("pipe.jpg")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("AI_FAILURE"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_AI_FAILURE));
    }

    @Test
    void voiceAndTextEndpointMatchesServiceAndHandlesUnrelatedOrMultipleGuardrails() throws Exception {
        // 1. Valid voice query -> MATCHED + redirect target
        stubGeminiResponse("""
                {
                  "status": "MATCHED",
                  "serviceSlug": "plumbing",
                  "alternativeSlugs": [],
                  "detectedIssue": "Leaking kitchen sink pipe",
                  "visualSummary": "Customer reported kitchen sink leak.",
                  "severity": "HIGH",
                  "confidence": 0.91,
                  "dangerous": false
                }
                """);

        mockMvc.perform(post("/api/v1/lens/text-match")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\": \"Water started pooling behind my vanity panel after turning the knob\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MATCHED"))
                .andExpect(jsonPath("$.analysisMode").value("GEMINI_VOICE_TEXT"))
                .andExpect(jsonPath("$.matchedService.slug").value("plumbing"))
                .andExpect(jsonPath("$.redirectTarget.autoRedirectSeconds").value(15));

        // 2. Unrelated voice speech -> UNRELATED_INPUT warning, no redirect
        stubGeminiResponse("""
                {
                  "status": "UNRELATED_INPUT",
                  "serviceSlug": null,
                  "detectedIssue": "Food order request",
                  "visualSummary": "Not related to home maintenance.",
                  "severity": "LOW",
                  "confidence": 0.95,
                  "dangerous": false
                }
                """);

        mockMvc.perform(post("/api/v1/lens/text-match")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\": \"Order biryani for dinner\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNRELATED_INPUT"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_UNRELATED_INPUT))
                .andExpect(jsonPath("$.matchedService").doesNotExist())
                .andExpect(jsonPath("$.redirectTarget").doesNotExist());

        // 3. Multiple unrelated issues spoken -> MULTIPLE_ISSUES text message
        stubGeminiResponse("""
                {
                  "status": "MULTIPLE_ISSUES",
                  "serviceSlug": null,
                  "detectedIssue": "Multiple separate requests",
                  "detectedIssues": ["Leaking tap", "Broken door lock"],
                  "visualSummary": "Two separate home trades requested.",
                  "severity": "MEDIUM",
                  "confidence": 0.88,
                  "dangerous": false
                }
                """);

        mockMvc.perform(post("/api/v1/lens/text-match")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\": \"Fix my leaking tap and broken door lock\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MULTIPLE_ISSUES"))
                .andExpect(jsonPath("$.customerMessage").value(LensAnalysisService.MSG_MULTIPLE_TEXT))
                .andExpect(jsonPath("$.detectedIssues.length()").value(2));
    }
}
