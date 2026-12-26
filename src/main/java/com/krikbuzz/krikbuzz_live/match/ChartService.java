package com.krikbuzz.krikbuzz_live.match;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Aggregates the persisted ball-by-ball rows into chart series:
 * Manhattan (runs/wickets/boundaries per over), the cumulative run worm,
 * current vs required run rate, and batter run breakdown.
 * Computed from the DB, so charts stay exact even though replay is capped.
 */
@Service
public class ChartService {

    public static final int MAX_OVERS = 20;
    private static final int MAX_BATTERS = 6;

    private final BallRepository ballRepository;

    public ChartService(BallRepository ballRepository) {
        this.ballRepository = ballRepository;
    }

    public record OverPoint(
            int over,
            int runs,
            int wickets,
            int fours,
            int sixes,
            int extras,
            long cumulativeRuns) {
    }

    public record BatterSplit(
            String batter,
            int runs,
            int balls,
            int dots,
            int ones,
            int twos,
            int fours,
            int sixes,
            double strikeRate) {
    }

    public record Charts(
            String matchId,
            int innings,
            List<OverPoint> overs,
            long totalRuns,
            long totalWickets,
            long legalBalls,
            int maxOvers,
            Long target,
            double currentRunRate,
            Double requiredRunRate,
            int ballsRemaining,
            long projectedRuns,
            List<BatterSplit> batters) {
    }

    public Charts charts(String matchId, int innings) {
        List<Ball> balls = ballRepository.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings);

        // over -> [runs, wickets, fours, sixes, extras]
        Map<Integer, int[]> byOver = new TreeMap<>();
        // batter -> [runs, balls, dots, ones, twos, fours, sixes]
        Map<String, int[]> byBatter = new LinkedHashMap<>();

        long totalRuns = 0;
        long totalWickets = 0;
        long legalBalls = 0;
        for (Ball ball : balls) {
            int[] agg = byOver.computeIfAbsent(ball.getOver(), k -> new int[5]);
            agg[0] += ball.getTotalRuns();
            if (ball.isWicket()) {
                agg[1]++;
                totalWickets++;
            }
            if (ball.getRunsOffBat() == 4) {
                agg[2]++;
            }
            if (ball.getRunsOffBat() == 6) {
                agg[3]++;
            }
            agg[4] += ball.getExtras();
            totalRuns += ball.getTotalRuns();
            boolean legal = ScorecardService.isLegal(ball);
            if (legal) {
                legalBalls++;
            }

            // Batter split: wides are not balls faced; no-balls are.
            if (ball.getBatter() != null && ball.getType() != BallType.WIDE) {
                int[] bat = byBatter.computeIfAbsent(ball.getBatter(), k -> new int[7]);
                int offBat = ball.getRunsOffBat();
                bat[0] += offBat;
                bat[1]++;
                switch (offBat) {
                    case 0 -> bat[2]++;
                    case 1 -> bat[3]++;
                    case 2, 3 -> bat[4]++;
                    case 4 -> bat[5]++;
                    case 6 -> bat[6]++;
                    default -> { /* unusual run count: counted in runs/balls only */ }
                }
            }

        }

        List<OverPoint> overs = new ArrayList<>(byOver.size());
        long cumulative = 0;
        for (Map.Entry<Integer, int[]> entry : byOver.entrySet()) {
            int[] agg = entry.getValue();
            cumulative += agg[0];
            overs.add(new OverPoint(entry.getKey(), agg[0], agg[1], agg[2], agg[3], agg[4], cumulative));
        }

        List<BatterSplit> batters = new ArrayList<>();
        for (Map.Entry<String, int[]> entry : byBatter.entrySet()) {
            int[] b = entry.getValue();
            double strikeRate = b[1] == 0 ? 0.0 : b[0] * 100.0 / b[1];
            batters.add(new BatterSplit(entry.getKey(), b[0], b[1], b[2], b[3], b[4], b[5], b[6], strikeRate));
        }
        batters.sort(Comparator.comparingInt(BatterSplit::runs).reversed()
                .thenComparing(Comparator.comparingInt(BatterSplit::balls).reversed())
                .thenComparing(BatterSplit::batter));
        if (batters.size() > MAX_BATTERS) {
            batters = new ArrayList<>(batters.subList(0, MAX_BATTERS));
        }

        // Chase context: target only exists once a previous innings has data.
        Long target = null;
        if (innings > 1) {
            List<Ball> previous = ballRepository.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings - 1);
            if (!previous.isEmpty()) {
                target = previous.stream().mapToLong(Ball::getTotalRuns).sum() + 1;
            }
        }
        int ballsRemaining = (int) Math.max(0, (long) MAX_OVERS * 6 - legalBalls);
        double currentRunRate = legalBalls == 0 ? 0.0 : totalRuns * 6.0 / legalBalls;
        Double requiredRunRate = null;
        if (target != null && ballsRemaining > 0) {
            requiredRunRate = Math.max(0, target - totalRuns) * 6.0 / ballsRemaining;
        }
        long projectedRuns = Math.round(currentRunRate * MAX_OVERS);

        return new Charts(matchId, innings, overs, totalRuns, totalWickets, legalBalls, MAX_OVERS,
                target, currentRunRate, requiredRunRate, ballsRemaining, projectedRuns, batters);
    }
}
