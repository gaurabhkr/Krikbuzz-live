package com.krikbuzz.krikbuzz_live.prediction;

import java.util.List;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches/{matchId}")
public class PredictionController {

    private final PredictionService predictionService;

    public PredictionController(PredictionService predictionService) {
        this.predictionService = predictionService;
    }

    @PostMapping("/predictions")
    public Prediction predict(@PathVariable String matchId, Authentication authentication,
                              @RequestBody PredictionService.PredictRequest request) {
        return predictionService.create(authentication.getName(), matchId, request);
    }

    @GetMapping("/leaderboard")
    public List<Map<String, Object>> leaderboard(@PathVariable String matchId) {
        return predictionService.leaderboard(matchId);
    }
}
