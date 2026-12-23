package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.ScorecardService;
import com.krikbuzz.krikbuzz_live.match.WicketType;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ScorecardServiceTest {

    @Mock
    private BallRepository ballRepository;

    private Ball ball(int seq, BallType type, int runsOffBat, int extras, boolean wicket) {
        return new Ball("demo", seq, 1, 1, 1, type, runsOffBat, extras, extras + runsOffBat, wicket,
                wicket ? WicketType.BOWLED : null, "Batter", "Bowler");
    }

    @Test
    void scoreboardCountsRunsWicketsAndLegalOvers() {
        when(ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 1)).thenReturn(List.of(
                ball(1, BallType.LEGAL, 0, 0, false),        // dot
                ball(2, BallType.LEGAL, 4, 0, false),        // four
                ball(3, BallType.WIDE, 0, 1, false),          // wide (not legal)
                ball(4, BallType.NO_BALL, 2, 1, false),       // no-ball (not legal)
                ball(5, BallType.LEGAL, 6, 0, false),         // six
                ball(6, BallType.LEGAL, 0, 0, false),         // dot
                ball(7, BallType.LEGAL, 1, 0, false),         // single -> over 1 complete
                ball(8, BallType.LEGAL, 0, 0, true)           // wicket, legal
        ));

        ScorecardService.Scoreboard board = new ScorecardService(ballRepository).scoreboard("demo", 1);

        assertThat(board.runs()).isEqualTo(15);           // 0+4+1+3+6+0+1+0
        assertThat(board.wickets()).isEqualTo(1);
        assertThat(board.legalBalls()).isEqualTo(6);       // wides/no-balls excluded
        assertThat(board.overNumber()).isEqualTo(2);       // 6 legal balls -> over 2
        assertThat(board.ballInOver()).isEqualTo(1);       // ball 7 is 1st of over 2
        assertThat(board.oversLabel()).isEqualTo("1.1");  // display: 1 over + 1 ball
        assertThat(board.runRate()).isEqualTo(15.0);       // 15 runs / 6 balls
        assertThat(board.lastBall().isWicket()).isTrue();
    }

    @Test
    void scoreboardEmptyInningsIsZero() {
        when(ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 1)).thenReturn(List.of());

        ScorecardService.Scoreboard board = new ScorecardService(ballRepository).scoreboard("demo", 1);

        assertThat(board.runs()).isZero();
        assertThat(board.wickets()).isZero();
        assertThat(board.legalBalls()).isZero();
        assertThat(board.overNumber()).isEqualTo(1);
        assertThat(board.runRate()).isZero();
        assertThat(board.lastBall()).isNull();
    }
}
