package com.krikbuzz.krikbuzz_live.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Minimal OpenAI-compatible chat client (Groq etc.). Returns null on any
 * failure so callers always degrade to templates — AI is never on the
 * critical path (plan.md §5).
 */
@Component
public class LlmClient {

    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final HttpClient http;
    private final JsonMapper json = new JsonMapper();

    public LlmClient(@Value("${app.ai.api-key:}") String apiKey,
                     @Value("${app.ai.base-url:https://api.groq.com/openai/v1}") String baseUrl,
                     @Value("${app.ai.model:llama-3.3-70b-versatile}") String model) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.model = model;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public boolean available() {
        return apiKey != null && !apiKey.isBlank();
    }

    /** Returns assistant text, or null on error/quota/network. */
    public String chat(String system, String user) {
        if (!available()) {
            return null;
        }
        try {
            Map<String, Object> body = Map.of(
                    "model", model,
                    "messages", List.of(
                            Map.of("role", "system", "content", system),
                            Map.of("role", "user", "content", user)),
                    "temperature", 0.6,
                    "max_tokens", 120);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return null;
            }
            var root = json.readTree(response.body());
            return root.path("choices").path(0).path("message").path("content").asString(null);
        } catch (Exception e) {
            return null;
        }
    }
}
