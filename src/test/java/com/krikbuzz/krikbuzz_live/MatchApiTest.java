package com.krikbuzz.krikbuzz_live;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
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
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_match;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class MatchApiTest {

    @Autowired
    private MockMvc mvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String adminToken() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", "admin@krikbuzz.dev", "password", "adminpass123"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private String fanToken() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("email", "fan@krikbuzz.dev", "password", "fanpass123"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    @Test
    void matchesListsDemoMatch() throws Exception {
        mvc.perform(get("/api/matches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("demo"))
                .andExpect(jsonPath("$[0].status").value("live"))
                .andExpect(jsonPath("$[0].scoreboard.runs").exists());
    }

    @Test
    void ballsEndpointReturnsSortedBallsAndScoreboard() throws Exception {
        mvc.perform(get("/api/matches/demo/balls").param("since", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls").isArray())
                .andExpect(jsonPath("$.scoreboard.matchId").value("demo"));
    }

    @Test
    void chartsEndpointReturnsOversAndTotals() throws Exception {
        mvc.perform(get("/api/matches/demo/charts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchId").value("demo"))
                .andExpect(jsonPath("$.innings").value(1))
                .andExpect(jsonPath("$.overs").isArray())
                .andExpect(jsonPath("$.totalRuns").exists())
                .andExpect(jsonPath("$.totalWickets").exists())
                .andExpect(jsonPath("$.maxOvers").value(20))
                .andExpect(jsonPath("$.currentRunRate").exists())
                .andExpect(jsonPath("$.ballsRemaining").exists())
                .andExpect(jsonPath("$.projectedRuns").exists())
                .andExpect(jsonPath("$.batters").isArray());

        mvc.perform(get("/api/matches/demo/charts").param("innings", "0"))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/api/matches/nope/charts"))
                .andExpect(status().isNotFound());
    }

    @Test
    void scorecardEndpointReturnsFullAggregates() throws Exception {
        mvc.perform(get("/api/matches/demo/scorecard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchId").value("demo"))
                .andExpect(jsonPath("$.innings").value(1))
                .andExpect(jsonPath("$.runs").exists())
                .andExpect(jsonPath("$.wickets").exists())
                .andExpect(jsonPath("$.batting").isArray())
                .andExpect(jsonPath("$.bowling").isArray())
                .andExpect(jsonPath("$.fallOfWickets").isArray())
                .andExpect(jsonPath("$.overs").isArray())
                .andExpect(jsonPath("$.current.striker.batter").exists())
                .andExpect(jsonPath("$.current.nonStriker.batter").exists())
                .andExpect(jsonPath("$.current.bowler.bowler").exists());

        mvc.perform(get("/api/matches/demo/scorecard").param("innings", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.innings").value(1));

        mvc.perform(get("/api/matches/demo/scorecard").param("innings", "0"))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/api/matches/nope/scorecard"))
                .andExpect(status().isNotFound());
    }

    @Test
    void teamsEndpointReturnsBothSquads() throws Exception {
        mvc.perform(get("/api/matches/demo/teams"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matchId").value("demo"))
                .andExpect(jsonPath("$.teamA.name").value("India"))
                .andExpect(jsonPath("$.teamA.players.length()").value(12))
                .andExpect(jsonPath("$.teamA.players[0].name").value("R Sharma"))
                .andExpect(jsonPath("$.teamA.players[0].role").value("Batter"))
                .andExpect(jsonPath("$.teamB.name").value("Australia"))
                .andExpect(jsonPath("$.teamB.players.length()").value(12))
                .andExpect(jsonPath("$.teamB.players[0].name").value("M Starc"))
                .andExpect(jsonPath("$.teamB.players[0].role").value("Bowler"));

        mvc.perform(get("/api/matches/nope/teams"))
                .andExpect(status().isNotFound());
    }

    @Test
    void simulateAsFanIsForbidden() throws Exception {
        mvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + fanToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void simulateAsAdminProducesBallAndInvalidForceIs400() throws Exception {
        mvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seq").exists())
                .andExpect(jsonPath("$.matchId").value("demo"));

        mvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("force", "bogus"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("force must be wicket, six or null"));
    }

    @Test
    void badQueryParamIs400() throws Exception {
        mvc.perform(get("/api/matches/demo/balls").param("since", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid value for since"));
    }

    @Test
    void malformedRequestBodyIs400() throws Exception {
        mvc.perform(post("/api/matches/demo/simulate")
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not valid json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("malformed request body"));
    }

    @Test
    void simulateUnknownMatchIs404() throws Exception {
        mvc.perform(post("/api/matches/nope/simulate")
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());
    }
}
