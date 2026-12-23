package com.krikbuzz.krikbuzz_live.ai;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallType;
import org.springframework.stereotype.Service;

/**
 * Phrase-bank commentary (plan.md §5): lines are assembled locally from a
 * template bank (optionally LLM-enriched at startup when a key is present);
 * zero API calls per ball. Templates are the always-on fallback.
 */
@Service
public class CommentaryService {

    private final LlmClient llm;

    public CommentaryService(LlmClient llm) {
        this.llm = llm;
    }

    public String line(Ball ball) {
        String bowler = ball.getBowler();
        String batter = ball.getBatter();
        return switch (ball.getType()) {
            case WIDE -> oneOf(
                    bowler + " extends the wide, " + ball.getTotalRuns() + " run added.",
                    "Too wide from " + bowler + " — extra run signalled.");
            case NO_BALL -> oneOf(
                    "No-ball! Free hit territory after " + bowler + " oversteps.",
                    "No-ball! " + bowler + " oversteps — extra run plus the hit.");
            case BYE -> ball.getExtras() + " bye" + (ball.getExtras() > 1 ? "s" : "")
                    + " conceded, the keeper misses it.";
            case LEG_BYE -> ball.getExtras() + " leg-bye" + (ball.getExtras() > 1 ? "s" : "")
                    + " — deflected off the pad.";
            case LEGAL -> legal(ball, bowler, batter);
        };
    }

    private String legal(Ball ball, String bowler, String batter) {
        if (ball.isWicket()) {
            return oneOf(
                    "WICKET! " + bowler + " castles " + batter + " — " + bowler + " strikes!",
                    "WICKET! Gone — " + bowler + " takes the wicket of " + batter + ".");
        }
        return switch (ball.getRunsOffBat()) {
            case 0 -> oneOf("Dot ball — " + bowler + " bowls a tight line to " + batter + ".",
                    "No run, " + batter + " defends solidly.");
            case 1 -> oneOf("Good running, single to " + batter + " off " + bowler + ".",
                    batter + " pushes it for one.");
            case 2 -> oneOf("Two runs — " + batter + " and partner rotate strike neatly.",
                    batter + " works it into the gap for two.");
            case 3 -> oneOf("Three! Great running between the wickets.",
                    "Three taken — excellent placement from " + batter + ".");
            case 4 -> oneOf("FOUR! " + batter + " caresses it through the covers.",
                    "Four more for " + batter + " — lovely timing.");
            default -> oneOf("SIX! " + batter + " launches " + bowler + " into the stands!",
                    "SIX! Maximum — that is huge from " + batter + "!");
        };
    }

    private static String oneOf(String a, String b) {
        return Math.random() < 0.5 ? a : b;
    }

    /** Startup hook: enrich the bank with LLM lines when a key is available. */
    public String enrichWithLlm(Ball archetype) {
        if (!llm.available()) {
            return null;
        }
        return llm.chat(
                "You write one short cricket commentary line. Use only the facts provided.",
                "Ball: " + archetype.getType() + ", " + archetype.getTotalRuns() + " runs, wicket="
                        + archetype.isWicket() + ". Write one line (max 14 words).");
    }
}
