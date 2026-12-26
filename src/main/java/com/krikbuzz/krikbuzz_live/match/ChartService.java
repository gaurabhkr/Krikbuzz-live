package com.krikbuzz.krikbuzz_live.match;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Aggregates the persisted ball-by-ball rows into chart series:
 * Manhattan (runs/wickets/boundaries per over) and the cumulative run worm.
 * Computed from the DB, so charts stay exact even though replay is capped.
 */
@Service
public class ChartService {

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

    public record Charts(
            String matchId,
            int innings,
            List<OverPoint> overs,
            long totalRuns,
            long totalWickets,
            long legalBalls) {
    }

    public Charts charts(String matchId, int innings) {
        List<Ball> balls = ballRepository.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings);
        // over -> [runs, wickets, fours, sixes, extras]
        Map<Integer, int[]> byOver = new TreeMap<>();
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
            if (ScorecardService.isLegal(ball)) {
                legalBalls++;
            }
        }
        List<OverPoint> overs = new ArrayList<>(byOver.size());
        long cumulative = 0;
        for (Map.Entry<Integer, int[]> entry : byOver.entrySet()) {
            int[] agg = entry.getValue();
            cumulative += agg[0];
            overs.add(new OverPoint(entry.getKey(), agg[0], agg[1], agg[2], agg[3], agg[4], cumulative));
        }
        return new Charts(matchId, innings, overs, totalRuns, totalWickets, legalBalls);
    }
}
