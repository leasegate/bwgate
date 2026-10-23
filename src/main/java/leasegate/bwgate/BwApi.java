package leasegate.bwgate;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;

/// The few HTTP calls a vault client needs, against a Bitwarden or Vaultwarden server: prelogin,
/// the token endpoint, sync, and cipher and folder writes. No secret ever travels here in clear;
/// the server only stores and returns ciphertext.
///
/// A server that times out is asked again, after 1, 2, 4, 8 and 16 seconds. A call that can safely
/// run twice (login, sync, an edit, which replaces the item) is retried on any failure to answer
/// and on 429, 502, 503 and 504; one that would create a second item if the first did arrive is
/// retried only when the connection was never made. While it waits, whoever called through
/// `reporting` on this thread is told, so a window can show the countdown.
public final class BwApi {

    public record Answer(int status, JsonNode body) {
        public boolean ok() { return status / 100 == 2; }
    }

    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    static final int ATTEMPTS = 6;
    static final Set<Integer> BUSY = Set.of(429, 502, 503, 504);
    static final Duration CALL = Duration.ofSeconds(30), SYNC = Duration.ofSeconds(90);
    static final ThreadLocal<Consumer<String>> PROGRESS = ThreadLocal.withInitial(() -> s -> {});

    final String server;
    volatile String accessToken;

    public BwApi(String server) { this.server = server.replaceAll("/+$", ""); }

    /// Runs `call` with `progress` told of every retry this thread's calls make (and "" when one answers).
    public static <T> T reporting(Consumer<String> progress, Supplier<T> call) {
        var was = PROGRESS.get();
        PROGRESS.set(progress);
        try { return call.get(); } finally { PROGRESS.set(was); }
    }

    public Answer prelogin(String email) {
        return send(post("/identity/accounts/prelogin", J.M.createObjectNode().put("email", email).toString(), "application/json"), true, CALL);
    }

    public Answer token(Map<String, String> form) {
        return send(post("/identity/connect/token", form(form), "application/x-www-form-urlencoded"), true, CALL);
    }

    public Answer get(String path) { return send(authed(HttpRequest.newBuilder(uri(path)).GET()), true, path.startsWith("/api/sync") ? SYNC : CALL); }

    public Answer post(String path, JsonNode body) { return send(authed(post(path, body.toString(), "application/json")), false, CALL); }

    public Answer put(String path, JsonNode body) {
        return send(authed(HttpRequest.newBuilder(uri(path)).PUT(HttpRequest.BodyPublishers.ofString(body == null ? "{}" : body.toString()))
            .header("Content-Type", "application/json")), true, CALL);
    }

    /// Account registration, for the trial's throwaway account only. Vaultwarden still serves the
    /// older endpoint; the identity one is tried first.
    public Answer register(JsonNode body) {
        var a = send(post("/identity/accounts/register", body.toString(), "application/json"), false, CALL);
        return a.status() == 404 ? send(post("/api/accounts/register", body.toString(), "application/json"), false, CALL) : a;
    }

    HttpRequest.Builder post(String path, String body, String type) {
        return HttpRequest.newBuilder(uri(path)).POST(HttpRequest.BodyPublishers.ofString(body)).header("Content-Type", type);
    }

    HttpRequest.Builder authed(HttpRequest.Builder b) {
        if (accessToken == null) throw new IllegalStateException("not logged in");
        return b.header("Authorization", "Bearer " + accessToken);
    }

    URI uri(String path) { return URI.create(server + path); }

    Answer send(HttpRequest.Builder b, boolean safe, Duration timeout) {
        var req = b.timeout(timeout).header("Accept", "application/json")
            .header("Bitwarden-Client-Name", "cli").header("Bitwarden-Client-Version", "2025.1.0").build();
        var progress = PROGRESS.get();
        for (var attempt = 1; ; attempt++) {
            String why;
            try {
                var r = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (!(safe && BUSY.contains(r.statusCode()) && attempt < ATTEMPTS)) {
                    if (attempt > 1) progress.accept("");
                    var text = r.body();
                    return new Answer(r.statusCode(), text == null || text.isBlank() ? J.M.createObjectNode() : J.read(text));
                }
                why = "the server is busy (HTTP " + r.statusCode() + ")";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted");
            } catch (HttpConnectTimeoutException | ConnectException e) {
                why = "cannot connect to the server";
                if (attempt >= ATTEMPTS) throw failed(attempt, why, e);
            } catch (IOException e) {
                why = e instanceof HttpTimeoutException ? "no answer from the server in " + timeout.toSeconds() + " s" : "the connection failed (" + e.getMessage() + ")";
                if (!safe || attempt >= ATTEMPTS) throw failed(attempt, why, e);
            }
            pause(attempt, why, progress);
        }
    }

    IllegalStateException failed(int attempts, String why, Exception e) {
        PROGRESS.get().accept("");
        return new IllegalStateException(why + (attempts > 1 ? ", " + attempts + " tries" : "") + " (" + server + ")", e);
    }

    /// Waits 1, 2, 4, 8 or 16 s before the next try, saying so every second.
    static void pause(int attempt, String why, Consumer<String> progress) {
        var seconds = 1 << Math.min(attempt - 1, 4);
        for (var left = seconds; left > 0; left--) {
            progress.accept(why + ": trying again in " + left + " s (try " + (attempt + 1) + " of " + ATTEMPTS + ")");
            try { Thread.sleep(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException("interrupted"); }
        }
        progress.accept(why + ": trying again now (try " + (attempt + 1) + " of " + ATTEMPTS + ")…");
    }

    static String form(Map<String, String> m) {
        return new LinkedHashMap<>(m).entrySet().stream().filter(e -> e.getValue() != null)
            .map(e -> enc(e.getKey()) + "=" + enc(e.getValue())).collect(Collectors.joining("&"));
    }

    static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
}
