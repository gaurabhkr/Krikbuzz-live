package com.krikbuzz.krikbuzz_live.match;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Recomputes everything from the persisted ball rows (no drift): the innings
 * scoreboard, the full scorecard (batting card, bowling figures, fall of wickets,
 * per-over summary, players at the crease) and the milestone alert for a new ball.
 */
@Service
public class ScorecardService {

    public static final List<BallType> NON_LEGAL_TYPES = List.of(BallType.WIDE, BallType.NO_BALL);
    public static final int MAX_OVERS = 20;
    public static final int MAX_WICKETS = 10;

    private final BallRepository ballRepository;

    public ScorecardService(BallRepository ballRepository) {
        this.ballRepository = ballRepository;
    }

    public record Scoreboard(
            String matchId,
            int innings,
            long runs,
            long wickets,
            long legalBalls,
            int overNumber,
            int ballInOver,
            double runRate,
            boolean inningsComplete,
            Ball lastBall) {

        /**
         * Cricket overs notation: completed overs + balls bowled in the current over.
         * {@code overNumber}/{@code ballInOver} are the *next* ball (1-based, what the
         * simulator writes on the ball), so the display subtracts one from each:
         * 6 legal balls → overNumber 2, ballInOver 1 → "1.0"; 7 legal balls → "1.1".
         */
        public String oversLabel() {
            return overNumber - 1 + "." + (ballInOver - 1);
        }
    }

    public record BatterCard(
            String batter,
            int runs,
            int balls,
            int fours,
            int sixes,
            double strikeRate,
            String dismissal,
            boolean notOut) {
    }

    public record BowlerCard(
            String bowler,
            int legalBalls,
            String overs,
            int maidens,
            int runsConceded,
            int wickets,
            double economy) {
    }

    public record FallOfWicket(
            int wicket,
            int score,
            String batter,
            String dismissal,
            String bowler,
            String over) {
    }

    public record OverSummary(
            int over,
            int runs,
            int wickets,
            int extras,
            int legalBalls,
            String bowler) {
    }

    public record CurrentPlayers(BatterCard striker, BatterCard nonStriker, BowlerCard bowler) {
    }

    public record FullScorecard(
            String matchId,
            int innings,
            long runs,
            long wickets,
            long legalBalls,
            int overNumber,
            int ballInOver,
            double runRate,
            boolean inningsComplete,
            List<BatterCard> batting,
            List<BowlerCard> bowling,
            List<FallOfWicket> fallOfWickets,
            List<OverSummary> overs,
            CurrentPlayers current) {

        public String oversLabel() {
            return overNumber - 1 + "." + (ballInOver - 1);
        }
    }

