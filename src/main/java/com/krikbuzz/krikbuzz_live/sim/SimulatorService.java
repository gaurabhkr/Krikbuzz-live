package com.krikbuzz.krikbuzz_live.sim;

import com.krikbuzz.krikbuzz_live.common.ApiException;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.InningsState;
import com.krikbuzz.krikbuzz_live.match.Match;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
import com.krikbuzz.krikbuzz_live.match.ScorecardService;
import com.krikbuzz.krikbuzz_live.match.Teams;
import com.krikbuzz.krikbuzz_live.match.WicketType;
import com.krikbuzz.krikbuzz_live.ws.LiveMatchWsHandler;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The single writer for ball events (plan.md §5). Produces one ball per tick,
 * assigns monotonic seq, and persists before returning. Always succeeds; the
 * live feed never depends on anything else.
 */
@Service
@EnableScheduling
@ConditionalOnProperty(name = "app.simulator.enabled", havingValue = "true", matchIfMissing = true)
public class SimulatorService {

    public static final String MATCH_ID = "demo";
    public static final int OVERS_PER_INNINGS = 20;
    public static final int WICKETS_PER_INNINGS = 10;

    private static final List<BallType> NON_LEGAL = List.of(BallType.WIDE, BallType.NO_BALL);

    private final BallRepository ballRepository;
    private final MatchRepository matchRepository;
    private final LiveMatchWsHandler hub;
    private final ScorecardService scorecardService;
    private final TransactionTemplate transactionTemplate;
    private final Random random = new Random();

    public SimulatorService(BallRepository ballRepository, MatchRepository matchRepository,
                            LiveMatchWsHandler hub, PlatformTransactionManager transactionManager,
                            ScorecardService scorecardService) {
        this.ballRepository = ballRepository;
        this.matchRepository = matchRepository;
        this.hub = hub;
        this.scorecardService = scorecardService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public enum Force {
        WICKET,
        SIX
    }

    private record Outcome(BallType type, int runsOffBat, int extras, boolean wicket, WicketType wicketType) {

        // Holds for every type: WIDE 1+0, NO_BALL 1+hit, BYE/LEG_BYE 0+runs, LEGAL 0+runs.
        int totalRuns() {
            return extras + runsOffBat;
        }
    }

    @Scheduled(fixedDelayString = "${app.simulator.fixed-delay-ms:3000}")
    public synchronized void tick() {
        // Self-invocation of produce() would bypass its @Transactional proxy;
        // run the scheduled write inside an explicit transaction so it is atomic.
        transactionTemplate.executeWithoutResult(status -> {
            produce(null);
        });
    }

    /** Produces and persists one ball. Force is optional (admin simulate). */
    @Transactional
    public synchronized Ball produce(Force force) {
        // Self-heal: the simulator owns the demo match; create it if missing
        // (also avoids first-tick ordering issues at boot).
        Match match = matchRepository.findById(MATCH_ID)
                .orElseGet(() -> matchRepository.save(new Match(MATCH_ID)));

        int innings = match.getCurrentInnings();
        Optional<Ball> last = ballRepository.findTopByMatchIdOrderBySeqDesc(MATCH_ID);
        int seq = last.map(ball -> ball.getSeq() + 1).orElse(1);

        long legalBefore = ballRepository.countByMatchIdAndInningsAndTypeNotIn(MATCH_ID, innings, NON_LEGAL);
        long wicketsInInnings = ballRepository.countByMatchIdAndInningsAndWicketTrue(MATCH_ID, innings);

        // Innings rotation: 20 overs or 10 wickets -> next innings, same match.
        if (legalBefore >= (long) OVERS_PER_INNINGS * 6 || wicketsInInnings >= WICKETS_PER_INNINGS) {
            innings += 1;
            match.setCurrentInnings(innings);
            matchRepository.save(match);
            legalBefore = 0;
        }

        // Balls already bowled this innings: they reconstruct the players at the crease
        // (and feed the milestone check) without any extra columns.
        List<Ball> inningsBalls = ballRepository.findByMatchIdAndInningsOrderBySeqAsc(MATCH_ID, innings);

        Outcome outcome = roll(force);
        int overNumber = (int) (legalBefore / 6) + 1;
        int ballInOver = (int) (legalBefore % 6) + 1;

        // Realistic strike rotation: striker keeps strike, odd runs / end of over swap
        // ends, a wicket brings the next batter in. Same bowler bowls the whole over
        // (over N -> bowler index (N-1) mod squad size, so consecutive overs differ).
        InningsState.State state = InningsState.atEnd(inningsBalls, Teams.BATTING_ORDER);
        String batter = state.striker();
        String bowler = Teams.bowlerForOver(overNumber);

        Ball ball = new Ball(MATCH_ID, seq, innings, overNumber, ballInOver,
                outcome.type(), outcome.runsOffBat(), outcome.extras(), outcome.totalRuns(),
                outcome.wicket(), outcome.wicketType(), batter, bowler);
        ball.setMilestone(scorecardService.milestoneFor(ball, inningsBalls));
        Ball saved = ballRepository.save(ball);

        // Fan-out after persist; must never block or break the feed.
        try {
            hub.broadcast(saved);
        } catch (RuntimeException e) {
            // broadcast already swallows per-socket errors; this is a last-resort guard.
        }
        return saved;
    }

    private Outcome roll(Force force) {
        if (force == Force.WICKET) {
            return new Outcome(BallType.LEGAL, 0, 0, true, randomWicketType());
        }
        if (force == Force.SIX) {
            return new Outcome(BallType.LEGAL, 6, 0, false, null);
        }

        double r = random.nextDouble();
        if (r < 0.05) {
            // Wide: +1, no extra runs, not a legal ball.
            return new Outcome(BallType.WIDE, 0, 1, false, null);
        }
        if (r < 0.07) {
            // No-ball: +1 plus runs hit (0-4).
            int hit = random.nextInt(5);
            return new Outcome(BallType.NO_BALL, hit, 1, false, null);
        }
        if (r < 0.10) {
            // Bye / leg-bye: legal, runs to the team, not the batter.
            int runs = 1 + random.nextInt(2);
            return new Outcome(r < 0.085 ? BallType.BYE : BallType.LEG_BYE, 0, runs, false, null);
        }
        if (r < 0.18) {
            // Wicket on a legal ball.
            return new Outcome(BallType.LEGAL, 0, 0, true, randomWicketType());
        }

        double runsRoll = random.nextDouble();
        int runs;
        if (runsRoll < 0.55) {
            runs = 0;
        } else if (runsRoll < 0.72) {
            runs = 1;
        } else if (runsRoll < 0.82) {
            runs = 2;
        } else if (runsRoll < 0.85) {
            runs = 3;
        } else if (runsRoll < 0.95) {
            runs = 4;
        } else {
            runs = 6;
        }
        return new Outcome(BallType.LEGAL, runs, 0, false, null);
    }

    private WicketType randomWicketType() {
        double r = random.nextDouble();
        if (r < 0.35) {
            return WicketType.BOWLED;
        }
        if (r < 0.70) {
            return WicketType.CAUGHT;
        }
        if (r < 0.85) {
            return WicketType.LBW;
        }
        if (r < 0.95) {
            return WicketType.STUMPED;
        }
        return WicketType.RUN_OUT;
    }
}
