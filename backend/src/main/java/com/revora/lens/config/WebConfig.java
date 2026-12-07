package com.revora.lens.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final RevoraProperties properties;

    public WebConfig(RevoraProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        String[] origins = properties.corsAllowedOrigins() != null
                ? properties.corsAllowedOrigins().toArray(String[]::new)
                : new String[]{"http://localhost:5173"};

        registry.addMapping("/api/**")
                .allowedOrigins(origins)
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }

    @Bean
    public RestClient geminiRestClient(RestClient.Builder builder) {
        int timeoutSeconds = properties.gemini() != null && properties.gemini().timeoutSeconds() > 0
                ? Math.min(properties.gemini().timeoutSeconds(), 9)
                : 9;

        String baseUrl = properties.gemini() != null && properties.gemini().baseUrl() != null
                ? properties.gemini().baseUrl()
                : "https://generativelanguage.googleapis.com/v1beta";

        HttpClient httpClient = HttpClient.newBuilder()
                .version(baseUrl.startsWith("https://") ? HttpClient.Version.HTTP_2 : HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build();

        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));

        return builder
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }
}
