package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.Match;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
import com.krikbuzz.krikbuzz_live.prediction.PredictionRepository;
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
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_pred;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class PredictionApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private BallRepository ballRepository;

    @Autowired
    private PredictionRepository predictionRepository;

    @Autowired
    private MatchRepository matchRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String signupAndToken(String email) throws Exception {
        return signupAndToken(email, "Fan");
    }

    private String signupAndToken(String email, String name) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", email, "password", "password123", "name", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    /** Puts the demo match in the given innings (the API only accepts the current innings). */
    private void currentInnings(int innings) {
        Match match = matchRepository.findById("demo").orElseGet(() -> matchRepository.save(new Match("demo")));
        match.setCurrentInnings(innings);
        matchRepository.save(match);
    }

    /** Adds a legal ball; seq is auto-assigned (monotonic across all tests). */
    private void plantBall(int innings, int over, int runs) {
        plantBall(innings, over, runs, false);
    }

    private void plantBall(int innings, int over, int runs, boolean wicket) {
        int seq = ballRepository.findTopByMatchIdOrderBySeqDesc("demo")
                .map(Ball::getSeq).orElse(0) + 1;
        int ballInOver = (int) (ballRepository.countByMatchIdAndInningsAndOver("demo", innings, over) % 6) + 1;
        ballRepository.save(new Ball("demo", seq, innings, over, ballInOver, BallType.LEGAL, runs, 0, runs,
                wicket, null, "Batter", "Bowler"));
    }

    private JsonNode leaderboard() throws Exception {
        MvcResult result = mvc.perform(get("/api/matches/demo/leaderboard"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static JsonNode rowFor(JsonNode rows, String userName) {
        for (JsonNode row : rows) {
            if (userName.equals(row.path("userName").asText())) {
                return row;
            }
        }
        return null;
    }

    @Test
    void predictionRequiresAuth() throws Exception {
        mvc.perform(post("/api/matches/demo/predictions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":1,\"bucket\":0}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createPredictionBeforeOverStarts() throws Exception {
        currentInnings(1);
        String token = signupAndToken("pred1@example.com");

        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":3,\"bucket\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bucket").value(0))
                .andExpect(jsonPath("$.over").value(3));

        // Duplicate for the same over → 409.
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":3,\"bucket\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("prediction already exists for this over"));
    }

    @Test
    void predictionLockedOnceOverStarted() throws Exception {
        // Innings 2, over 1 starts with its first legal ball (score reads "0.1" — the
        // 14th-over analogue of a scoreboard showing 13.2 and over 14 already locked).
        currentInnings(2);
        plantBall(2, 1, 0);

        String token = signupAndToken("pred2@example.com");
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":2,\"over\":1,\"bucket\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("prediction locked: over already started"));

        // Over 2 of the same innings is still open.
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":2,\"over\":2,\"bucket\":0}"))
                .andExpect(status().isOk());
    }

    @Test
    void wideOnlyDoesNotLockOver() throws Exception {
        // A wide alone does not start the over (legal-only lock).
        currentInnings(5);
        int seq = ballRepository.findTopByMatchIdOrderBySeqDesc("demo")
                .map(Ball::getSeq).orElse(0) + 1;
        ballRepository.save(new Ball("demo", seq, 5, 1, 1, BallType.WIDE, 0, 1, 1,
                false, null, "Batter", "Bowler"));

        String token = signupAndToken("pred5@example.com");
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":5,\"over\":1,\"bucket\":0}"))
                .andExpect(status().isOk());
    }

    @Test
    void predictionForOtherInningsIsRejected() throws Exception {
        currentInnings(3);
        String token = signupAndToken("predstale@example.com");
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":2,\"over\":4,\"bucket\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("predictions are only open for the current innings"));
    }

    @Test
    void missingPredictionFieldsIs400() throws Exception {
        String token = signupAndToken("pred6@example.com");
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("malformed request body"));
    }

    @Test
    void invalidBucketIs400() throws Exception {
        String token = signupAndToken("pred3@example.com");
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":3,\"over\":1,\"bucket\":9}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void leaderboardScoresCompletedOver() throws Exception {
        // Predict first (over still open), then complete over 1 of innings 4
        // with exactly 12 runs → bucket 2 (11+).
        currentInnings(4);
        String token = signupAndToken("pred4@example.com", "Exact Fan");
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":4,\"over\":1,\"bucket\":2}"))
                .andExpect(status().isOk());

        for (int i = 0; i < 6; i++) {
            plantBall(4, 1, 2);
        }

        JsonNode rows = leaderboard();
        assertThat(rows.get(0).path("points").asInt()).isEqualTo(10); // exact bucket → 10
        assertThat(rowFor(rows, "Exact Fan").path("points").asInt()).isEqualTo(10);
        assertThat(rowFor(rows, "Exact Fan").path("userId").asLong()).isPositive();

        assertThat(predictionRepository.findAll()).isNotEmpty();
    }

    @Test
    void leaderboardShowsUserNamesNotIds() throws Exception {
        currentInnings(1);
        String token = signupAndToken("predname@example.com", "Asha Verma");
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":5,\"bucket\":0}"))
                .andExpect(status().isOk());

        JsonNode rows = leaderboard();
        JsonNode row = rowFor(rows, "Asha Verma");
        assertThat(row).isNotNull();
        assertThat(row.path("userName").asText()).isEqualTo("Asha Verma");
        assertThat(row.path("points").asInt()).isBetween(0, 10);
        // The raw fallback ("User #id") must not leak when the user has a name.
        for (JsonNode entry : rows) {
            assertThat(entry.path("userName").asText()).doesNotStartWith("User #");
        }
    }

    @Test
    void predictionRejectedOnceInningsIsComplete() throws Exception {
        // Innings 6 is all out: 6 legal balls in over 1 + 4 legal balls in over 2.
        currentInnings(6);
        for (int i = 0; i < 6; i++) {
            plantBall(6, 1, 0, true);
        }
        for (int i = 0; i < 4; i++) {
            plantBall(6, 2, 2, true);
        }

        String token = signupAndToken("predallout@example.com", "Allout Fan");
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":6,\"over\":3,\"bucket\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("innings complete: no more overs to predict"));
    }

    @Test
    void wicketShortenedFinalOverStillScores() throws Exception {
        // Innings 7 ends all out 4 balls into over 2 (8 runs in that over = bucket 1).
        // Over 2 never reaches 6 legal balls, but the innings is over — so it scores.
        currentInnings(7);
        String token = signupAndToken("predshort@example.com", "Short Over Fan");
        mvc.perform(post("/api/matches/demo/predictions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":7,\"over\":2,\"bucket\":1}"))
                .andExpect(status().isOk());

        for (int i = 0; i < 6; i++) {
            plantBall(7, 1, 0, true);
        }
        for (int i = 0; i < 4; i++) {
            plantBall(7, 2, 2, true);
        }

        JsonNode rows = leaderboard();
        JsonNode row = rowFor(rows, "Short Over Fan");
        assertThat(row).isNotNull();
        assertThat(row.path("points").asInt()).isEqualTo(10);
    }
}
