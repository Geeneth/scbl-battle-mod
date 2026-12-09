package scbl.bridge;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;

/** MOD-32: the mod's HTTP timeout is deadlineMs + 15 s. */
class DeadlineTimeoutTest {
    @Test
    void timeoutFollowsDeadline() {
        assertEquals(Duration.ofSeconds(195), BrainClient.timeoutFor(180000));
        assertEquals(Duration.ofSeconds(105), BrainClient.timeoutFor(90000));
        assertEquals(Duration.ofSeconds(60), BrainClient.timeoutFor(45000));
        assertEquals(Duration.ofSeconds(125), BrainClient.timeoutFor(110000));
    }

    @Test
    void defaultIs180SecondsAndConfigUsesIt() {
        assertEquals(180000, BrainClient.DEFAULT_DEADLINE_MS);
        ScblBridge.Config c = new ScblBridge.Config();
        assertEquals(180000, c.deadlineMs);
        assertEquals(Duration.ofSeconds(195), c.brainTimeout());
        c.deadlineMs = 120000;
        assertEquals(Duration.ofSeconds(135), c.brainTimeout());
        c.brainTimeoutMs = 3000;
        assertEquals(Duration.ofSeconds(3), c.brainTimeout());
    }

    private static HttpServer slowBrain(long delayMs) throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/decide", ex -> {
            try { Thread.sleep(delayMs); } catch (InterruptedException ignored) { }
            byte[] b = "{\"choice\":\"move 1\"}".getBytes();
            try {
                ex.sendResponseHeaders(200, b.length);
                ex.getResponseBody().write(b);
            } catch (java.io.IOException ignored) { }
            ex.close();
        });
        s.start();
        return s;
    }

    /** A reply slower than the old fixed wait but inside deadline + margin is used; one past it times out. */
    @Test
    void slowAnswerInsideTimeoutIsPlayedAndPastItFails() throws Exception {
        HttpServer s = slowBrain(1500);
        try {
            String url = "http://127.0.0.1:" + s.getAddress().getPort();
            // "deadline" 1 s + 15 s margin would wait far longer than this test needs; use the same shape, scaled.
            BrainClient ok = new BrainClient(url, Duration.ofSeconds(3));
            assertEquals("move 1", ok.decide(new JsonObject()).get().get("choice").getAsString());
            BrainClient tooSlow = new BrainClient(url, Duration.ofMillis(500));
            ExecutionException e = assertThrows(ExecutionException.class, () -> tooSlow.decide(new JsonObject()).get());
            assertNotNull(e.getCause());
        } finally {
            s.stop(0);
        }
    }
}
