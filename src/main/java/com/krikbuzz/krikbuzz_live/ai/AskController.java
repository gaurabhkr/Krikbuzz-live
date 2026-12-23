package com.krikbuzz.krikbuzz_live.ai;

import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches/{matchId}")
public class AskController {

    private final AskService askService;

    public AskController(AskService askService) {
        this.askService = askService;
    }

    public record AskRequest(String question) {
    }

    @PostMapping("/ask")
    public Map<String, String> ask(@PathVariable String matchId, @RequestBody AskRequest request) {
        return askService.ask(matchId, request.question() == null ? "" : request.question());
    }
}
