package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.krikbuzz_live.chat.ChatMessageRepository;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
        "spring.task.scheduling.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_chat;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class ChatApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ChatMessageRepository messageRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String signupAndToken(String email) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", email, "password", "password123", "name", "Fan"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    @Test
    void chatRequiresAuth() throws Exception {
        mvc.perform(post("/api/matches/demo/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"hello\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void postApprovedMessage() throws Exception {
        String token = signupAndToken("chat1@example.com");
        mvc.perform(post("/api/matches/demo/chat")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"Great shot!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("approved"))
                .andExpect(jsonPath("$.text").value("Great shot!"))
                .andExpect(jsonPath("$.userName").value("Fan"));

        mvc.perform(get("/api/matches/demo/messages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].text").value("Great shot!"))
                .andExpect(jsonPath("$[0].userName").value("Fan"));
    }

    @Test
    void blockedMessageIs422AndNotPersisted() throws Exception {
        long before = messageRepository.count();
        String token = signupAndToken("chat2@example.com");
        mvc.perform(post("/api/matches/demo/chat")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"you are an idiot\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("message blocked"));
        assertThat(messageRepository.count()).isEqualTo(before);
    }

    @Test
    void rateLimitExceededIs429() throws Exception {
        String token = signupAndToken("chat3@example.com");
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/matches/demo/chat")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"text\":\"msg " + i + "\"}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(post("/api/matches/demo/chat")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"one too many\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("rate limit exceeded: 5 messages per 10 seconds"));
    }

    @Test
    void oversizedMessageIs400() throws Exception {
        String token = signupAndToken("chat4@example.com");
        String longText = "x".repeat(501);
        mvc.perform(post("/api/matches/demo/chat")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"" + longText + "\"}"))
                .andExpect(status().isBadRequest());
    }
}
