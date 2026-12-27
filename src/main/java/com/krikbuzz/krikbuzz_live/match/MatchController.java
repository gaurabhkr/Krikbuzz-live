package com.krikbuzz.krikbuzz_live.match;

import com.krikbuzz.krikbuzz_live.ai.CommentaryService;
import com.krikbuzz.krikbuzz_live.common.ApiException;
import com.krikbuzz.krikbuzz_live.sim.SimulatorService;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches")
public class MatchController {

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final ScorecardService scorecardService;
    private final ChartService chartService;
    private final SimulatorService simulatorService;
    private final CommentaryService commentaryService;
    private final int replayMaxBalls;

    public MatchController(MatchRepository matchRepository, BallRepository ballRepository,
                           ScorecardService scorecardService, ChartService chartService,
                           SimulatorService simulatorService, CommentaryService commentaryService,
                           @Value("${app.replay.max-balls:300}") int replayMaxBalls) {
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.scorecardService = scorecardService;
        this.chartService = chartService;
        this.simulatorService = simulatorService;
        this.commentaryService = commentaryService;
        this.replayMaxBalls = replayMaxBalls;
    }

    @GetMapping
    public List<Map<String, Object>> matches() {
        return matchRepository.findAll().stream()
                .map(this::matchSummary)
                .toList();
    }

    @GetMapping("/{matchId}")
    public Map<String, Object> match(@PathVariable String matchId) {
        Match match = requireMatch(matchId);
        return matchSummary(match);
    }

    @GetMapping("/{matchId}/balls")
    public Map<String, Object> balls(@PathVariable String matchId,
                                     @RequestParam(defaultValue = "0") int since) {
        requireMatch(matchId);
        // Catch-up is capped to the most recent `replayMaxBalls` so a first-time
        // visitor (since=0) never downloads the entire match history — unbounded
        // payloads would risk server memory and Render's monthly bandwidth.
        // The scorecard is computed from the DB, not from this list, so it stays exact.
        int maxSeq = ballRepository.findTopByMatchIdOrderBySeqDesc(matchId)
                .map(Ball::getSeq).orElse(0);
        int effectiveSince = Math.max(since, maxSeq - replayMaxBalls);
        List<Ball> balls = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, effectiveSince);
        balls.forEach(ball -> ball.setCommentary(commentaryService.line(ball)));
        Match match = requireMatch(matchId);
        return Map.of(
                "balls", balls,
                "scoreboard", scorecardService.scoreboard(matchId, match.getCurrentInnings()));
    }

    @GetMapping("/{matchId}/charts")
    public ChartService.Charts charts(@PathVariable String matchId,
                                      @RequestParam(required = false) Integer innings) {
        Match match = requireMatch(matchId);
        int resolved = innings == null ? match.getCurrentInnings() : innings;
        if (resolved < 1) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "innings must be at least 1");
        }
        return chartService.charts(matchId, resolved);
    }

    @GetMapping("/{matchId}/scorecard")
    public ScorecardService.FullScorecard scorecard(@PathVariable String matchId,
                                                    @RequestParam(required = false) Integer innings) {
        Match match = requireMatch(matchId);
        int resolved = innings == null ? match.getCurrentInnings() : innings;
        if (resolved < 1) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "innings must be at least 1");
        }
        return scorecardService.fullScorecard(matchId, resolved);
    }

    @GetMapping("/{matchId}/teams")
    public Map<String, Object> teams(@PathVariable String matchId) {
        requireMatch(matchId);
        return Map.of(
                "matchId", matchId,
                "teamA", Teams.TEAM_A,
                "teamB", Teams.TEAM_B);
    }

    @PostMapping("/{matchId}/simulate")
    @PreAuthorize("hasRole('ADMIN')")
    public Ball simulate(@PathVariable String matchId, @RequestBody(required = false) SimulateRequest request) {
        requireMatch(matchId);
        SimulatorService.Force force = null;
        if (request != null && request.force() != null) {
            try {
                force = SimulatorService.Force.valueOf(request.force().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "force must be wicket, six or null");
            }
        }
        return simulatorService.produce(force);
    }

    public record SimulateRequest(String force) {
    }

    private Match requireMatch(String matchId) {
        return matchRepository.findById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "match not found"));
    }

    private Map<String, Object> matchSummary(Match match) {
        ScorecardService.Scoreboard board = scorecardService.scoreboard(match.getId(), match.getCurrentInnings());
        return Map.of(
                "id", match.getId(),
                "status", match.getStatus(),
                "currentInnings", match.getCurrentInnings(),
                "scoreboard", board);
    }
}
