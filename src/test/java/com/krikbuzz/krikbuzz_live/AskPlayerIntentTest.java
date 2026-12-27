package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.WicketType;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Ask intents grounded in the scorecard aggregates: player runs/wickets, top
 * scorer, top wicket-taker and the last-over run rate. Two overs are planted:
 * Over 1 (M Starc): 4, 1, 4, 4, wide, dot, wicket (V Kohli b Starc) = 14 runs.
 * Over 2 (P Cummins): 4, 1, 4, dot, wicket (B Rahul c b Cummins), dot = 9 runs.
 */
@SpringBootTest(properties = {
        "spring.task.scheduling.enabled=false",
        // The simulator's first tick runs at startup; push the next one far out so it
        // cannot add stray balls while the planted innings is being asserted on.
        "app.simulator.fixed-delay-ms=3600000",
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_ask_player;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class AskPlayerIntentTest {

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

    private void plant(int over, int ballInOver, BallType type, int runsOffBat, int extras,
                       boolean wicket, WicketType wicketType, String batter, String bowler) {
        int seq = ballRepository.findTopByMatchIdOrderBySeqDesc("demo")
                .map(Ball::getSeq).orElse(0) + 1;
        ballRepository.save(new Ball("demo", seq, 1, over, ballInOver, type, runsOffBat, extras,
                runsOffBat + extras, wicket, wicketType, batter, bowler));
    }

    @org.junit.jupiter.api.BeforeEach
    void resetInnings() {
        ballRepository.deleteAll();
    }

    private void plantTwoOvers() {
        // Over 1, M Starc.
        plant(1, 1, BallType.LEGAL, 4, 0, false, null, "R Sharma", "M Starc");
        plant(1, 2, BallType.LEGAL, 1, 0, false, null, "R Sharma", "M Starc");   // swap -> V Kohli
        plant(1, 3, BallType.LEGAL, 4, 0, false, null, "V Kohli", "M Starc");
        plant(1, 4, BallType.LEGAL, 4, 0, false, null, "V Kohli", "M Starc");
        plant(1, 4, BallType.WIDE, 0, 1, false, null, "V Kohli", "M Starc");
        plant(1, 5, BallType.LEGAL, 0, 0, false, null, "V Kohli", "M Starc");
        plant(1, 6, BallType.LEGAL, 0, 0, true, WicketType.BOWLED, "V Kohli", "M Starc");
        // Over 2, P Cummins. End of over 1: R Sharma on strike, B Rahul non-striker.
        plant(2, 1, BallType.LEGAL, 4, 0, false, null, "R Sharma", "P Cummins");
        plant(2, 2, BallType.LEGAL, 1, 0, false, null, "R Sharma", "P Cummins");  // swap -> B Rahul
        plant(2, 3, BallType.LEGAL, 4, 0, false, null, "B Rahul", "P Cummins");
        plant(2, 4, BallType.LEGAL, 0, 0, false, null, "B Rahul", "P Cummins");
        plant(2, 5, BallType.LEGAL, 0, 0, true, WicketType.CAUGHT, "B Rahul", "P Cummins");
        plant(2, 6, BallType.LEGAL, 0, 0, false, null, "S Iyer", "P Cummins");
    }

    @Test
    void playerRunsQuestionIsGroundedInTheBattingCard() throws Exception {
        plantTwoOvers();
        assertThat(ask("How many runs did Kohli score?"))
                .isEqualTo("V Kohli has scored 8 runs off 4 balls (strike rate 200.00, 2 fours, 0 sixes).");
        assertThat(ask("How many runs has R Sharma scored?"))
                .isEqualTo("R Sharma has scored 10 runs off 4 balls (strike rate 250.00, 2 fours, 0 sixes).");
        // A squad player who has not batted yet gets a grounded "not batted" answer.
        assertThat(ask("How many runs did Bumrah score?"))
                .isEqualTo("J Bumrah has not batted yet in this innings.");
    }

    @Test
    void playerWicketsQuestionIsGroundedInTheBowlingFigures() throws Exception {
        plantTwoOvers();
        assertThat(ask("How many wickets does Starc have?"))
                .isEqualTo("M Starc has taken 1 wicket for 14 runs from 1.0 overs (economy 14.00).");
        assertThat(ask("How many wickets has Cummins taken?"))
                .isEqualTo("P Cummins has taken 1 wicket for 9 runs from 1.0 overs (economy 9.00).");
        // A bowler who has not bowled a ball yet.
        assertThat(ask("How many wickets does Maxwell have?"))
                .isEqualTo("G Maxwell has not bowled yet in this innings.");
    }

    @Test
    void topScorerAndTopWicketTakerIntents() throws Exception {
        plantTwoOvers();
        assertThat(ask("Who is the top scorer?"))
                .isEqualTo("R Sharma is the top scorer with 10 runs off 4 balls.");
        assertThat(ask("Who has the most wickets?"))
                .isEqualTo("P Cummins leads the bowling with 1 wicket for 9 runs.");
    }

    @Test
    void lastOverRunRateIntent() throws Exception {
        plantTwoOvers();
        assertThat(ask("What is the run rate in the last over?"))
                .isEqualTo("Over 2 had a run rate of 9.00 (9 runs from 6 balls).");
        assertThat(ask("How many runs in the last over?"))
                .isEqualTo("Over 2 brought 9 runs.");
    }
}
