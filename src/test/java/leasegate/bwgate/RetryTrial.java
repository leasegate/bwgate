package leasegate.bwgate;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

/// BwApi against a local server that misbehaves on purpose: it answers 503 twice and then 200, so a
/// prelogin must get through on the third try with the countdown reported; and a create (POST) to a
/// path that always answers 503 must not be sent twice. No real server is involved.
/// java -cp <classes> leasegate.bwgate.RetryTrial
public class RetryTrial {

    static int failed;

    public static void main(String[] args) throws Exception {
        var hits = new AtomicInteger();
        var posts = new AtomicInteger();
        var http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.createContext("/identity/accounts/prelogin", x -> {
            var n = hits.incrementAndGet();
            var body = n < 3 ? "" : "{\"kdf\":0,\"kdfIterations\":600000}";
            x.sendResponseHeaders(n < 3 ? 503 : 200, body.isEmpty() ? -1 : body.length());
            if (!body.isEmpty()) x.getResponseBody().write(body.getBytes());
            x.close();
        });
        http.createContext("/api/ciphers", x -> { posts.incrementAndGet(); x.sendResponseHeaders(503, -1); x.close(); });
        http.start();
        var api = new BwApi("http://127.0.0.1:" + http.getAddress().getPort());

        var said = new ArrayList<String>();
        var start = System.nanoTime();
        var a = BwApi.reporting(said::add, () -> api.prelogin("trial@example.org"));
        var took = Duration.ofNanos(System.nanoTime() - start);
        check("prelogin gets through on the third try", a.ok() && hits.get() == 3);
        check("it waited 1 s then 2 s (about 3 s), took " + took.toMillis() + " ms", took.toMillis() >= 2900 && took.toMillis() < 6000);
        check("the countdown was reported", said.stream().anyMatch(s -> s.contains("trying again in 2 s (try 3 of 6)")));
        check("and cleared when it answered", said.getLast().isEmpty());
        System.out.println("    said: " + said);

        api.accessToken = "trial";
        var p = api.post("/api/ciphers", J.M.createObjectNode());
        check("a create that the server answered is not sent again", p.status() == 503 && posts.get() == 1);

        var dead = new BwApi("http://127.0.0.1:9");
        var lines = new ArrayList<String>();
        try { BwApi.reporting(lines::add, () -> dead.prelogin("trial@example.org")); check("a server that never answers fails in the end", false); }
        catch (IllegalStateException e) { check("a server that never answers fails after 6 tries: " + e.getMessage(), e.getMessage().contains("6 tries")); }

        http.stop(0);
        System.out.println(failed == 0 ? "ALL CHECKS PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    static void check(String label, boolean ok) {
        if (!ok) failed++;
        System.out.println((ok ? "ok - " : "FAILED - ") + label);
    }
}
