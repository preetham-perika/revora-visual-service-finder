package com.revora.lens;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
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

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RevoraLensFailoverIntegrationTest {

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void registerGeminiProperties(DynamicPropertyRegistry registry) {
        registry.add("revora.gemini.api-key", () -> "test-failover-key");
        registry.add("revora.gemini.model", () -> "gemini-3.5-flash-lite");
        registry.add("revora.gemini.base-url", () -> wireMock.baseUrl());
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void automaticallyFailsOverOn503DemandSpikeToFallbackModel() throws Exception {
        wireMock.stubFor(WireMock.post(urlPathEqualTo("/models/gemini-3.5-flash-lite:generateContent"))
                .willReturn(aResponse().withStatus(503).withBody("{\"error\":{\"code\":503,\"status\":\"UNAVAILABLE\"}}")));

        String successBody = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "{\\"status\\":\\"MATCHED\\",\\"serviceSlug\\":\\"plumbing\\",\\"alternativeSlugs\\":[],\\"detectedIssue\\":\\"Dripping faucet\\",\\"detectedIssues\\":[],\\"visualSummary\\":\\"Water drop at tap.\\",\\"severity\\":\\"MEDIUM\\",\\"confidence\\":0.95,\\"dangerous\\":false,\\"clarifyingQuestions\\":[],\\"recommendedAction\\":\\"Book Plumbing.\\",\\"safetyTip\\":\\"\\",\\"matchReason\\":\\"Visible tap drip.\\"}"
                      }]
                    }
                  }]
                }
                """;

        wireMock.stubFor(WireMock.post(urlPathEqualTo("/models/gemini-flash-lite-latest:generateContent"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(successBody)));

        MockMultipartFile file = new MockMultipartFile(
                "image", "tap.jpg", MediaType.IMAGE_JPEG_VALUE, new byte[]{1, 2, 3, 4}
        );

        mockMvc.perform(multipart("/api/v1/lens/analyze").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MATCHED"))
                .andExpect(jsonPath("$.matchedService.slug").value("plumbing"));

        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/models/gemini-3.5-flash-lite:generateContent")));
        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/models/gemini-flash-lite-latest:generateContent")));
    }
}
