package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.InningsState;
import com.krikbuzz.krikbuzz_live.match.Teams;
import com.krikbuzz.krikbuzz_live.match.WicketType;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Pure unit tests for the striker / non-striker / next-batter inference from ball rows. */
class InningsStateTest {

    private final List<String> order = Teams.BATTING_ORDER;
    private final List<Ball> balls = new ArrayList<>();
    private int seq = 0;

    private Ball add(BallType type, int runsOffBat, int extras, boolean wicket) {
        seq++;
        Ball ball = new Ball("demo", seq, 1, 1, 1, type, runsOffBat, extras, runsOffBat + extras,
                wicket, wicket ? WicketType.BOWLED : null, "x", "y");
        balls.add(ball);
        return ball;
    }

    private InningsState.State state() {
        return InningsState.atEnd(balls, order);
    }

    @Test
    void openersStartAndEvenRunsKeepStrike() {
        InningsState.State start = state();
        assertThat(start.striker()).isEqualTo("R Sharma");
        assertThat(start.nonStriker()).isEqualTo("V Kohli");
        assertThat(start.nextBatterIndex()).isEqualTo(2);

        add(BallType.LEGAL, 4, 0, false); // even -> no swap
        assertThat(state().striker()).isEqualTo("R Sharma");
        assertThat(state().nonStriker()).isEqualTo("V Kohli");
    }

    @Test
    void oddRunsSwapStrike() {
        add(BallType.LEGAL, 4, 0, false);
        add(BallType.LEGAL, 1, 0, false); // odd -> swap
        assertThat(state().striker()).isEqualTo("V Kohli");
        assertThat(state().nonStriker()).isEqualTo("R Sharma");
    }

    @Test
    void endOfOverSwapsStrike() {
        for (int i = 0; i < 6; i++) {
            add(BallType.LEGAL, 0, 0, false); // all dots, even
        }
        // After six legal balls the ends swap: the non-striker takes strike.
        assertThat(state().striker()).isEqualTo("V Kohli");
        assertThat(state().nonStriker()).isEqualTo("R Sharma");
        assertThat(state().legalBalls()).isEqualTo(6);
    }

    @Test
    void wicketBringsNextBatterInAtStrike() {
        add(BallType.LEGAL, 0, 0, true); // R Sharma out
        assertThat(state().striker()).isEqualTo("B Rahul");
        assertThat(state().nonStriker()).isEqualTo("V Kohli");

        add(BallType.LEGAL, 0, 0, true); // B Rahul out
        assertThat(state().striker()).isEqualTo("S Iyer");
        assertThat(state().nonStriker()).isEqualTo("V Kohli");
        assertThat(state().nextBatterIndex()).isEqualTo(4);
    }

    @Test
    void wicketOnLastBallOfOverPutsNewBatterAtNonStrikerEnd() {
        for (int i = 0; i < 5; i++) {
            add(BallType.LEGAL, 0, 0, false);
        }
        add(BallType.LEGAL, 0, 0, true); // R Sharma out on ball 6; B Rahul comes in, then ends swap
        assertThat(state().striker()).isEqualTo("V Kohli");
        assertThat(state().nonStriker()).isEqualTo("B Rahul");
    }

    @Test
    void extrasAffectStrikeAndLegalBallsCorrectly() {
        add(BallType.WIDE, 0, 1, false); // no change, not legal
        assertThat(state().striker()).isEqualTo("R Sharma");
        assertThat(state().legalBalls()).isZero();

        add(BallType.NO_BALL, 2, 1, false); // even off the bat -> no swap, not legal
        assertThat(state().striker()).isEqualTo("R Sharma");
        assertThat(state().legalBalls()).isZero();

        add(BallType.NO_BALL, 1, 1, false); // odd off the bat -> swap, not legal
        assertThat(state().striker()).isEqualTo("V Kohli");
        assertThat(state().legalBalls()).isZero();

        add(BallType.BYE, 0, 1, false); // odd bye -> swap, legal
        assertThat(state().striker()).isEqualTo("R Sharma");
        assertThat(state().legalBalls()).isEqualTo(1);

        add(BallType.LEG_BYE, 0, 2, false); // even leg-byes -> no swap, legal
        assertThat(state().striker()).isEqualTo("R Sharma");
        assertThat(state().legalBalls()).isEqualTo(2);
    }

    @Test
    void tenWicketsBringsInTwelfthBatter() {
        for (int i = 0; i < 10; i++) {
            add(BallType.LEGAL, 0, 0, true);
        }
        assertThat(state().striker()).isEqualTo(order.get(11));
        assertThat(state().nextBatterIndex()).isEqualTo(12);
        assertThat(state().legalBalls()).isEqualTo(10);
    }
}
