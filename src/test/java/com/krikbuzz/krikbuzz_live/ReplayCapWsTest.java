package com.krikbuzz.krikbuzz_live;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.krikbuzz_live.match.Ball;
import com.krikbuzz.krikbuzz_live.match.BallRepository;
import com.krikbuzz.krikbuzz_live.match.BallType;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * WS backlog (backfill + catch-up) is capped to `app.replay.max-balls` for a stale
 * client (since=0), while a recent `since` still gets every missed ball in order.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.simulator.fixed-delay-ms=600000",
        "app.replay.max-balls=5",
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_replay_cap_ws;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"
})
class ReplayCapWsTest {

    @LocalServerPort
    private int port;

    @Autowired
    private BallRepository ballRepository;

    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void seedTwelveBalls() {
        // The simulator may have produced a startup ball; reset so seqs are exactly 1..12.
        ballRepository.deleteAll();
        List<Ball> balls = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            balls.add(new Ball("demo", i, 1, (i - 1) / 6 + 1, (i - 1) % 6 + 1,
                    BallType.LEGAL, 1, 0, 1, false, null, "Batter", "Bowler"));
        }
        ballRepository.saveAll(balls);
    }

    private static class Listener implements WebSocket.Listener {
        final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        private final StringBuilder buffer = new StringBuilder();

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                frames.add(buffer.toString());
                buffer.setLength(0);
            }
            webSocket.request(1);
            return null;
        }
    }

    private List<Integer> seqsReceived(int since, int expectedCount) throws Exception {
        Listener listener = new Listener();
        WebSocket socket = client.newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=demo&since=" + since), listener)
                .join();
        try {
            List<Integer> seqs = new ArrayList<>();
            long deadline = System.currentTimeMillis() + 3000;
            while (seqs.size() < expectedCount && System.currentTimeMillis() < deadline) {
                String frame = listener.frames.poll(200, TimeUnit.MILLISECONDS);
                if (frame == null) {
                    continue;
                }
                Matcher m = Pattern.compile("\"seq\":(\\d+)").matcher(frame);
                if (m.find()) {
                    seqs.add(Integer.parseInt(m.group(1)));
                }
            }
            return seqs;
        } finally {
            socket.abort();
        }
    }

    @Test
    void staleClientGetsOnlyTheMostRecentBallsInOrder() throws Exception {
        assertThat(seqsReceived(0, 5)).containsExactly(8, 9, 10, 11, 12);
    }

    @Test
    void recentSinceStillGetsEveryMissedBall() throws Exception {
        assertThat(seqsReceived(10, 2)).containsExactly(11, 12);
    }
}
