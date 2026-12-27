package com.krikbuzz.krikbuzz_live.ai;

import com.krikbuzz.krikbuzz_live.common.ApiException;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.Match;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
import com.krikbuzz.krikbuzz_live.match.ScorecardService;
import com.krikbuzz.krikbuzz_live.match.ScorecardService.BatterCard;
import com.krikbuzz.krikbuzz_live.match.ScorecardService.BowlerCard;
import com.krikbuzz.krikbuzz_live.match.ScorecardService.FullScorecard;
import com.krikbuzz.krikbuzz_live.match.Teams;
import com.krikbuzz.krikbuzz_live.prediction.PredictionRepository;
import java.util.Comparator;
import java.util.LinkedHashMap;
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
        if (("last_over".equals(intent) || "last_over_rate".equals(intent))
                && scorecardService.scoreboard(match.getId(), match.getCurrentInnings()).overNumber() <= 1) {
            // No completed over exists yet in this innings.
            return Map.of("answer", REFUSAL);
        }

        Map<String, Object> facts = compute(match, intent, question);
        if (facts == null) {
            // The data cannot ground an answer (e.g. no batter has faced a ball yet).
            return Map.of("answer", REFUSAL);
        }
        String answer = format(intent, facts);
        return Map.of("answer", answer);
    }

    String classify(String question) {
        String q = question.toLowerCase(Locale.ROOT);
        if (q.contains("last over") || q.contains("previous over")) {
            if (q.contains("run rate") || q.contains("rate") || q.contains("economy")) {
                return "last_over_rate";
            }
            return "last_over";
        }
        if (q.contains("top scorer") || q.contains("top run") || q.contains("highest scorer")
                || q.contains("most run") || q.contains("leading run") || q.contains("orange cap")) {
            return "top_scorer";
        }
        if (q.contains("top wicket") || q.contains("most wicket") || q.contains("highest wicket")
                || q.contains("leading wicket") || q.contains("purple cap") || q.contains("top bowler")) {
            return "top_wickets";
        }
        Teams.Player player = Teams.mentionedIn(question);
        if (player != null) {
            if (q.contains("wicket") || q.contains("bowl") || q.contains("economy")) {
                return "player_wickets";
            }
            return "player_runs";
        }
        if (q.contains("score") || q.contains("run") || q.contains("total") || q.contains("wicket")) {
            return "scoreboard";
        }
        if (q.contains("predict") || q.contains("leaderboard") || q.contains("leader board")) {
            return "leaderboard";
        }
        return "unanswerable";
    }

    private Map<String, Object> compute(Match match, String intent, String question) {
        String matchId = match.getId();
        int innings = match.getCurrentInnings();
        if ("last_over".equals(intent) || "last_over_rate".equals(intent)) {
            var board = scorecardService.scoreboard(matchId, innings);
            int lastOver = Math.max(1, board.overNumber() - 1);
            List<Ball> balls = ballRepository.findByMatchIdAndInningsAndOverOrderBySeqAsc(matchId, innings, lastOver);
            int runs = balls.stream().mapToInt(Ball::getTotalRuns).sum();
            long legal = balls.stream().filter(ScorecardService::isLegal).count();
            Map<String, Object> facts = new LinkedHashMap<>();
            facts.put("lastOver", lastOver);
            facts.put("lastOverRuns", runs);
            if ("last_over_rate".equals(intent)) {
                double rate = legal == 0 ? 0.0 : runs * 6.0 / legal;
                facts.put("legalBalls", legal);
                facts.put("runRate", String.format(Locale.ROOT, "%.2f", rate));
            }
            return facts;
        }
        if ("leaderboard".equals(intent)) {
            return Map.of("leaderboard", predictionRepository.findByMatchIdOrderByPointsDesc(matchId)
                    .stream().limit(3)
                    .map(p -> Map.of("userId", p.getUserId(), "points", p.getPoints()))
                    .toList());
        }

        FullScorecard card = scorecardService.fullScorecard(matchId, innings);
        return switch (intent) {
            case "scoreboard" -> {
                Map<String, Object> facts = new LinkedHashMap<>();
                facts.put("runs", card.runs());
                facts.put("wickets", card.wickets());
                facts.put("overs", card.oversLabel());
                facts.put("runRate", String.format(Locale.ROOT, "%.2f", card.runRate()));
                yield facts;
            }
            case "player_runs" -> playerRunsFacts(card, question);
            case "player_wickets" -> playerWicketsFacts(card, question);
            case "top_scorer" -> topScorerFacts(card);
            case "top_wickets" -> topWicketsFacts(card);
            default -> null;
        };
    }

    private Map<String, Object> playerRunsFacts(FullScorecard card, String question) {
        Teams.Player player = Teams.mentionedIn(question);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("player", player.name());
        BatterCard bat = card.batting().stream()
                .filter(b -> b.batter().equals(player.name()))
                .findFirst()
                .orElse(null);
        if (bat == null) {
            facts.put("batted", false);
            return facts;
        }
        facts.put("batted", true);
        facts.put("runs", bat.runs());
        facts.put("balls", bat.balls());
        facts.put("fours", bat.fours());
        facts.put("sixes", bat.sixes());
        facts.put("strikeRate", String.format(Locale.ROOT, "%.2f", bat.strikeRate()));
        facts.put("notOut", bat.notOut());
        return facts;
    }

    private Map<String, Object> playerWicketsFacts(FullScorecard card, String question) {
        Teams.Player player = Teams.mentionedIn(question);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("player", player.name());
        BowlerCard bowl = card.bowling().stream()
                .filter(b -> b.bowler().equals(player.name()))
                .findFirst()
                .orElse(null);
        if (bowl == null) {
            facts.put("bowled", false);
            return facts;
        }
        facts.put("bowled", true);
        facts.put("wickets", bowl.wickets());
        facts.put("runsConceded", bowl.runsConceded());
        facts.put("overs", bowl.overs());
        facts.put("legalBalls", bowl.legalBalls());
        facts.put("economy", String.format(Locale.ROOT, "%.2f", bowl.economy()));
        return facts;
    }

    private Map<String, Object> topScorerFacts(FullScorecard card) {
        BatterCard top = card.batting().stream()
                .filter(b -> b.balls() > 0)
                .max(Comparator.comparingInt(BatterCard::runs).thenComparingInt(b -> -b.balls()))
                .orElse(null);
        if (top == null) {
            return null;
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("player", top.batter());
        facts.put("runs", top.runs());
        facts.put("balls", top.balls());
        facts.put("strikeRate", String.format(Locale.ROOT, "%.2f", top.strikeRate()));
        return facts;
    }

    private Map<String, Object> topWicketsFacts(FullScorecard card) {
        BowlerCard top = card.bowling().stream()
                .filter(b -> b.wickets() > 0)
                .max(Comparator.comparingInt(BowlerCard::wickets).thenComparingInt(b -> -b.runsConceded()))
                .orElse(null);
        if (top == null) {
            return null;
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("player", top.bowler());
        facts.put("wickets", top.wickets());
        facts.put("runsConceded", top.runsConceded());
        facts.put("overs", top.overs());
        facts.put("economy", String.format(Locale.ROOT, "%.2f", top.economy()));
        return facts;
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
            case "last_over_rate" -> "Over " + facts.get("lastOver") + " had a run rate of " + facts.get("runRate")
                    + " (" + facts.get("lastOverRuns") + " runs from " + facts.get("legalBalls") + " balls).";
            case "player_runs" -> Boolean.TRUE.equals(facts.get("batted"))
                    ? facts.get("player") + " has scored " + facts.get("runs") + " runs off " + facts.get("balls")
                            + " balls (strike rate " + facts.get("strikeRate") + ", " + facts.get("fours")
                            + " fours, " + facts.get("sixes") + " sixes)."
                    : facts.get("player") + " has not batted yet in this innings.";
            case "player_wickets" -> Boolean.TRUE.equals(facts.get("bowled"))
                    ? facts.get("player") + " has taken " + facts.get("wickets")
                            + (Integer.valueOf(1).equals(facts.get("wickets")) ? " wicket for " : " wickets for ")
                            + facts.get("runsConceded") + " runs from " + facts.get("overs") + " overs (economy "
                            + facts.get("economy") + ")."
                    : facts.get("player") + " has not bowled yet in this innings.";
            case "top_scorer" -> facts.get("player") + " is the top scorer with " + facts.get("runs")
                    + " runs off " + facts.get("balls") + " balls.";
            case "top_wickets" -> facts.get("player") + " leads the bowling with " + facts.get("wickets")
                    + (Integer.valueOf(1).equals(facts.get("wickets")) ? " wicket for " : " wickets for ")
                    + facts.get("runsConceded") + " runs.";
            default -> "Current top of the prediction leaderboard: " + facts.get("leaderboard") + ".";
        };
    }
}
