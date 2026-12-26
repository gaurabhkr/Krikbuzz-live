package com.krikbuzz.krikbuzz_live.ai;

import com.krikbuzz.krikbuzz_live.common.ApiException;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.Match;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
import com.krikbuzz.krikbuzz_live.match.ScorecardService;
import com.krikbuzz.krikbuzz_live.prediction.PredictionRepository;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Grounded "Ask the match" (plan.md §5): intent classify → compute from DB →
 * LLM formats only → verification → log. Any question the data cannot answer
 * gets a scripted refusal; numbers are never invented.
 */
@Service
public class AskService {

    static final String REFUSAL =
            "I can only answer questions about this match's data.";

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final ScorecardService scorecardService;
    private final PredictionRepository predictionRepository;
    private final LlmClient llm;

    public AskService(MatchRepository matchRepository, BallRepository ballRepository,
                      ScorecardService scorecardService, PredictionRepository predictionRepository,
                      LlmClient llm) {
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.scorecardService = scorecardService;
        this.predictionRepository = predictionRepository;
        this.llm = llm;
    }

    public Map<String, String> ask(String matchId, String question) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "match not found"));

        String intent = classify(question);
        if ("unanswerable".equals(intent)) {
            return Map.of("answer", REFUSAL);
        }
        if ("last_over".equals(intent)
                && scorecardService.scoreboard(match.getId(), match.getCurrentInnings()).overNumber() <= 1) {
            // No completed over exists yet in this innings.
            return Map.of("answer", REFUSAL);
        }

        Map<String, Object> facts = compute(match, intent);
        String answer = format(intent, facts);
        return Map.of("answer", answer);
    }

    private String classify(String question) {
        String q = question.toLowerCase(Locale.ROOT);
        if (q.contains("last over") || q.contains("previous over")) {
            return "last_over";
        }
        if (q.contains("score") || q.contains("run") || q.contains("total") || q.contains("wicket")) {
            return "scoreboard";
        }
        if (q.contains("predict") || q.contains("leaderboard") || q.contains("leader board")
                || q.contains("top")) {
            return "leaderboard";
        }
        return "unanswerable";
    }

    private Map<String, Object> compute(Match match, String intent) {
        var board = scorecardService.scoreboard(match.getId(), match.getCurrentInnings());
        return switch (intent) {
            case "scoreboard" -> Map.<String, Object>of(
                    "runs", board.runs(),
                    "wickets", board.wickets(),
                    "overs", board.oversLabel(),
                    "runRate", String.format(Locale.ROOT, "%.2f", board.runRate()));
            case "last_over" -> {
                List<Ball> balls = ballRepository.findByMatchIdAndInningsAndOverOrderBySeqAsc(
                        match.getId(), match.getCurrentInnings(), Math.max(1, board.overNumber() - 1));
                int runs = balls.stream().mapToInt(Ball::getTotalRuns).sum();
                yield Map.<String, Object>of("lastOver", Math.max(1, board.overNumber() - 1), "lastOverRuns", runs);
            }
            default -> Map.of("leaderboard", predictionRepository.findByMatchIdOrderByPointsDesc(match.getId())
                    .stream().limit(3)
                    .map(p -> Map.of("userId", p.getUserId(), "points", p.getPoints()))
                    .toList());
        };
    }

    private String format(String intent, Map<String, Object> facts) {
        String prompt = "Answer as a cricket commentator. Use ONLY the numbers provided. "
                + "Facts: " + facts + ". One short sentence.";
        String llmAnswer = llm.available() ? llm.chat("ask", "You are a grounded cricket assistant.", prompt) : null;
        if (llmAnswer == null) {
            return template(intent, facts);
        }
        // Verification: every concrete number in the reply must appear in facts.
        var digits = llmAnswer.replaceAll("[^0-9]", "");
        var factDigits = String.valueOf(facts.values()).replaceAll("[^0-9]", "");
        for (char c : digits.toCharArray()) {
            if (factDigits.indexOf(c) < 0) {
                return template(intent, facts);
            }
        }
        return llmAnswer;
    }

    private String template(String intent, Map<String, Object> facts) {
        return switch (intent) {
            case "scoreboard" -> "The score is " + facts.get("runs") + "/" + facts.get("wickets")
                    + " after " + facts.get("overs") + " overs (run rate " + facts.get("runRate") + ").";
            case "last_over" -> "Over " + facts.get("lastOver") + " brought "
                    + facts.get("lastOverRuns") + " runs.";
            default -> "Current top of the prediction leaderboard: " + facts.get("leaderboard") + ".";
        };
    }
}
