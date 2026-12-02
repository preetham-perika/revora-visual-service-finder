package com.revora.lens;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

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

    @Test
    void healthAndServicesCatalogWork() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.catalogSize").value(11));

        mockMvc.perform(get("/api/v1/services"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].slug").value("plumbing"));
    }

    @Test
    void analyzeImageMatchesServiceAndReturnsRedirectTarget() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "image",
                "leaking-pipe.jpg",
                MediaType.IMAGE_JPEG_VALUE,
                new byte[]{1, 2, 3, 4}
        );

        mockMvc.perform(multipart("/api/v1/lens/analyze")
                        .file(file)
                        .param("hint", "water leaking under kitchen sink pipe"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchedService.slug").value("plumbing"))
                .andExpect(jsonPath("$.redirectTarget.internalPath").isNotEmpty())
                .andExpect(jsonPath("$.redirectTarget.externalUrl").value("https://therevora.in/#services"));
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
    }
}
