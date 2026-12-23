package com.krikbuzz.krikbuzz_live.match;

import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ScorecardService {

    public static final List<BallType> NON_LEGAL_TYPES = List.of(BallType.WIDE, BallType.NO_BALL);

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
            Ball lastBall) {

        public String oversLabel() {
            return overNumber - 1 + "." + ballInOver;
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
        double runRate = legalBalls == 0 ? 0.0 : runs * 6.0 / legalBalls;
        return new Scoreboard(matchId, innings, runs, wickets, legalBalls, overNumber, ballInOver, runRate, lastBall);
    }

    public static boolean isLegal(Ball ball) {
        return !NON_LEGAL_TYPES.contains(ball.getType());
    }
}
