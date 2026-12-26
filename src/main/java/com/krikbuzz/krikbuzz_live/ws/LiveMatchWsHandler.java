package com.krikbuzz.krikbuzz_live.ws;

import com.krikbuzz.krikbuzz_live.ai.CommentaryService;
import com.krikbuzz.krikbuzz_live.chat.ChatMessage;
import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Realtime fan-out + reconnect replay (plan.md §5).
 *
 * Connect: /ws?matchId=demo&since=<lastSeq>
 * Algorithm: snapshot S = max seq at connect; send backlog (since, S] in order;
 * then live pushes only for seq > S. Sessions track lastSeq; client is also
 * idempotent by seq (drops seq <= lastSeen).
 */
@Component
public class LiveMatchWsHandler extends TextWebSocketHandler {

    private static final String ATTR_MATCH = "matchId";
    private static final String ATTR_LAST_SEQ = "lastSeq";

    private final BallRepository ballRepository;
    private final MatchRepository matchRepository;
    private final CommentaryService commentaryService;
    private final JsonMapper jsonMapper;
    private final int replayMaxBalls;
    private final Map<String, Set<WebSocketSession>> sessionsByMatch = new ConcurrentHashMap<>();

    public LiveMatchWsHandler(BallRepository ballRepository, MatchRepository matchRepository,
                              CommentaryService commentaryService, JsonMapper jsonMapper,
                              @Value("${app.replay.max-balls:300}") int replayMaxBalls) {
        this.ballRepository = ballRepository;
        this.matchRepository = matchRepository;
        this.commentaryService = commentaryService;
        this.jsonMapper = jsonMapper;
        this.replayMaxBalls = replayMaxBalls;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        Map<String, String> query = parseQuery(session.getUri());
        String matchId = query.getOrDefault("matchId", "demo");
        if (!matchRepository.existsById(matchId)) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("match not found"));
            return;
        }
        int since = parseIntOrDefault(query.get("since"), 0);

        // 1. Snapshot current max seq at connect time.
        int snapshot = ballRepository.findTopByMatchIdOrderBySeqDesc(matchId)
                .map(Ball::getSeq)
                .orElse(0);

        // 2. Backlog: balls in (since, S], in order. A stale client (e.g. since=0,
        // first-time visitor) is capped to the most recent `replayMaxBalls` so the
        // replay never grows with the match history (bandwidth / memory safety).
        int effectiveSince = Math.max(since, snapshot - replayMaxBalls);
        List<Ball> backlog = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, effectiveSince);
        for (Ball ball : backlog) {
            if (ball.getSeq() <= snapshot) {
                ball.setCommentary(commentaryService.line(ball));
                send(session, ball);
            }
        }

        // 3. Subscribe; live pushes only for seq > S.
        session.getAttributes().put(ATTR_MATCH, matchId);
        session.getAttributes().put(ATTR_LAST_SEQ, snapshot);
        sessionsByMatch.computeIfAbsent(matchId, k -> ConcurrentHashMap.newKeySet()).add(session);

        // 4. Catch up balls produced between the snapshot and the subscription:
        // broadcasts may already have delivered them (sendIfNewer dedupes), but
        // any that slipped past are sent here so no ball is ever missed.
        while (true) {
            Object lastSeq = session.getAttributes().get(ATTR_LAST_SEQ);
            if (!(lastSeq instanceof Integer last)) {
                break;
            }
            List<Ball> catchUp = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, last);
            if (catchUp.isEmpty()) {
                break;
            }
            for (Ball ball : catchUp) {
                if (ball.getSeq() <= snapshot) {
                    continue;
                }
                ball.setCommentary(commentaryService.line(ball));
                if (!sendIfNewer(session, ball)) {
                    return;
                }
            }
        }
    }

    /** Called by the simulator after a ball is persisted. Never throws outward. */
    public void broadcast(Ball ball) {
        Set<WebSocketSession> sessions = sessionsByMatch.get(ball.getMatchId());
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        // One commentary per ball — everyone must see the same line.
        ball.setCommentary(commentaryService.line(ball));
        for (WebSocketSession session : sessions) {
            // Dedupes against catch-up replay; a slow/dead socket is closed on failure.
            sendIfNewer(session, ball);
        }
    }

    /** Fan-out a chat message to every subscriber of the match (realtime chat). */
    public void broadcastChat(ChatMessage message) {
        Set<WebSocketSession> sessions = sessionsByMatch.get(message.getMatchId());
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        try {
            String payload = jsonMapper.writeValueAsString(Map.of("type", "chat", "message", message));
            TextMessage frame = new TextMessage(payload);
            for (WebSocketSession session : sessions) {
                try {
                    session.sendMessage(frame);
                } catch (Exception e) {
                    try {
                        session.close(CloseStatus.SERVER_ERROR);
                    } catch (IOException ignored) {
                        // ignore
                    }
                }
            }
        } catch (Exception e) {
            // never breaks the message pipeline
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Object matchId = session.getAttributes().get(ATTR_MATCH);
        if (matchId instanceof String id) {
            Set<WebSocketSession> sessions = sessionsByMatch.get(id);
            if (sessions != null) {
                sessions.remove(session);
                if (sessions.isEmpty()) {
                    sessionsByMatch.remove(id);
                }
            }
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        afterConnectionClosed(session, CloseStatus.SERVER_ERROR);
    }

    private void send(WebSocketSession session, Object payload) throws IOException {
        session.sendMessage(new TextMessage(jsonMapper.writeValueAsString(payload)));
    }

    /**
     * Sends the ball only if the session has not seen that seq yet. The
     * synchronized block serializes catch-up replay against live broadcasts so
     * frames stay in seq order and are never sent twice. Returns false when the
     * socket failed and was closed.
     */
    private boolean sendIfNewer(WebSocketSession session, Ball ball) {
        synchronized (session) {
            Object lastSeq = session.getAttributes().get(ATTR_LAST_SEQ);
            if (!(lastSeq instanceof Integer last) || ball.getSeq() <= last) {
                return true;
            }
            try {
                send(session, ball);
                session.getAttributes().put(ATTR_LAST_SEQ, ball.getSeq());
                return true;
            } catch (Exception e) {
                // A slow/dead socket must never slow the feed; close on failure.
                try {
                    session.close(CloseStatus.SERVER_ERROR);
                } catch (IOException ignored) {
                    // ignore
                }
                return false;
            }
        }
    }

    private static Map<String, String> parseQuery(URI uri) {
        Map<String, String> params = new HashMap<>();
        if (uri == null || uri.getQuery() == null) {
            return params;
        }
        for (String pair : uri.getQuery().split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String key = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String value = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                params.put(key, value);
            }
        }
        return params;
    }

    private static int parseIntOrDefault(String value, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Math.max(0, Integer.parseInt(value));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
