package com.krikbuzz.krikbuzz_live.match;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BallRepository extends JpaRepository<Ball, Long> {

    Optional<Ball> findTopByMatchIdOrderBySeqDesc(String matchId);

    List<Ball> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, int seq);

    List<Ball> findByMatchIdAndInningsOrderBySeqAsc(String matchId, int innings);

    long countByMatchIdAndInnings(String matchId, int innings);

    long countByMatchIdAndInningsAndWicketTrue(String matchId, int innings);

    /**
     * Counts legal balls (over progression uses legal deliveries only).
     */
    long countByMatchIdAndInningsAndTypeNotIn(String matchId, int innings, List<BallType> excludedTypes);
}
