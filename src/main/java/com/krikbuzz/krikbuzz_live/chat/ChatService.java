package com.krikbuzz.krikbuzz_live.chat;

import com.krikbuzz.krikbuzz_live.common.ApiException;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
import com.krikbuzz.krikbuzz_live.user.User;
import com.krikbuzz.krikbuzz_live.user.UserRepository;
import com.krikbuzz.krikbuzz_live.ws.LiveMatchWsHandler;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Chat with two-stage moderation (plan.md §2):
 * stage 1 = instant regex blocklist → 422 (not persisted);
 * stage 2 = LLM classification lands in Phase E. Rate limit 5 msgs/10s per user.
 */
@Service
public class ChatService {

    static final int RATE_LIMIT = 5;
    static final Duration RATE_WINDOW = Duration.ofSeconds(10);
    private static final int MAX_TEXT = 500;

    private static final List<String> BLOCKED_WORDS = List.of(
            "idiot", "stupid", "dumb", "hate", "loser", "trash", "suck", "fool", "garbage");

    private final ChatMessageRepository messageRepository;
    private final MatchRepository matchRepository;
    private final UserRepository userRepository;
    private final LiveMatchWsHandler hub;
    private final Map<Long, Deque<Instant>> recentByUser = new ConcurrentHashMap<>();

    public ChatService(ChatMessageRepository messageRepository, MatchRepository matchRepository,
                       UserRepository userRepository, LiveMatchWsHandler hub) {
        this.messageRepository = messageRepository;
        this.matchRepository = matchRepository;
        this.userRepository = userRepository;
        this.hub = hub;
    }

    public record ChatRequest(String text) {
    }

    @Transactional
    public ChatMessage post(String email, String matchId, ChatRequest request) {
        if (!matchRepository.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "match not found");
        }
        if (request.text() == null || request.text().isBlank() || request.text().length() > MAX_TEXT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "message must be 1-500 characters");
        }
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "invalid credentials"));
        Long userId = user.getId();
        checkRateLimit(userId);
        if (isBlocked(request.text())) {
            // Moderated out: explicitly NOT persisted (plan contract).
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "message blocked");
        }
        ChatMessage saved = messageRepository.save(new ChatMessage(userId, matchId, request.text().trim()));
        saved.setUserName(displayName(user, userId));
        // Realtime fan-out; never blocks or breaks the request.
        try {
            hub.broadcastChat(saved);
        } catch (RuntimeException ignored) {
            // broadcast already swallows per-socket errors
        }
        return saved;
    }

    public List<ChatMessage> recent(String matchId) {
        List<ChatMessage> messages = messageRepository.findTop50ByMatchIdOrderByCreatedAtDesc(matchId).reversed();
        Map<Long, User> users = userRepository
                .findAllById(messages.stream().map(ChatMessage::getUserId).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        for (ChatMessage message : messages) {
            message.setUserName(displayName(users.get(message.getUserId()), message.getUserId()));
        }
        return messages;
    }

    private static String displayName(User user, Long userId) {
        String name = user == null ? null : user.getName();
        return (name == null || name.isBlank()) ? "User #" + userId : name.trim();
    }

    private void checkRateLimit(Long userId) {
        Deque<Instant> stamps = recentByUser.computeIfAbsent(userId, k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        while (!stamps.isEmpty() && now - stamps.peekFirst().toEpochMilli() > RATE_WINDOW.toMillis()) {
            stamps.pollFirst();
        }
        if (stamps.size() >= RATE_LIMIT) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "rate limit exceeded: 5 messages per 10 seconds");
        }
        stamps.addLast(Instant.now());
    }

    private boolean isBlocked(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return BLOCKED_WORDS.stream().anyMatch(lower::contains);
    }
}
