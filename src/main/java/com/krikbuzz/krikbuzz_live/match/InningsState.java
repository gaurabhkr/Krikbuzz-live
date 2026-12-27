package com.krikbuzz.krikbuzz_live.match;

import java.util.List;

/**
 * Derives the striker, non-striker and next batter from an innings' ball rows.
 * No extra columns: the simulator writes the striker to {@code balls.batter} and
 * the state is reconstructed by replaying the innings (striker keeps strike, odd
 * runs swap ends, the end of an over swaps ends, a wicket brings the next batter in).
 */
public final class InningsState {

    public record State(String striker, String nonStriker, int nextBatterIndex, int legalBalls) {
    }

    private InningsState() {
    }

    public static State atEnd(List<Ball> balls, List<String> battingOrder) {
        int n = battingOrder.size();
        if (n == 0) {
            return new State(null, null, 0, 0);
        }
        String striker = battingOrder.get(0);
        String nonStriker = n > 1 ? battingOrder.get(1) : null;
        int next = n > 1 ? 2 : 1;
        int legal = 0;
        for (Ball ball : balls) {
            if (ball.isWicket()) {
                // The striker is out; the next batter in the order takes strike.
                if (next < n) {
                    striker = battingOrder.get(next++);
                }
            } else if (swapsStrike(ball)) {
                String tmp = striker;
                striker = nonStriker;
                nonStriker = tmp;
            }
            if (ScorecardService.isLegal(ball)) {
                legal++;
                if (legal % 6 == 0) {
                    String tmp = striker;
                    striker = nonStriker;
                    nonStriker = tmp;
                }
            }
        }
        return new State(striker, nonStriker, next, legal);
    }

    /** Odd runs change ends: off the bat, or byes/leg-byes; on a no-ball only runs off the bat count. */
    public static boolean swapsStrike(Ball ball) {
        return switch (ball.getType()) {
            case WIDE -> false;
            case NO_BALL -> ball.getRunsOffBat() % 2 != 0;
            default -> ball.getTotalRuns() % 2 != 0;
        };
    }
}
