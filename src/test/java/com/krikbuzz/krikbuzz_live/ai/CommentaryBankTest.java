package com.krikbuzz.krikbuzz_live.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.krikbuzz_live.ai.CommentaryService.Archetype;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallType;
import com.krikbuzz.krikbuzz_live.match.WicketType;
import java.util.List;
import org.junit.jupiter.api.Test;

class CommentaryBankTest {

    private final CommentaryService service = new CommentaryService(null, false, 0);

    private Ball ball(BallType type, int runsOffBat, int extras, boolean wicket) {
        return new Ball("demo", 1, 1, 2, 3, type, runsOffBat, extras, extras + runsOffBat,
                wicket, wicket ? WicketType.BOWLED : null, "R Sharma", "M Starc");
    }

    @Test
    void parsesUsableLinesOnly() {
        String raw = """
                - FOUR! {batter} leans into the drive and beats the fielder.
                2. {bowler} offers width and {batter} slaps it through point.
                "FOUR! {batter} finds the gap off {bowler} — timed to perfection."
                Short and wide from {bowler}, {batter} cuts it away for 4 runs.
                FOUR! {batter} leans into the drive and beats the fielder.
                No placeholder line at all here.
                SIX! {batter} launches {bowler} into the stands!
                """;
        List<String> lines = CommentaryService.parseLines(raw);
        assertThat(lines).hasSize(4);
        assertThat(lines.get(0)).isEqualTo("FOUR! {batter} leans into the drive and beats the fielder.");
        assertThat(lines.get(1)).isEqualTo("{bowler} offers width and {batter} slaps it through point.");
        assertThat(lines.get(2)).doesNotStartWith("\"").doesNotEndWith("\"");
        assertThat(lines.get(3)).isEqualTo("SIX! {batter} launches {bowler} into the stands!");
        // digit line, duplicate and placeholder-less line were dropped
        assertThat(lines).noneMatch(l -> l.contains("4 runs"));
    }

    @Test
    void parseRejectsNullAndEmpty() {
        assertThat(CommentaryService.parseLines(null)).isEmpty();
        assertThat(CommentaryService.parseLines("  \n\n")).isEmpty();
    }

    @Test
    void archetypeMappingCoversEveryOutcome() {
        assertThat(CommentaryService.archetype(ball(BallType.LEGAL, 0, 0, false))).isEqualTo(Archetype.LEGAL_0);
        assertThat(CommentaryService.archetype(ball(BallType.LEGAL, 1, 0, false))).isEqualTo(Archetype.LEGAL_1);
        assertThat(CommentaryService.archetype(ball(BallType.LEGAL, 4, 0, false))).isEqualTo(Archetype.LEGAL_4);
        assertThat(CommentaryService.archetype(ball(BallType.LEGAL, 6, 0, false))).isEqualTo(Archetype.LEGAL_6);
        assertThat(CommentaryService.archetype(ball(BallType.LEGAL, 0, 0, true))).isEqualTo(Archetype.WICKET);
        assertThat(CommentaryService.archetype(ball(BallType.WIDE, 0, 1, false))).isEqualTo(Archetype.WIDE);
        assertThat(CommentaryService.archetype(ball(BallType.NO_BALL, 2, 1, false))).isEqualTo(Archetype.NO_BALL);
        assertThat(CommentaryService.archetype(ball(BallType.BYE, 0, 2, false))).isEqualTo(Archetype.BYE);
        assertThat(CommentaryService.archetype(ball(BallType.LEG_BYE, 0, 1, false))).isEqualTo(Archetype.LEG_BYE);
    }

    @Test
    void bankLineIsUsedAndPlaceholdersFilledFromBall() {
        service.seedBank(Archetype.LEGAL_6,
                List.of("SIX! {batter} picks the length early and deposits {bowler} over long-on."));
        String line = service.line(ball(BallType.LEGAL, 6, 0, false));
        assertThat(line).isEqualTo("SIX! R Sharma picks the length early and deposits M Starc over long-on.");
        assertThat(service.bankSize()).isEqualTo(1);
    }

    @Test
    void extrasGetRunsPlaceholderFromBall() {
        service.seedBank(Archetype.BYE, List.of("{runs} byes as {batter} misses and {bowler} beats the bat."));
        String line = service.line(ball(BallType.BYE, 0, 2, false));
        assertThat(line).isEqualTo("2 byes as R Sharma misses and M Starc beats the bat.");
    }

    @Test
    void fallsBackToTemplateWhenArchetypeNotInBank() {
        service.seedBank(Archetype.LEGAL_6, List.of("SIX! {batter} launches {bowler} over long-on."));
        // FOUR is not in the bank -> template line, still mentions the batter
        String line = service.line(ball(BallType.LEGAL, 4, 0, false));
        assertThat(line).containsIgnoringCase("four").contains("R Sharma");
    }
}
