package com.krikbuzz.krikbuzz_live.match;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Static demo squads. Team A (India) bats through {@link #BATTING_ORDER}; team B
 * (Australia) bowls through {@link #BOWLERS}. Shared by the simulator, the
 * scorecard, the teams endpoint and the Ask player intents — one source of truth.
 */
public final class Teams {

    public static final String BATTER = "Batter";
    public static final String BOWLER = "Bowler";
    public static final String ALL_ROUNDER = "All-rounder";
    public static final String WICKET_KEEPER = "WK";

    public record Player(String name, String role) {
    }

    public record Team(String name, List<Player> players) {
        public Player find(String playerName) {
            return players.stream().filter(p -> p.name().equals(playerName)).findFirst().orElse(null);
        }
    }

    public static final Team TEAM_A = new Team("India", List.of(
            new Player("R Sharma", BATTER),
            new Player("V Kohli", BATTER),
            new Player("B Rahul", WICKET_KEEPER),
            new Player("S Iyer", BATTER),
            new Player("H Pandya", ALL_ROUNDER),
            new Player("I Kishan", WICKET_KEEPER),
            new Player("A Patel", ALL_ROUNDER),
            new Player("S Gill", BATTER),
            new Player("K Yadav", BOWLER),
            new Player("M Siraj", BOWLER),
            new Player("J Bumrah", BOWLER),
            new Player("R Jadeja", ALL_ROUNDER)));

    public static final Team TEAM_B = new Team("Australia", List.of(
            new Player("M Starc", BOWLER),
            new Player("P Cummins", BOWLER),
            new Player("G Maxwell", ALL_ROUNDER),
            new Player("S Smith", BATTER),
            new Player("D Warner", BATTER),
            new Player("A Zampa", BOWLER),
            new Player("J Hazlewood", BOWLER),
            new Player("M Marsh", ALL_ROUNDER),
            new Player("T Head", BATTER),
            new Player("M Labuschagne", BATTER),
            new Player("A Carey", WICKET_KEEPER),
            new Player("N Lyon", BOWLER)));

    /** Batting order for the innings (team A). */
    public static final List<String> BATTING_ORDER = TEAM_A.players().stream().map(Player::name).toList();

    /**
     * Bowling attack (team B): only the bowlers and all-rounders, never batters or the
     * keeper. Over N is bowled by index (N-1) mod size, so consecutive overs differ.
     */
    public static final List<String> BOWLERS = TEAM_B.players().stream()
            .filter(p -> BOWLER.equals(p.role()) || ALL_ROUNDER.equals(p.role()))
            .map(Player::name)
            .toList();

    private Teams() {
    }

    public static String bowlerForOver(int overNumber) {
        return BOWLERS.get(Math.floorMod(Math.max(1, overNumber) - 1, BOWLERS.size()));
    }

    /** Wicket-keeper of the fielding side (team B). */
    public static String wicketKeeper() {
        return TEAM_B.players().stream()
                .filter(p -> WICKET_KEEPER.equals(p.role()))
                .map(Player::name)
                .findFirst()
                .orElse("keeper");
    }

    /** Deterministic fielder from the bowling side for a caught / run-out dismissal. */
    public static String fielder(String bowler, int seq) {
        List<String> candidates = new ArrayList<>();
        for (Player p : TEAM_B.players()) {
            if (!p.name().equals(bowler) && !WICKET_KEEPER.equals(p.role())) {
                candidates.add(p.name());
            }
        }
        if (candidates.isEmpty()) {
            return bowler == null ? "fielder" : bowler;
        }
        return candidates.get(Math.floorMod(seq, candidates.size()));
    }

    /** All players in both squads. */
    public static List<Player> allPlayers() {
        List<Player> all = new ArrayList<>(TEAM_A.players());
        all.addAll(TEAM_B.players());
        return all;
    }

    /**
     * Best-effort lookup of a squad player mentioned in free text: matches the
     * full name or the surname as a whole word ("Kohli", "Virat Kohli", "Starc").
     */
    public static Player mentionedIn(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (Player p : allPlayers()) {
            String name = p.name().toLowerCase(Locale.ROOT);
            String surname = name.substring(name.lastIndexOf(' ') + 1);
            if (containsWord(lower, name) || containsWord(lower, surname)) {
                return p;
            }
        }
        return null;
    }

    private static boolean containsWord(String lower, String word) {
        int from = 0;
        while (true) {
            int i = lower.indexOf(word, from);
            if (i < 0) {
                return false;
            }
            int end = i + word.length();
            boolean startOk = i == 0 || !Character.isLetter(lower.charAt(i - 1));
            boolean endOk = end == lower.length() || !Character.isLetter(lower.charAt(end));
            if (startOk && endOk) {
                return true;
            }
            from = i + 1;
        }
    }
}
