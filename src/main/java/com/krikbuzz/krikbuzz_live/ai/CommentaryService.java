package com.krikbuzz.krikbuzz_live.ai;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Phrase-bank commentary (plan.md §5, ADR-0002): at startup the LLM writes a
 * small library of lines per ball archetype (bounded, spaced under the free
 * tier RPM limit). Each ball's line is then assembled locally from that bank —
 * zero API calls per ball, so the broadcast never waits on the LLM. Template
 * lines are the always-on fallback (no key, quota, or bad output).
 */
@Service
public class CommentaryService {

    private static final Logger log = LoggerFactory.getLogger(CommentaryService.class);
    private static final int LINES_PER_ARCHETYPE = 6;
    private static final int MAX_LINE_LENGTH = 140;

    private static final String SYSTEM_PROMPT = "You write short live cricket commentary lines for a T20 match. "
            + "Use only the facts given. No real player names, no predictions, no score numbers.";

    public enum Archetype {
        LEGAL_0, LEGAL_1, LEGAL_2, LEGAL_3, LEGAL_4, LEGAL_6, WICKET, WIDE, NO_BALL, BYE, LEG_BYE
    }

    private final LlmClient llm;
    private final boolean bankEnabled;
    private final long spacingMs;
    private final Map<Archetype, List<String>> aiBank = new ConcurrentHashMap<>();

    public CommentaryService(LlmClient llm,
                             @Value("${app.ai.commentary-bank.enabled:true}") boolean bankEnabled,
                             @Value("${app.ai.commentary-bank.spacing-ms:6500}") long spacingMs) {
        this.llm = llm;
        this.bankEnabled = bankEnabled;
        this.spacingMs = spacingMs;
    }

    /** Startup hook: build the phrase bank in the background so boot is never delayed. */
    @EventListener(ApplicationReadyEvent.class)
    public void initBank() {
        if (!bankEnabled || llm == null || !llm.available()) {
            return;
        }
        Thread worker = new Thread(this::generateBank, "commentary-bank-init");
        worker.setDaemon(true);
        worker.start();
    }

    /** One LLM call per archetype, spaced by spacing-ms. Any failure keeps templates for that archetype. */
    void generateBank() {
        Archetype[] all = Archetype.values();
        int lines = 0;
        for (int i = 0; i < all.length; i++) {
            List<String> generated = generateLines(all[i]);
            if (!generated.isEmpty()) {
                aiBank.put(all[i], List.copyOf(generated));
                lines += generated.size();
            } else {
                log.warn("commentary: no usable LLM lines for {} — using templates for it", all[i]);
            }
            if (i < all.length - 1 && spacingMs > 0) {
                try {
                    Thread.sleep(spacingMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        log.info("commentary bank ready: {} of {} archetypes from LLM, {} lines",
                aiBank.size(), all.length, lines);
    }

    private List<String> generateLines(Archetype archetype) {
        try {
            return parseLines(llm.chat("commentary", SYSTEM_PROMPT, promptFor(archetype)));
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static String promptFor(Archetype archetype) {
        boolean extras = archetype == Archetype.WIDE || archetype == Archetype.NO_BALL
                || archetype == Archetype.BYE || archetype == Archetype.LEG_BYE;
        String outcome = switch (archetype) {
            case LEGAL_0 -> "dot ball (legal delivery, no run)";
            case LEGAL_1 -> "single (legal delivery, one run off the bat)";
            case LEGAL_2 -> "two runs (legal delivery, two runs off the bat)";
            case LEGAL_3 -> "three runs (legal delivery, three runs off the bat)";
            case LEGAL_4 -> "FOUR (legal delivery, four runs off the bat)";
            case LEGAL_6 -> "SIX (legal delivery, six runs off the bat)";
            case WICKET -> "WICKET (legal delivery, the batter is out)";
            case WIDE -> "wide (one extra run, not a legal ball)";
            case NO_BALL -> "no-ball (one extra run, not a legal ball)";
            case BYE -> "bye (extra runs to the team, not off the bat)";
            case LEG_BYE -> "leg-bye (extra runs to the team, off the pad)";
        };
        return "Ball outcome: " + outcome + ". Write " + LINES_PER_ARCHETYPE
                + " varied one-line commentary lines, max 14 words each. Use the placeholders {batter} and {bowler}"
                + (extras ? " and {runs}" : "") + ". {batter} is always the batter facing {bowler} the bowler — "
                + "never swap their roles, and every line must clearly describe the stated outcome. "
                + "No digits. One line per line, no numbering, no quotes, no markdown.";
    }

    /** Keep only usable lines: placeholders present, no digits, short, unique. */
    static List<String> parseLines(String raw) {
        if (raw == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String line : raw.split("\\r?\\n")) {
            String s = line.strip()
                    .replaceFirst("^(?:[-*•]|\\d+[.)])\\s+", "")
                    .replaceAll("^[\"'“”]+|[\"'“”]+$", "")
                    .strip();
            if (s.isEmpty() || s.length() > MAX_LINE_LENGTH) {
                continue;
            }
            if (s.chars().anyMatch(Character::isDigit)) {
                continue; // numbers always come from the ball row, never from the model
            }
            if (!s.contains("{batter}") && !s.contains("{bowler}")) {
                continue;
            }
            boolean duplicate = out.stream().anyMatch(existing -> existing.equalsIgnoreCase(s));
            if (!duplicate) {
                out.add(s);
                if (out.size() >= LINES_PER_ARCHETYPE) {
                    break;
                }
            }
        }
        return out;
    }

    public String line(Ball ball) {
        String fromBank = bankLine(ball);
        return fromBank != null ? fromBank : templateLine(ball);
    }

    private String bankLine(Ball ball) {
        List<String> lines = aiBank.get(archetype(ball));
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        String pick = lines.get(ThreadLocalRandom.current().nextInt(lines.size()));
        boolean byExtras = ball.getType() == BallType.BYE || ball.getType() == BallType.LEG_BYE;
        int runs = byExtras ? ball.getExtras() : ball.getTotalRuns();
        return pick
                .replace("{batter}", ball.getBatter())
                .replace("{bowler}", ball.getBowler())
                .replace("{runs}", String.valueOf(runs));
    }

    static Archetype archetype(Ball ball) {
        return switch (ball.getType()) {
            case WIDE -> Archetype.WIDE;
            case NO_BALL -> Archetype.NO_BALL;
            case BYE -> Archetype.BYE;
            case LEG_BYE -> Archetype.LEG_BYE;
            case LEGAL -> {
                if (ball.isWicket()) {
                    yield Archetype.WICKET;
                }
                yield switch (ball.getRunsOffBat()) {
                    case 0 -> Archetype.LEGAL_0;
                    case 1 -> Archetype.LEGAL_1;
                    case 2 -> Archetype.LEGAL_2;
                    case 3 -> Archetype.LEGAL_3;
                    case 4 -> Archetype.LEGAL_4;
                    default -> Archetype.LEGAL_6;
                };
            }
        };
    }

    /** Test hook: seed the bank without an LLM call. */
    void seedBank(Archetype archetype, List<String> lines) {
        aiBank.put(archetype, List.copyOf(lines));
    }

    /** Test hook: current number of archetypes backed by LLM lines. */
    int bankSize() {
        return aiBank.size();
    }

    private String templateLine(Ball ball) {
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
}
