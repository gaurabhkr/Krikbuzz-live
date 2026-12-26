package com.krikbuzz.krikbuzz_live.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = {
        "spring.task.scheduling.enabled=false",
        "app.ai.commentary-bank.enabled=false",
        "app.ai.commentary-bank.spacing-ms=0",
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_llm;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
class LlmClientTest {

    private static final HttpServer STUB = startStub();
    private static final String BASE_URL = "http://127.0.0.1:" + STUB.getAddress().getPort() + "/v1";

    @Autowired
    private LlmClient llm;

    @Autowired
    private AiUsageLogRepository usageLog;

    @Autowired
    private CommentaryService commentaryService;

    private static HttpServer startStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/chat/completions", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                if (body.contains("FAIL500")) {
                    exchange.sendResponseHeaders(500, -1);
                    exchange.close();
                    return;
                }
                String json = """
                        {"choices":[{"message":{"content":"{batter} works it off {bowler} with real intent.\\n{bowler} is put under pressure by {batter}."}}],
                         "usage":{"prompt_tokens":12,"completion_tokens":7}}
                        """;
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void llmProperties(DynamicPropertyRegistry registry) {
        registry.add("app.ai.api-key", () -> "test-key");
        registry.add("app.ai.base-url", () -> BASE_URL);
        registry.add("app.ai.model", () -> "test-model");
    }

    @AfterAll
    static void stopStub() {
        STUB.stop(0);
    }

    private Ball six() {
        return new Ball("demo", 1, 1, 2, 3, BallType.LEGAL, 6, 0, 6,
                false, null, "R Sharma", "M Starc");
    }

    @Test
    void chatReturnsTextAndLogsUsage() {
        long before = usageLog.count();
        String out = llm.chat("ask", "system", "user");
        assertThat(out).isEqualTo("{batter} works it off {bowler} with real intent.\n{bowler} is put under pressure by {batter}.");
        List<AiUsageLog> rows = usageLog.findAll();
        assertThat(rows).hasSize((int) before + 1);
        AiUsageLog row = rows.get(rows.size() - 1);
        assertThat(row.getEndpoint()).isEqualTo("ask");
        assertThat(row.getModel()).isEqualTo("test-model");
        assertThat(row.getPromptTokens()).isEqualTo(12);
        assertThat(row.getCompletionTokens()).isEqualTo(7);
        assertThat(row.getLatencyMs()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void failedCallReturnsNullAndStillLogs() {
        long before = usageLog.count();
        assertThat(llm.chat("ask", "system", "FAIL500")).isNull();
        List<AiUsageLog> rows = usageLog.findAll();
        assertThat(rows).hasSize((int) before + 1);
        AiUsageLog row = rows.get(rows.size() - 1);
        assertThat(row.getEndpoint()).isEqualTo("ask");
        assertThat(row.getPromptTokens()).isZero();
        assertThat(row.getCompletionTokens()).isZero();
    }

    @Test
    void noKeyMakesNoCallAndLogsNothing() {
        long before = usageLog.count();
        LlmClient keyless = new LlmClient("", BASE_URL, "test-model", "low", 500, usageLog);
        assertThat(keyless.available()).isFalse();
        assertThat(keyless.chat("ask", "system", "user")).isNull();
        assertThat(usageLog.count()).isEqualTo(before);
    }

    @Test
    void startupBankGetsLinesForEveryArchetypeAndUsesThem() {
        commentaryService.generateBank();
        assertThat(commentaryService.bankSize()).isEqualTo(CommentaryService.Archetype.values().length);
        String line = commentaryService.line(six());
        assertThat(line).contains("R Sharma").contains("M Starc");
        long commentaryRows = usageLog.findAll().stream().filter(r -> "commentary".equals(r.getEndpoint())).count();
        assertThat(commentaryRows).isEqualTo(CommentaryService.Archetype.values().length);
    }
}
