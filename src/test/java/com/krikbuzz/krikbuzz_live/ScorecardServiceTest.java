package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.ScorecardService;
import com.krikbuzz.krikbuzz_live.match.ScorecardService.BatterCard;
import com.krikbuzz.krikbuzz_live.match.ScorecardService.BowlerCard;
import com.krikbuzz.krikbuzz_live.match.ScorecardService.FullScorecard;
import com.krikbuzz.krikbuzz_live.match.Teams;
import com.krikbuzz.krikbuzz_live.match.WicketType;
import java.util.ArrayList;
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
        assertThat(board.oversLabel()).isEqualTo("1.0");  // 6 legal balls = 1 completed over, 0 balls into the 2nd
        assertThat(board.inningsComplete()).isFalse();
        assertThat(board.runRate()).isEqualTo(15.0);       // 15 runs / 6 balls
        assertThat(board.lastBall().isWicket()).isTrue();
    }

    @Test
    void oversLabelShowsCompletedOversAndBallsBowledNotTheNextBall() {
        // 7 legal balls → 1 completed over + 1 ball of the 2nd over → "1.1" (not "1.2").
        List<Ball> balls = new java.util.ArrayList<>();
        for (int i = 1; i <= 7; i++) {
            balls.add(new Ball("demo", i, 1, i <= 6 ? 1 : 2, i <= 6 ? i : 1, BallType.LEGAL, 0, 0, 0,
                    false, null, "R Sharma", "M Starc"));
        }
        when(ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 1)).thenReturn(balls);

        ScorecardService.Scoreboard board = new ScorecardService(ballRepository).scoreboard("demo", 1);

        assertThat(board.oversLabel()).isEqualTo("1.1");
        assertThat(new ScorecardService(ballRepository).fullScorecard("demo", 1).oversLabel()).isEqualTo("1.1");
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

    private Ball named(int seq, int over, int ballInOver, BallType type, int runsOffBat, int extras,
                       boolean wicket, WicketType wicketType, String batter, String bowler) {
        return new Ball("demo", seq, 1, over, ballInOver, type, runsOffBat, extras, extras + runsOffBat,
                wicket, wicketType, batter, bowler);
    }

    private List<Ball> plantedInnings() {
        return List.of(
                // Over 1, M Starc: 4, 1 (swap), 4, 4, wide, dot, wicket (V Kohli out; B Rahul in)
                named(1, 1, 1, BallType.LEGAL, 4, 0, false, null, "R Sharma", "M Starc"),
                named(2, 1, 2, BallType.LEGAL, 1, 0, false, null, "R Sharma", "M Starc"),
                named(3, 1, 3, BallType.LEGAL, 4, 0, false, null, "V Kohli", "M Starc"),
                named(4, 1, 4, BallType.LEGAL, 4, 0, false, null, "V Kohli", "M Starc"),
                named(5, 1, 4, BallType.WIDE, 0, 1, false, null, "V Kohli", "M Starc"),
                named(6, 1, 5, BallType.LEGAL, 0, 0, false, null, "V Kohli", "M Starc"),
                named(7, 1, 6, BallType.LEGAL, 0, 0, true, WicketType.BOWLED, "V Kohli", "M Starc"),
                // Over 2, P Cummins: 4, 1 (swap), 4, dot, wicket (B Rahul out, caught), dot
                named(8, 2, 1, BallType.LEGAL, 4, 0, false, null, "R Sharma", "P Cummins"),
                named(9, 2, 2, BallType.LEGAL, 1, 0, false, null, "R Sharma", "P Cummins"),
                named(10, 2, 3, BallType.LEGAL, 4, 0, false, null, "B Rahul", "P Cummins"),
                named(11, 2, 4, BallType.LEGAL, 0, 0, false, null, "B Rahul", "P Cummins"),
                named(12, 2, 5, BallType.LEGAL, 0, 0, true, WicketType.CAUGHT, "B Rahul", "P Cummins"),
                named(13, 2, 6, BallType.LEGAL, 0, 0, false, null, "S Iyer", "P Cummins"));
    }

    @Test
    void fullScorecardAggregatesBattingBowlingFallOfWicketsAndOvers() {
        when(ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 1)).thenReturn(plantedInnings());

        FullScorecard card = new ScorecardService(ballRepository).fullScorecard("demo", 1);

        assertThat(card.runs()).isEqualTo(23);
        assertThat(card.wickets()).isEqualTo(2);
        assertThat(card.legalBalls()).isEqualTo(12);
        assertThat(card.overNumber()).isEqualTo(3);
        assertThat(card.ballInOver()).isEqualTo(1);
        assertThat(card.runRate()).isEqualTo(11.5); // 23 runs / 12 balls * 6
        assertThat(card.inningsComplete()).isFalse();

        // Batting card, in batting order.
        assertThat(card.batting()).extracting(BatterCard::batter)
                .containsExactly("R Sharma", "V Kohli", "B Rahul", "S Iyer");

        BatterCard sharma = card.batting().get(0);
        assertThat(sharma.runs()).isEqualTo(10);        // 4 + 1 + 4 + 1
        assertThat(sharma.balls()).isEqualTo(4);
        assertThat(sharma.fours()).isEqualTo(2);
        assertThat(sharma.sixes()).isZero();
        assertThat(sharma.strikeRate()).isEqualTo(250.0);
        assertThat(sharma.notOut()).isTrue();
        assertThat(sharma.dismissal()).isEqualTo("not out");

        BatterCard kohli = card.batting().get(1);
        assertThat(kohli.runs()).isEqualTo(8);
        assertThat(kohli.balls()).isEqualTo(4);        // the wide is not a ball faced
        assertThat(kohli.fours()).isEqualTo(2);
        assertThat(kohli.notOut()).isFalse();
        assertThat(kohli.dismissal()).isEqualTo("b M Starc");

        BatterCard rahul = card.batting().get(2);
        assertThat(rahul.runs()).isEqualTo(4);
        assertThat(rahul.balls()).isEqualTo(3);
        assertThat(rahul.fours()).isEqualTo(1);
        assertThat(rahul.notOut()).isFalse();
        assertThat(rahul.dismissal())
                .startsWith("c ")
                .endsWith(" b P Cummins");
        assertThat(rahul.dismissal()).isEqualTo("c " + Teams.fielder("P Cummins", 12) + " b P Cummins");

        BatterCard iyer = card.batting().get(3);
        assertThat(iyer.runs()).isZero();
        assertThat(iyer.balls()).isEqualTo(1);
        assertThat(iyer.notOut()).isTrue();

        // Bowling figures: wides/no-balls charged to the bowler, byes are not.
        assertThat(card.bowling()).extracting(BowlerCard::bowler).containsExactly("M Starc", "P Cummins");
        BowlerCard starc = card.bowling().get(0);
        assertThat(starc.legalBalls()).isEqualTo(6);
        assertThat(starc.overs()).isEqualTo("1.0");
        assertThat(starc.maidens()).isZero();
        assertThat(starc.runsConceded()).isEqualTo(14); // 4+1+4+4+wide 1+0+0
        assertThat(starc.wickets()).isEqualTo(1);
        assertThat(starc.economy()).isEqualTo(14.0);

        BowlerCard cummins = card.bowling().get(1);
        assertThat(cummins.legalBalls()).isEqualTo(6);
        assertThat(cummins.overs()).isEqualTo("1.0");
        assertThat(cummins.runsConceded()).isEqualTo(9);
        assertThat(cummins.wickets()).isEqualTo(1);
        assertThat(cummins.economy()).isEqualTo(9.0);

        // Fall of wickets: score at dismissal, who, how, over label.
        assertThat(card.fallOfWickets()).hasSize(2);
        assertThat(card.fallOfWickets().get(0).wicket()).isEqualTo(1);
        assertThat(card.fallOfWickets().get(0).score()).isEqualTo(14);
        assertThat(card.fallOfWickets().get(0).batter()).isEqualTo("V Kohli");
        assertThat(card.fallOfWickets().get(0).dismissal()).isEqualTo("b M Starc");
        assertThat(card.fallOfWickets().get(0).bowler()).isEqualTo("M Starc");
        assertThat(card.fallOfWickets().get(0).over()).isEqualTo("1.6");
        assertThat(card.fallOfWickets().get(1).wicket()).isEqualTo(2);
        assertThat(card.fallOfWickets().get(1).score()).isEqualTo(23);
        assertThat(card.fallOfWickets().get(1).batter()).isEqualTo("B Rahul");
        assertThat(card.fallOfWickets().get(1).over()).isEqualTo("2.5");

        // Per-over summary.
        assertThat(card.overs()).hasSize(2);
        assertThat(card.overs().get(0).over()).isEqualTo(1);
        assertThat(card.overs().get(0).runs()).isEqualTo(14);
        assertThat(card.overs().get(0).wickets()).isEqualTo(1);
        assertThat(card.overs().get(0).extras()).isEqualTo(1);
        assertThat(card.overs().get(0).legalBalls()).isEqualTo(6);
        assertThat(card.overs().get(0).bowler()).isEqualTo("M Starc");
        assertThat(card.overs().get(1).over()).isEqualTo(2);
        assertThat(card.overs().get(1).runs()).isEqualTo(9);
        assertThat(card.overs().get(1).wickets()).isEqualTo(1);
        assertThat(card.overs().get(1).extras()).isZero();
        assertThat(card.overs().get(1).bowler()).isEqualTo("P Cummins");

        // Players at the crease: R Sharma (10* off 4) and S Iyer (0* off 1); next over is G Maxwell's.
        assertThat(card.current()).isNotNull();
        assertThat(card.current().striker().batter()).isEqualTo("R Sharma");
        assertThat(card.current().striker().runs()).isEqualTo(10);
        assertThat(card.current().striker().balls()).isEqualTo(4);
        assertThat(card.current().striker().notOut()).isTrue();
        assertThat(card.current().nonStriker().batter()).isEqualTo("S Iyer");
        assertThat(card.current().nonStriker().runs()).isZero();
        assertThat(card.current().bowler().bowler()).isEqualTo(Teams.bowlerForOver(3));
        assertThat(card.current().bowler().wickets()).isZero();
        assertThat(card.current().bowler().overs()).isEqualTo("0.0");
    }

    @Test
    void fullScorecardEmptyInningsShowsOpenersAndFirstBowler() {
        when(ballRepository.findByMatchIdAndInningsOrderBySeqAsc("demo", 1)).thenReturn(List.of());

        FullScorecard card = new ScorecardService(ballRepository).fullScorecard("demo", 1);

        assertThat(card.runs()).isZero();
        assertThat(card.overs()).isEmpty();
        assertThat(card.fallOfWickets()).isEmpty();
        assertThat(card.bowling()).isEmpty();
        assertThat(card.batting()).extracting(BatterCard::batter).containsExactly("R Sharma", "V Kohli");
        assertThat(card.current().striker().batter()).isEqualTo("R Sharma");
        assertThat(card.current().striker().balls()).isZero();
        assertThat(card.current().bowler().bowler()).isEqualTo(Teams.bowlerForOver(1));
        assertThat(card.current().bowler().overs()).isEqualTo("0.0");
    }

    private Ball milestonePrior(int seq, int runsOffBat, String batter, String bowler, boolean wicket) {
        return new Ball("demo", seq, 1, 1, 1, BallType.LEGAL, wicket ? 0 : runsOffBat, 0,
                wicket ? 0 : runsOffBat, wicket, wicket ? WicketType.BOWLED : null, batter, bowler);
    }

    @Test
    void fiftyAndCenturyMilestonesAreDetectedOnTheCrossingBall() {
        ScorecardService service = new ScorecardService(ballRepository);

        // 44 runs off 10 balls, then a six -> 50 off 11 balls.
        List<Ball> beforeFifty = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            beforeFifty.add(milestonePrior(i + 1, 4, "V Kohli", "M Starc", false));
        }
        beforeFifty.add(milestonePrior(9, 6, "V Kohli", "M Starc", false));
        beforeFifty.add(milestonePrior(10, 6, "V Kohli", "M Starc", false));
        Ball fiftyBall = milestonePrior(11, 6, "V Kohli", "M Starc", false);
        assertThat(service.milestoneFor(fiftyBall, beforeFifty)).isEqualTo("FIFTY — V Kohli 50 (11)");

        // 96 runs off 21 balls, then a six -> 102 off 22 balls.
        List<Ball> beforeCentury = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            beforeCentury.add(milestonePrior(i + 1, 4, "V Kohli", "M Starc", false));
        }
        for (int i = 0; i < 6; i++) {
            beforeCentury.add(milestonePrior(16 + i, 6, "V Kohli", "M Starc", false));
        }
        Ball centuryBall = milestonePrior(30, 6, "V Kohli", "M Starc", false);
        assertThat(service.milestoneFor(centuryBall, beforeCentury)).isEqualTo("CENTURY — V Kohli 102 (22)");
    }

    @Test
    void threeWicketHaulMilestoneAndOrdinaryBalls() {
        ScorecardService service = new ScorecardService(ballRepository);

        List<Ball> prior = List.of(
                milestonePrior(1, 0, "R Sharma", "M Starc", true),
                milestonePrior(2, 0, "V Kohli", "M Starc", true),
                milestonePrior(3, 4, "R Sharma", "M Starc", false),
                milestonePrior(4, 4, "R Sharma", "M Starc", false));
        Ball third = milestonePrior(5, 0, "B Rahul", "M Starc", true);
        // 3 wickets, 8 runs conceded -> 3/8.
        assertThat(service.milestoneFor(third, prior)).isEqualTo("3/8 — M Starc");

        // A boundary by a batter with 0 prior runs raises no alert.
        Ball four = milestonePrior(6, 4, "R Sharma", "M Starc", false);
        assertThat(service.milestoneFor(four, prior)).isNull();

        // Run-outs are not credited to the bowler, so they never trigger a bowling milestone.
        Ball runOut = new Ball("demo", 6, 1, 1, 1, BallType.LEGAL, 0, 0, 0, true, WicketType.RUN_OUT,
                "S Iyer", "M Starc");
        assertThat(service.milestoneFor(runOut, prior)).isNull();
    }
}
