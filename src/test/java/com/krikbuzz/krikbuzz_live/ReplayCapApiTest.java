package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * A stale/new client (since=0) must get only the most recent `app.replay.max-balls`
 * balls, never the entire match history — while the scorecard stays exact.
 */
@SpringBootTest(properties = {
        "app.simulator.fixed-delay-ms=600000",
        "app.replay.max-balls=5",
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_replay_cap;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class ReplayCapApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private BallRepository ballRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void seedTwelveBalls() {
        // The simulator may have produced a startup ball; reset so seqs are exactly 1..12.
        ballRepository.deleteAll();
        List<Ball> balls = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            balls.add(new Ball("demo", i, 1, (i - 1) / 6 + 1, (i - 1) % 6 + 1,
                    BallType.LEGAL, 1, 0, 1, false, null, "Batter", "Bowler"));
        }
        ballRepository.saveAll(balls);
    }

    private JsonNode getBalls(String since) throws Exception {
        MvcResult result = mvc.perform(get("/api/matches/demo/balls").param("since", since))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void sinceZeroReturnsOnlyTheMostRecentBallsButScorecardStaysExact() throws Exception {
        JsonNode body = getBalls("0");
        JsonNode balls = body.get("balls");

        assertThat(balls.size()).isEqualTo(5);
        List<Integer> seqs = new ArrayList<>();
        balls.forEach(b -> seqs.add(b.get("seq").asInt()));
        assertThat(seqs).containsExactly(8, 9, 10, 11, 12);

        // Scorecard is computed from the DB, not from the capped replay list.
        assertThat(body.get("scoreboard").get("runs").asInt()).isEqualTo(12);
    }

    @Test
    void recentSinceIsHonouredInFull() throws Exception {
        JsonNode balls = getBalls("10").get("balls");

        assertThat(balls.size()).isEqualTo(2);
        List<Integer> seqs = new ArrayList<>();
        balls.forEach(b -> seqs.add(b.get("seq").asInt()));
        assertThat(seqs).containsExactly(11, 12);
    }
}
