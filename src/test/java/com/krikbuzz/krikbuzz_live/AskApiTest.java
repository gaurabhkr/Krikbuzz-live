package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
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
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_ask;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class AskApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private BallRepository ballRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String fanToken() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", "fan@krikbuzz.dev", "password", "fanpass123"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private String ask(String question) throws Exception {
        MvcResult result = mvc.perform(post("/api/matches/demo/ask")
                        .header("Authorization", "Bearer " + fanToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("question", question))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("answer").asText();
    }

    @Test
    void scoreQuestionIsGroundedInStoredData() throws Exception {
        // Plant 3 legal fours (auto-increment seq).
        for (int i = 0; i < 3; i++) {
            int seq = ballRepository.findTopByMatchIdOrderBySeqDesc("demo")
                    .map(Ball::getSeq).orElse(0) + 1;
            ballRepository.save(new Ball("demo", seq, 1, 1, seq, BallType.LEGAL, 4, 0, 4,
                    false, null, "Batter", "Bowler"));
        }
        // The answer must match the numbers actually stored (grounding check).
        long storedRuns = ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 1)
                .stream().mapToLong(Ball::getTotalRuns).sum();
        String answer = ask("What is the score?");
        assertThat(answer).contains(String.valueOf(storedRuns)).contains("0");
    }

    @Test
    void unanswerableQuestionIsRefused() throws Exception {
        String answer = ask("Who will win the real World Cup in 2030?");
        assertThat(answer).isEqualTo("I can only answer questions about this match's data.");
    }
}