    public Scoreboard scoreboard(String matchId, int innings) {
        List<Ball> balls = ballRepository.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings);
        long runs = 0;
        long wickets = 0;
        long legalBalls = 0;
        Ball lastBall = null;
        for (Ball ball : balls) {
            runs += ball.getTotalRuns();
            if (ball.isWicket()) {
                wickets++;
            }
            if (isLegal(ball)) {
                legalBalls++;
            }
            lastBall = ball;
        }
        int overNumber = (int) (legalBalls / 6 + 1);
        int ballInOver = (int) (legalBalls % 6 + 1);
        boolean inningsComplete = legalBalls >= (long) MAX_OVERS * 6 || wickets >= MAX_WICKETS;
        double runRate = legalBalls == 0 ? 0.0 : runs * 6.0 / legalBalls;
        return new Scoreboard(matchId, innings, runs, wickets, legalBalls, overNumber, ballInOver, runRate,
                inningsComplete, lastBall);
    }

    public FullScorecard fullScorecard(String matchId, int innings) {
        List<Ball> balls = ballRepository.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings);

        long runs = 0;
        long wickets = 0;
        long legalBalls = 0;
        int runningRuns = 0;
        // batter -> [runs, balls, fours, sixes]
        Map<String, int[]> batAgg = new LinkedHashMap<>();
        Map<String, Ball> dismissedBy = new LinkedHashMap<>();
        // bowler -> [legalBalls, runsConceded, wickets]
        Map<String, int[]> bowlAgg = new LinkedHashMap<>();
        // bowler -> over -> [legalBalls, runsConceded] (for maidens)
        Map<String, Map<Integer, int[]>> byBowlerOver = new LinkedHashMap<>();
        // over -> [runs, wickets, extras, legalBalls]
        Map<Integer, int[]> overAgg = new TreeMap<>();
        Map<Integer, String> overBowler = new TreeMap<>();
        List<FallOfWicket> fallOfWickets = new ArrayList<>();

        for (Ball ball : balls) {
            boolean legal = isLegal(ball);
            runs += ball.getTotalRuns();
            runningRuns += ball.getTotalRuns();
            if (legal) {
                legalBalls++;
            }
            int[] oa = overAgg.computeIfAbsent(ball.getOver(), k -> new int[4]);
            oa[0] += ball.getTotalRuns();
            oa[2] += ball.getExtras();
            if (legal) {
                oa[3]++;
            }
            if (ball.getBowler() != null) {
                overBowler.putIfAbsent(ball.getOver(), ball.getBowler());
            }

            if (ball.getBatter() != null) {
                int[] ba = batAgg.computeIfAbsent(ball.getBatter(), k -> new int[4]);
                if (ball.getType() != BallType.WIDE) { // wides are never balls faced
                    ba[0] += ball.getRunsOffBat();
                    ba[1]++;
                    if (ball.getRunsOffBat() == 4) {
                        ba[2]++;
                    }
                    if (ball.getRunsOffBat() == 6) {
                        ba[3]++;
                    }
                }
            }

            if (ball.getBowler() != null) {
                int conceded = runsConceded(ball);
                int[] bo = bowlAgg.computeIfAbsent(ball.getBowler(), k -> new int[3]);
                bo[1] += conceded;
                if (legal) {
                    bo[0]++;
                    int[] mo = byBowlerOver.computeIfAbsent(ball.getBowler(), k -> new LinkedHashMap<>())
                            .computeIfAbsent(ball.getOver(), k -> new int[2]);
                    mo[0]++;
                    mo[1] += conceded;
                }
                if (bowlerCredited(ball)) {
                    bo[2]++;
                }
            }

            if (ball.isWicket()) {
                wickets++;
                oa[1]++;
                fallOfWickets.add(new FallOfWicket((int) wickets, runningRuns, ball.getBatter(),
                        dismissal(ball), ball.getBowler(), ball.getOver() + "." + ball.getBallInOver()));
                if (ball.getBatter() != null) {
                    dismissedBy.put(ball.getBatter(), ball);
                }
            }
        }

        int overNumber = (int) (legalBalls / 6 + 1);
        int ballInOver = (int) (legalBalls % 6 + 1);
        boolean inningsComplete = legalBalls >= (long) MAX_OVERS * 6 || wickets >= MAX_WICKETS;
        double runRate = legalBalls == 0 ? 0.0 : runs * 6.0 / legalBalls;

        InningsState.State state = inningsComplete ? null : InningsState.atEnd(balls, Teams.BATTING_ORDER);
        if (state != null) {
            // Both batters at the crease belong on the card, even before facing a ball.
            for (String name : new String[] {state.striker(), state.nonStriker()}) {
                if (name != null && !dismissedBy.containsKey(name) && !batAgg.containsKey(name)) {
                    batAgg.put(name, new int[4]);
                }
            }
        }

        List<BatterCard> batting = new ArrayList<>();
        for (Map.Entry<String, int[]> entry : batAgg.entrySet()) {
            int[] b = entry.getValue();
            Ball out = dismissedBy.get(entry.getKey());
            double strikeRate = b[1] == 0 ? 0.0 : b[0] * 100.0 / b[1];
            batting.add(new BatterCard(entry.getKey(), b[0], b[1], b[2], b[3], strikeRate,
                    out == null ? "not out" : dismissal(out), out == null));
        }
        batting.sort(Comparator.comparingInt(card -> battingOrderIndex(card.batter())));

        List<BowlerCard> bowling = new ArrayList<>();
        for (Map.Entry<String, int[]> entry : bowlAgg.entrySet()) {
            int[] b = entry.getValue();
            int maidens = 0;
            for (int[] mo : byBowlerOver.getOrDefault(entry.getKey(), Map.of()).values()) {
                if (mo[0] == 6 && mo[1] == 0) {
                    maidens++;
                }
            }
            double economy = b[0] == 0 ? 0.0 : b[1] * 6.0 / b[0];
            bowling.add(new BowlerCard(entry.getKey(), b[0], oversLabel(b[0]), maidens, b[1], b[2], economy));
        }

        List<OverSummary> overs = new ArrayList<>();
        for (Map.Entry<Integer, int[]> entry : overAgg.entrySet()) {
            int[] oa = entry.getValue();
            overs.add(new OverSummary(entry.getKey(), oa[0], oa[1], oa[2], oa[3], overBowler.get(entry.getKey())));
        }

        CurrentPlayers current = null;
        if (!inningsComplete) {
            BatterCard striker = cardFor(state.striker(), batting);
            BatterCard nonStriker = cardFor(state.nonStriker(), batting);
            String bowlerName = overBowler.get(overNumber);
            if (bowlerName == null) {
                bowlerName = Teams.bowlerForOver(overNumber);
            }
            String resolvedBowler = bowlerName;
            BowlerCard bowler = bowling.stream()
                    .filter(card -> card.bowler().equals(resolvedBowler))
                    .findFirst()
                    .orElse(new BowlerCard(resolvedBowler, 0, "0.0", 0, 0, 0, 0.0));
            current = new CurrentPlayers(striker, nonStriker, bowler);
        }

        return new FullScorecard(matchId, innings, runs, wickets, legalBalls, overNumber, ballInOver, runRate,
                inningsComplete, batting, bowling, fallOfWickets, overs, current);
    }

    /**
     * Milestone alert raised by this ball, computed from the innings' previous
     * balls: a batter crossing fifty or a century, or a bowler reaching a
     * three-wicket / five-wicket haul. Returns null when the ball hits no milestone.
     */
    public String milestoneFor(Ball ball, List<Ball> previousBalls) {
        List<String> alerts = new ArrayList<>();
        String batter = ball.getBatter();
        if (batter != null && ball.getType() != BallType.WIDE) {
            int runsBefore = 0;
            int ballsBefore = 0;
            for (Ball b : previousBalls) {
                if (batter.equals(b.getBatter()) && b.getType() != BallType.WIDE) {
                    runsBefore += b.getRunsOffBat();
                    ballsBefore++;
                }
            }
            int runsAfter = runsBefore + ball.getRunsOffBat();
            int ballsAfter = ballsBefore + 1;
            if (runsBefore < 50 && runsAfter >= 50) {
                alerts.add("FIFTY — " + batter + " " + runsAfter + " (" + ballsAfter + ")");
            }
            if (runsBefore < 100 && runsAfter >= 100) {
                alerts.add("CENTURY — " + batter + " " + runsAfter + " (" + ballsAfter + ")");
            }
        }
        String bowler = ball.getBowler();
        if (bowler != null && bowlerCredited(ball)) {
            int wicketsBefore = 0;
            int runsBefore = 0;
            for (Ball b : previousBalls) {
                if (bowler.equals(b.getBowler())) {
                    if (bowlerCredited(b)) {
                        wicketsBefore++;
                    }
                    runsBefore += runsConceded(b);
                }
            }
            int wicketsAfter = wicketsBefore + 1;
            int runsAfter = runsBefore + runsConceded(ball);
            if (wicketsBefore < 3 && wicketsAfter >= 3) {
                alerts.add(wicketsAfter + "/" + runsAfter + " — " + bowler);
            }
            if (wicketsBefore < 5 && wicketsAfter >= 5) {
                alerts.add(wicketsAfter + "/" + runsAfter + " — " + bowler);
            }
        }
        return alerts.isEmpty() ? null : String.join(" · ", alerts);
    }

    /** Runs charged to the bowler: off the bat, plus wides and the no-ball penalty; byes/leg-byes excluded. */
    public static int runsConceded(Ball ball) {
        return switch (ball.getType()) {
            case WIDE, NO_BALL -> ball.getRunsOffBat() + ball.getExtras();
            case BYE, LEG_BYE -> 0;
            case LEGAL -> ball.getRunsOffBat();
        };
    }

    /** Whether a wicket is credited to the bowler (run-outs are not). */
    public static boolean bowlerCredited(Ball ball) {
        if (!ball.isWicket() || ball.getWicketType() == null || ball.getType() != BallType.LEGAL) {
            return false;
        }
        return ball.getWicketType() != WicketType.RUN_OUT;
    }

    /** Scorecard dismissal text, e.g. {@code b M Starc}, {@code c S Smith b M Starc}, {@code lbw b ...}. */
    public static String dismissal(Ball ball) {
        if (ball.getWicketType() == null) {
            return "out";
        }
        String bowler = ball.getBowler() == null ? "" : ball.getBowler();
        return switch (ball.getWicketType()) {
            case BOWLED -> "b " + bowler;
            case CAUGHT -> "c " + Teams.fielder(ball.getBowler(), ball.getSeq()) + " b " + bowler;
            case LBW -> "lbw b " + bowler;
            case STUMPED -> "st " + Teams.wicketKeeper() + " b " + bowler;
            case RUN_OUT -> "run out (" + Teams.fielder(ball.getBowler(), ball.getSeq()) + ")";
        };
    }

    public static boolean isLegal(Ball ball) {
        return !NON_LEGAL_TYPES.contains(ball.getType());
    }

    private static String oversLabel(int legalBalls) {
        return legalBalls / 6 + "." + legalBalls % 6;
    }

    private static int battingOrderIndex(String batter) {
        int idx = Teams.BATTING_ORDER.indexOf(batter);
        return idx >= 0 ? idx : Integer.MAX_VALUE;
    }

    private static BatterCard cardFor(String name, List<BatterCard> batting) {
        if (name == null) {
            return null;
        }
        return batting.stream().filter(card -> card.batter().equals(name)).findFirst().orElse(null);
    }
}
