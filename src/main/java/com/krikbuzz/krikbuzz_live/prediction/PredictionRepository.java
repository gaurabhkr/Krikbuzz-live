package com.krikbuzz.krikbuzz_live.prediction;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PredictionRepository extends JpaRepository<Prediction, Long> {

    Optional<Prediction> findByUserIdAndMatchIdAndInningsAndOver(Long userId, String matchId, int innings, int over);

    List<Prediction> findByMatchIdAndInningsAndOver(String matchId, int innings, int over);

    List<Prediction> findByMatchIdOrderByPointsDesc(String matchId);
}
