package scbl.bridge;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Async HTTP client for the brain. Never blocks the caller; the bearer comes only from SCBL_BRIDGE_SECRET. */
public final class BrainClient {
    /** Default model deadline; the brain's DEFAULT_DEADLINE_MS must equal it. */
    public static final int DEFAULT_DEADLINE_MS = 180000;
    /** How long past the model deadline the mod waits for the brain's reply. */
    public static final Duration MARGIN = Duration.ofSeconds(15);
    public static final Duration TIMEOUT = timeoutFor(DEFAULT_DEADLINE_MS);

    /** The mod's HTTP timeout for a model deadline: deadline + 15 s, so deadlineMs is the only knob. */
    public static Duration timeoutFor(int deadlineMs) {
        return Duration.ofMillis(Math.max(1, deadlineMs)).plus(MARGIN);
    }
    private static final Gson GSON = new Gson();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String baseUrl;
    private final Duration timeout;

    public BrainClient(String baseUrl) {
        this(baseUrl, TIMEOUT);
    }

    public BrainClient(String baseUrl, Duration timeout) {
        this.timeout = timeout;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    private HttpRequest.Builder request(String path) {
        String secret = System.getenv("SCBL_BRIDGE_SECRET");
        if (secret == null || secret.isEmpty()) throw new IllegalStateException("SCBL_BRIDGE_SECRET is not set");
        return HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(timeout)
                .header("Authorization", "Bearer " + secret);
    }

    private CompletableFuture<JsonObject> send(HttpRequest req) {
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS)
                .thenApply(r -> {
                    if (r.statusCode() != 200) throw new IllegalStateException("brain HTTP " + r.statusCode());
                    return JsonParser.parseString(r.body()).getAsJsonObject();
                });
    }

    private CompletableFuture<JsonObject> post(String path, JsonObject body) {
        try {
            return send(request(path).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body))).build());
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /** Model id -> display name. */
    public CompletableFuture<Map<String, String>> health() {
        try {
            return send(request("/health").GET().build()).thenApply(o -> {
                Map<String, String> models = new LinkedHashMap<>();
                o.getAsJsonObject("models").entrySet().forEach(e -> models.put(e.getKey(), e.getValue().getAsString()));
                return models;
            });
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    public CompletableFuture<JsonObject> decide(JsonObject body) {
        return post("/decide", body);
    }

    public CompletableFuture<JsonObject> result(JsonObject body) {
        return post("/result", body);
    }

    /** Tells the brain the mod replaced this seat's decision, so its log shows what was really played. */
    public CompletableFuture<JsonObject> fallback(JsonObject body) {
        return post("/fallback", body);
    }
}
