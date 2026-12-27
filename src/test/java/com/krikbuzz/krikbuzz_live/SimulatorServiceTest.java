package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.InningsState;
import com.krikbuzz.krikbuzz_live.match.Match;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
import com.krikbuzz.krikbuzz_live.match.ScorecardService;
import com.krikbuzz.krikbuzz_live.match.Teams;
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

    @Test
    void batterFollowsStrikeRotationAndBowlerBowlsTheWholeOver() {
        for (int i = 0; i < 16; i++) {
            Match match = matchRepository.findById("demo").orElseThrow();
            int inningsBefore = match.getCurrentInnings();
            List<Ball> before = ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", inningsBefore);
            long legal = before.stream().filter(ScorecardService::isLegal).count();
            long wickets = before.stream().filter(Ball::isWicket).count();
            boolean inningsComplete = legal >= 120 || wickets >= 10;

            InningsState.State expectedState = inningsComplete
                    ? InningsState.atEnd(List.of(), Teams.BATTING_ORDER)
                    : InningsState.atEnd(before, Teams.BATTING_ORDER);
            int expectedOver = inningsComplete ? 1 : (int) (legal / 6) + 1;

            Ball ball = simulatorService.produce(null);

            if (ball.getInnings() == inningsBefore) {
                // Same innings: striker keeps/swaps per the rotation rules; the over's bowler is fixed.
                assertThat(ball.getBatter()).isEqualTo(expectedState.striker());
                assertThat(ball.getBowler()).isEqualTo(Teams.bowlerForOver(expectedOver));
            } else {
                // Innings just rotated: fresh openers and the first bowler of the new innings.
                assertThat(ball.getInnings()).isEqualTo(inningsBefore + 1);
                assertThat(ball.getBatter()).isEqualTo(Teams.BATTING_ORDER.get(0));
                assertThat(ball.getBowler()).isEqualTo(Teams.bowlerForOver(1));
            }
            assertThat(Teams.BATTING_ORDER).contains(ball.getBatter());
            assertThat(Teams.BOWLERS).contains(ball.getBowler());
        }
    }

    @Test
    void wicketBringsTheNextBatterIn() {
        // Produce until a wicket falls, then check the new batter and the next ball faced.
        for (int i = 0; i < 300; i++) {
            Match match = matchRepository.findById("demo").orElseThrow();
            int innings = match.getCurrentInnings();
            List<Ball> before = ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", innings);
            Ball ball = simulatorService.produce(null);
            if (ball.getInnings() != innings || !ball.isWicket()) {
                continue;
            }
            long dismissedBefore = before.stream().filter(Ball::isWicket).count();
            long legalAfter = before.stream().filter(ScorecardService::isLegal).count()
                    + (ScorecardService.isLegal(ball) ? 1 : 0);
            if (legalAfter >= 120 || dismissedBefore + 1 >= 10) {
                return; // that wicket ended the innings (all out / 20 overs); no new batter comes in
            }
            String expectedNewBatter = Teams.BATTING_ORDER.get((int) (dismissedBefore + 2));
            InningsState.State beforeState = InningsState.atEnd(before, Teams.BATTING_ORDER);
            InningsState.State afterWicket = InningsState.atEnd(append(before, ball), Teams.BATTING_ORDER);
            // The next batter always comes in; which end they take depends on whether the
            // wicket ball also ended the over (end-of-over swap → new batter is non-striker).
            String survivor = beforeState.striker().equals(ball.getBatter())
                    ? beforeState.nonStriker()
                    : beforeState.striker();
            assertThat(List.of(afterWicket.striker(), afterWicket.nonStriker()))
                    .containsExactlyInAnyOrder(expectedNewBatter, survivor);

            Ball next = simulatorService.produce(null);
            if (next.getInnings() != ball.getInnings()) {
                return; // that wicket ended the innings (all out); nothing more to check
            }
            // An end-of-over swap can move the new batter to the other end, but the next ball
            // must be faced by one of the two batters at the crease.
            assertThat(List.of(afterWicket.striker(), afterWicket.nonStriker())).contains(next.getBatter());
            return;
        }
    }

    private static List<Ball> append(List<Ball> before, Ball... more) {
        List<Ball> all = new ArrayList<>(before);
        for (Ball b : more) {
            all.add(b);
        }
        return all;
    }
}
