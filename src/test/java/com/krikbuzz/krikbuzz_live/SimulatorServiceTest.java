package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
import com.krikbuzz.krikbuzz_live.sim.SimulatorService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "spring.task.scheduling.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_sim;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
class SimulatorServiceTest {

    @Autowired
    private SimulatorService simulatorService;

    @Autowired
    private MatchRepository matchRepository;

    @Autowired
    private BallRepository ballRepository;

    @Test
    void producesMonotonicValidBalls() {
        // Baseline-aware: other tests in this class may have produced balls already.
        int base = ballRepository.findTopByMatchIdOrderBySeqDesc("demo")
                .map(Ball::getSeq).orElse(0);

        List<Ball> balls = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            balls.add(simulatorService.produce(null));
        }

        for (int i = 0; i < balls.size(); i++) {
            Ball ball = balls.get(i);
            assertThat(ball.getSeq()).isEqualTo(base + i + 1);       // monotonic +1
            assertThat(ball.getTotalRuns()).isEqualTo(ball.getExtras() + ball.getRunsOffBat());
            assertThat(ball.getMatchId()).isEqualTo("demo");
            // Wickets only on legal deliveries.
            if (ball.isWicket()) {
                assertThat(ball.getType()).isEqualTo(BallType.LEGAL);
            }
            // Over/ball-in-over indices are 1-based and within bounds.
            assertThat(ball.getOver()).isGreaterThanOrEqualTo(1);
            assertThat(ball.getBallInOver()).isBetween(1, 6);
        }
    }

    @Test
    void forcedWicketAndSixWork() {
        Ball wicket = simulatorService.produce(SimulatorService.Force.WICKET);
        assertThat(wicket.isWicket()).isTrue();
        assertThat(wicket.getType()).isEqualTo(BallType.LEGAL);
        assertThat(wicket.getTotalRuns()).isZero();

        Ball six = simulatorService.produce(SimulatorService.Force.SIX);
        assertThat(six.isWicket()).isFalse();
        assertThat(six.getTotalRuns()).isEqualTo(6);
        assertThat(six.getRunsOffBat()).isEqualTo(6);
    }

    @Test
    void tickPersistsOneBall() {
        int base = ballRepository.findTopByMatchIdOrderBySeqDesc("demo")
                .map(Ball::getSeq).orElse(0);

        simulatorService.tick();

        Ball latest = ballRepository.findTopByMatchIdOrderBySeqDesc("demo").orElseThrow();
        assertThat(latest.getSeq()).isEqualTo(base + 1);
        assertThat(latest.getMatchId()).isEqualTo("demo");
    }

    @Test
    void matchExists() {
        assertThat(matchRepository.findById("demo")).isPresent();
    }
}
