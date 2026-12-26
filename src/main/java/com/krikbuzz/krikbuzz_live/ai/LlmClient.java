package com.krikbuzz.krikbuzz_live.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Minimal OpenAI-compatible chat client (Groq etc.). Returns null on any
 * failure so callers always degrade to templates — AI is never on the
 * critical path (plan.md §5). Every attempt is recorded in ai_usage_log.
 */
@Component
public class LlmClient {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);

    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final String reasoningEffort;
    private final int maxTokens;
    private final HttpClient http;
    private final JsonMapper json = new JsonMapper();
    private final AiUsageLogRepository usageLog;

    public LlmClient(@Value("${app.ai.api-key:}") String apiKey,
                     @Value("${app.ai.base-url:https://api.groq.com/openai/v1}") String baseUrl,
                     @Value("${app.ai.model:openai/gpt-oss-20b}") String model,
                     @Value("${app.ai.reasoning-effort:low}") String reasoningEffort,
                     @Value("${app.ai.max-tokens:500}") int maxTokens,
                     AiUsageLogRepository usageLog) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.model = model;
        this.reasoningEffort = reasoningEffort;
        this.maxTokens = maxTokens;
        this.usageLog = usageLog;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public boolean available() {
        return apiKey != null && !apiKey.isBlank();
    }

    /**
     * Returns assistant text, or null on error/quota/network.
     *
     * @param endpoint ai_usage_log endpoint label: commentary / ask / moderation
     */
    public String chat(String endpoint, String system, String user) {
        if (!available()) {
            return null;
        }
        long started = System.nanoTime();
        int promptTokens = 0;
        int completionTokens = 0;
        try {
            Map<String, Object> body = new HashMap<>();
            body.put("model", model);
            body.put("messages", List.of(
                    Map.of("role", "system", "content", system),
                    Map.of("role", "user", "content", user)));
            body.put("temperature", 0.6);
            body.put("max_tokens", maxTokens);
            if (reasoningEffort != null && !reasoningEffort.isBlank()) {
                // gpt-oss on Groq spends tokens on hidden reasoning otherwise; "low" keeps replies short/fast.
                body.put("reasoning_effort", reasoningEffort);
            }
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("LLM call failed (endpoint={}): HTTP {} {}",
                        endpoint, response.statusCode(), abbreviate(response.body()));
                return null;
            }
            JsonNode root = json.readTree(response.body());
            promptTokens = root.path("usage").path("prompt_tokens").asInt(0);
            completionTokens = root.path("usage").path("completion_tokens").asInt(0);
            return root.path("choices").path(0).path("message").path("content").asString(null);
        } catch (Exception e) {
            log.warn("LLM call failed (endpoint={}): {}", endpoint, e.toString());
            return null;
        } finally {
            logUsage(endpoint, promptTokens, completionTokens,
                    (int) ((System.nanoTime() - started) / 1_000_000));
        }
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 240 ? text : text.substring(0, 240) + "…";
    }

    private void logUsage(String endpoint, int promptTokens, int completionTokens, int latencyMs) {
        if (usageLog == null) {
            return;
        }
        try {
            usageLog.save(new AiUsageLog(endpoint, model, promptTokens, completionTokens, latencyMs));
        } catch (RuntimeException e) {
            // usage logging must never break the caller or the feed
        }
    }
}
