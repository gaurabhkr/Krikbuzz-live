package com.krikbuzz.krikbuzz_live.prediction;

import com.krikbuzz.krikbuzz_live.common.ApiException;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.Match;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
import com.krikbuzz.krikbuzz_live.match.ScorecardService;
import com.krikbuzz.krikbuzz_live.user.User;
import com.krikbuzz.krikbuzz_live.user.UserRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PredictionService {

    static final int OVERS_PER_INNINGS = 20;
    static final int WICKETS_PER_INNINGS = 10;

    private final PredictionRepository predictionRepository;
    private final BallRepository ballRepository;
    private final MatchRepository matchRepository;
    private final UserRepository userRepository;

    public PredictionService(PredictionRepository predictionRepository, BallRepository ballRepository,
                             MatchRepository matchRepository, UserRepository userRepository) {
        this.predictionRepository = predictionRepository;
        this.ballRepository = ballRepository;
        this.matchRepository = matchRepository;
        this.userRepository = userRepository;
    }

    public record PredictRequest(int innings, int over, int bucket) {
    }

    /** Creates a prediction; locked/duplicate/stale innings → 409. */
    @Transactional
    public Prediction create(String email, String matchId, PredictRequest request) {
        Long userId = userRepository.findByEmail(email)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "invalid credentials"))
                .getId();
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "match not found"));

        if (request.bucket() < 0 || request.bucket() > 2) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "bucket must be 0, 1 or 2");
        }
        if (request.over() < 1 || request.over() > OVERS_PER_INNINGS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "over out of range");
        }
        // A stale page (or a hand-crafted request) must not park a prediction in an
        // innings that has already finished — it could never be scored.
        if (request.innings() != match.getCurrentInnings()) {
            throw new ApiException(HttpStatus.CONFLICT, "predictions are only open for the current innings");
        }
        if (inningsComplete(matchId, request.innings())) {
            throw new ApiException(HttpStatus.CONFLICT, "innings complete: no more overs to predict");
        }
        if (overStarted(matchId, request.innings(), request.over())) {
            throw new ApiException(HttpStatus.CONFLICT, "prediction locked: over already started");
        }

        Prediction prediction = new Prediction(userId, matchId, request.innings(), request.over(), request.bucket());
        try {
            return predictionRepository.save(prediction);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "prediction already exists for this over");
        }
    }

    private boolean overStarted(String matchId, int innings, int over) {
        // Lock happens at the FIRST LEGAL ball of the over (plan §2) —
        // wides/no-balls do not start the over.
        return ballRepository.countByMatchIdAndInningsAndOverAndTypeNotIn(
                matchId, innings, over, ScorecardService.NON_LEGAL_TYPES) > 0;
    }

    /** An innings is done at 20 overs or 10 wickets (same rule as the simulator). */
    private boolean inningsComplete(String matchId, int innings) {
        long legal = ballRepository.countByMatchIdAndInningsAndTypeNotIn(
                matchId, innings, ScorecardService.NON_LEGAL_TYPES);
        if (legal >= (long) OVERS_PER_INNINGS * 6) {
            return true;
        }
        return ballRepository.countByMatchIdAndInningsAndWicketTrue(matchId, innings) >= WICKETS_PER_INNINGS;
    }

    /**
     * Scores every completed, unscored over, then returns the summed leaderboard
     * with each fan's display name (falls back to {@code User #id} when unnamed).
     * Exact bucket = 10 pts, adjacent = 3 pts (plan.md §2).
     */
    @Transactional
    public List<Map<String, Object>> leaderboard(String matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "match not found"));

        List<Prediction> predictions = predictionRepository.findByMatchIdOrderByPointsDesc(matchId);
        for (Prediction prediction : predictions) {
            if (prediction.getPoints() == 0 && overComplete(match, prediction.getInnings(), prediction.getOver())) {
                int runs = ballRepository.findByMatchIdAndInningsAndOverOrderBySeqAsc(
                                matchId, prediction.getInnings(), prediction.getOver())
                        .stream().mapToInt(Ball::getTotalRuns).sum();
                int actualBucket = bucketFor(runs);
                if (actualBucket == prediction.getBucket()) {
                    prediction.setPoints(10);
                } else if (Math.abs(actualBucket - prediction.getBucket()) == 1) {
                    prediction.setPoints(3);
                }
                predictionRepository.save(prediction);
            }
        }

        Map<Long, Integer> totals = new LinkedHashMap<>();
        for (Prediction prediction : predictions) {
            totals.merge(prediction.getUserId(), prediction.getPoints(), Integer::sum);
        }
        Map<Long, User> users = userRepository.findAllById(totals.keySet()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return totals.entrySet().stream()
                .sorted(Map.Entry.<Long, Integer>comparingByValue().reversed())
                .map(entry -> Map.<String, Object>of(
                        "userId", entry.getKey(),
                        "userName", displayName(users.get(entry.getKey()), entry.getKey()),
                        "points", entry.getValue()))
                .toList();
    }

    private boolean overComplete(Match match, int innings, int over) {
        // An earlier innings (or a finished current innings) can never receive more
        // balls, so even a wicket-shortened final over counts as complete.
        if (innings < match.getCurrentInnings() || inningsComplete(match.getId(), innings)) {
            return true;
        }
        long legal = ballRepository.countByMatchIdAndInningsAndOverAndTypeNotIn(
                match.getId(), innings, over, ScorecardService.NON_LEGAL_TYPES);
        return legal >= 6;
    }

    private static String displayName(User user, Long userId) {
        String name = user == null ? null : user.getName();
        return (name == null || name.isBlank()) ? "User #" + userId : name.trim();
    }

    public static int bucketFor(int runs) {
        if (runs <= 5) {
            return 0;
        }
        if (runs <= 10) {
            return 1;
        }
        return 2;
    }
}
