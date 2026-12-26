package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.ChartService;
import com.krikbuzz.krikbuzz_live.match.WicketType;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ChartServiceTest {

    @Mock
    private BallRepository ballRepository;

    private Ball ball(int seq, int over, int ballInOver, BallType type, int runsOffBat, int extras, boolean wicket) {
        return new Ball("demo", seq, 1, over, ballInOver, type, runsOffBat, extras, extras + runsOffBat, wicket,
                wicket ? WicketType.BOWLED : null, "Batter", "Bowler");
    }

    @Test
    void chartsAggregatePerOverAndCumulativeRuns() {
        when(ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 1)).thenReturn(List.of(
                ball(1, 1, 1, BallType.LEGAL, 4, 0, false),   // four
                ball(2, 1, 2, BallType.LEGAL, 0, 0, false),   // dot
                ball(3, 1, 2, BallType.WIDE, 0, 1, false),    // wide (same over)
                ball(4, 1, 3, BallType.LEGAL, 6, 0, false),   // six
                ball(5, 1, 4, BallType.LEGAL, 0, 0, true),    // wicket
                ball(6, 2, 1, BallType.LEGAL, 1, 0, false),   // single, over 2
                ball(7, 2, 2, BallType.NO_BALL, 2, 1, false)  // no-ball + 2 off bat, over 2
        ));

        ChartService.Charts charts = new ChartService(ballRepository).charts("demo", 1);

        assertThat(charts.matchId()).isEqualTo("demo");
        assertThat(charts.innings()).isEqualTo(1);
        assertThat(charts.overs()).hasSize(2);

        ChartService.OverPoint first = charts.overs().get(0);
        assertThat(first.over()).isEqualTo(1);
        assertThat(first.runs()).isEqualTo(11);           // 4 + 0 + 1 + 6 + 0
        assertThat(first.wickets()).isEqualTo(1);
        assertThat(first.fours()).isEqualTo(1);
        assertThat(first.sixes()).isEqualTo(1);
        assertThat(first.extras()).isEqualTo(1);
        assertThat(first.cumulativeRuns()).isEqualTo(11);

        ChartService.OverPoint second = charts.overs().get(1);
        assertThat(second.over()).isEqualTo(2);
        assertThat(second.runs()).isEqualTo(4);           // 1 + (2+1)
        assertThat(second.wickets()).isZero();
        assertThat(second.fours()).isZero();
        assertThat(second.sixes()).isZero();
        assertThat(second.extras()).isEqualTo(1);
        assertThat(second.cumulativeRuns()).isEqualTo(15);

        assertThat(charts.totalRuns()).isEqualTo(15);
        assertThat(charts.totalWickets()).isEqualTo(1);
        assertThat(charts.legalBalls()).isEqualTo(5);     // 6 balls minus wide/no-ball; 5 legal deliveries
    }

    @Test
    void chartsEmptyInningsHasNoOvers() {
        when(ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 2)).thenReturn(List.of());

        ChartService.Charts charts = new ChartService(ballRepository).charts("demo", 2);

        assertThat(charts.overs()).isEmpty();
        assertThat(charts.totalRuns()).isZero();
        assertThat(charts.totalWickets()).isZero();
        assertThat(charts.legalBalls()).isZero();
        assertThat(charts.target()).isNull();
        assertThat(charts.requiredRunRate()).isNull();
        assertThat(charts.batters()).isEmpty();
        assertThat(charts.bowlers()).isEmpty();
    }

    private Ball namedBall(int seq, int over, int ballInOver, BallType type, int runsOffBat, int extras,
                           boolean wicket, WicketType wicketType, String batter, String bowler) {
        return new Ball("demo", seq, 2, over, ballInOver, type, runsOffBat, extras, extras + runsOffBat,
                wicket, wicketType, batter, bowler);
    }

    @Test
    void chartsBreakdownByBatterBowlerAndRunRatesForAChase() {
        when(ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 2)).thenReturn(List.of(
                namedBall(1, 1, 1, BallType.LEGAL, 4, 0, false, null, "A", "X"),          // A four
                namedBall(2, 1, 2, BallType.LEGAL, 0, 0, false, null, "A", "X"),          // A dot
                namedBall(3, 1, 2, BallType.WIDE, 0, 1, false, null, "A", "X"),           // wide: no ball faced, +1 to X
                namedBall(4, 1, 3, BallType.LEGAL, 6, 0, false, null, "B", "X"),          // B six
                namedBall(5, 1, 4, BallType.LEGAL, 0, 0, true, WicketType.BOWLED, "B", "X"), // X wicket
                namedBall(6, 2, 1, BallType.LEGAL, 1, 0, false, null, "C", "Y"),          // C single
                namedBall(7, 2, 2, BallType.NO_BALL, 2, 1, false, null, "C", "Y"),        // C 2 + no-ball extra, all charged to Y
                namedBall(8, 2, 2, BallType.LEGAL, 0, 0, true, WicketType.RUN_OUT, "C", "Y") // run-out: not Y's wicket
        ));
        when(ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 1)).thenReturn(List.of(
                // previous innings totals 60 -> target 61
                new Ball("demo", 1, 1, 1, 1, BallType.LEGAL, 6, 0, 6, false, null, "P", "Q"),
                new Ball("demo", 2, 1, 1, 2, BallType.LEGAL, 4, 0, 54, false, null, "P", "Q")
        ));

        ChartService.Charts charts = new ChartService(ballRepository).charts("demo", 2);

        // Totals: 4+0+1+6+0+1+3+0 = 15 runs, 6 legal balls (wide + no-ball excluded).
        assertThat(charts.totalRuns()).isEqualTo(15);
        assertThat(charts.legalBalls()).isEqualTo(6);
        assertThat(charts.maxOvers()).isEqualTo(20);
        assertThat(charts.target()).isEqualTo(61L);
        assertThat(charts.currentRunRate()).isEqualTo(15.0);                          // 15 runs / 6 balls * 6
        assertThat(charts.ballsRemaining()).isEqualTo(114);
        assertThat(charts.requiredRunRate()).isCloseTo(46 * 6.0 / 114, org.assertj.core.data.Offset.offset(0.0001));
        assertThat(charts.projectedRuns()).isEqualTo(300L);

        // Batters sorted by runs desc: B (6), A (4), C (3).
        assertThat(charts.batters()).extracting(ChartService.BatterSplit::batter).containsExactly("B", "A", "C");
        ChartService.BatterSplit b = charts.batters().get(0);
        assertThat(b.runs()).isEqualTo(6);
        assertThat(b.balls()).isEqualTo(2);
        assertThat(b.dots()).isEqualTo(1);
        assertThat(b.sixes()).isEqualTo(1);
        assertThat(b.strikeRate()).isEqualTo(300.0);

        ChartService.BatterSplit a = charts.batters().get(1);
        assertThat(a.runs()).isEqualTo(4);
        assertThat(a.balls()).isEqualTo(2);       // wide excluded
        assertThat(a.dots()).isEqualTo(1);
        assertThat(a.fours()).isEqualTo(1);
        assertThat(a.strikeRate()).isEqualTo(200.0);

        ChartService.BatterSplit c = charts.batters().get(2);
        assertThat(c.runs()).isEqualTo(3);
        assertThat(c.balls()).isEqualTo(3);       // legal + no-ball, run-out ball counts
        assertThat(c.dots()).isEqualTo(1);
        assertThat(c.ones()).isEqualTo(1);
        assertThat(c.twos()).isEqualTo(1);
        assertThat(c.strikeRate()).isEqualTo(100.0);

        // Bowlers: X has the wicket; Y's run-out is not credited.
        assertThat(charts.bowlers()).extracting(ChartService.BowlerSplit::bowler).containsExactly("X", "Y");
        ChartService.BowlerSplit x = charts.bowlers().get(0);
        assertThat(x.legalBalls()).isEqualTo(4);
        assertThat(x.runsConceded()).isEqualTo(11);   // 4 + 0 + 1(wide) + 6 + 0
        assertThat(x.wickets()).isEqualTo(1);
        assertThat(x.economy()).isEqualTo(16.5);      // 11 * 6 / 4
        assertThat(x.byOver()).hasSize(1);
        assertThat(x.byOver().get(0).over()).isEqualTo(1);
        assertThat(x.byOver().get(0).balls()).isEqualTo(4);
        assertThat(x.byOver().get(0).runs()).isEqualTo(11);
        assertThat(x.byOver().get(0).wickets()).isEqualTo(1);

        ChartService.BowlerSplit y = charts.bowlers().get(1);
        assertThat(y.legalBalls()).isEqualTo(2);
        assertThat(y.runsConceded()).isEqualTo(4);    // 1 + 3(no-ball 2+1) + 0
        assertThat(y.wickets()).isZero();
        assertThat(y.economy()).isEqualTo(12.0);      // 4 * 6 / 2
        assertThat(y.byOver()).hasSize(1);
        assertThat(y.byOver().get(0).over()).isEqualTo(2);
    }

    @Test
    void chartsFirstInningsHasNoRequiredRate() {
        when(ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 1)).thenReturn(List.of(
                ball(1, 1, 1, BallType.LEGAL, 4, 0, false)
        ));

        ChartService.Charts charts = new ChartService(ballRepository).charts("demo", 1);

        assertThat(charts.target()).isNull();
        assertThat(charts.requiredRunRate()).isNull();
        assertThat(charts.currentRunRate()).isEqualTo(24.0);   // 4 runs off 1 ball
        assertThat(charts.ballsRemaining()).isEqualTo(119);
    }
}
