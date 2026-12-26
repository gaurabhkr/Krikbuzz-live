package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import java.util.Map;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
        "spring.task.scheduling.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_ask_lastover;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AskLastOverTest {

    private static final String REFUSAL = "I can only answer questions about this match's data.";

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

    private void plantLegalBall(int over, int runs) {
        int seq = ballRepository.findTopByMatchIdOrderBySeqDesc("demo")
                .map(Ball::getSeq).orElse(0) + 1;
        int ballInOver = (int) (ballRepository.countByMatchIdAndInningsAndOver("demo", 1, over) % 6) + 1;
        ballRepository.save(new Ball("demo", seq, 1, over, ballInOver, BallType.LEGAL, runs, 0, runs,
                false, null, "Batter", "Bowler"));
    }

    @Test
    @Order(1)
    void lastOverIsRefusedDuringFirstOver() throws Exception {
        assertThat(ask("How many runs in the last over?")).isEqualTo(REFUSAL);
    }

    @Test
    @Order(2)
    void lastOverQuestionRoutesToLastCompletedOver() throws Exception {
        // Over 1: 6 x 4 = 24 runs. Over 2: 6 x 1 = 6 runs (the last completed over).
        for (int i = 0; i < 6; i++) {
            plantLegalBall(1, 4);
        }
        for (int i = 0; i < 6; i++) {
            plantLegalBall(2, 1);
        }

        String answer = ask("How many runs in the last over?");
        assertThat(answer).isEqualTo("Over 2 brought 6 runs.");
    }
}
