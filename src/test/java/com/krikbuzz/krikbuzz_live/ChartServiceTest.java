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
    }
}
