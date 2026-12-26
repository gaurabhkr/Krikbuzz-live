package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.krikbuzz_live.ai.CommentaryService;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.WicketType;
import org.junit.jupiter.api.Test;

class CommentaryServiceTest {

    private final CommentaryService service = new CommentaryService(null, false, 0);

    private Ball ball(BallType type, int runsOffBat, int extras, boolean wicket) {
        return new Ball("demo", 1, 1, 2, 3, type, runsOffBat, extras, extras + runsOffBat,
                wicket, wicket ? WicketType.BOWLED : null, "R Sharma", "M Starc");
    }

    @Test
    void generatesLineForEveryBallType() {
        assertThat(service.line(ball(BallType.LEGAL, 0, 0, false))).isNotBlank();
        assertThat(service.line(ball(BallType.LEGAL, 4, 0, false))).containsIgnoringCase("four");
        assertThat(service.line(ball(BallType.LEGAL, 6, 0, false))).containsIgnoringCase("six");
        assertThat(service.line(ball(BallType.LEGAL, 0, 0, true))).containsIgnoringCase("wicket");
        assertThat(service.line(ball(BallType.WIDE, 0, 1, false))).containsIgnoringCase("wide");
        assertThat(service.line(ball(BallType.NO_BALL, 2, 1, false))).containsIgnoringCase("no-ball");
        assertThat(service.line(ball(BallType.BYE, 0, 2, false))).containsIgnoringCase("bye");
        assertThat(service.line(ball(BallType.LEG_BYE, 0, 1, false))).containsIgnoringCase("bye");
    }
}
