package leasegate.bwgate;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.spec.X509EncodedKeySpec;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Cipher;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import static leasegate.bwgate.J.*;

/// A stand-in for a Bitwarden server, for a CI runner that has no account: the calls bwgate makes,
/// over a made-up vault held in memory (one folder, a few items, one organisation with a collection),
/// on 127.0.0.1. It first writes bwgate's settings, and refuses a machine that already has some.
/// java -cp <classes> leasegate.bwgate.StandInServer <port>
public class StandInServer {

    static final String EMAIL = "trial@example.org", PASSWORD = "trial-master-password", ORG = "org-team";
    static final int ITERATIONS = 100_000;

    final SymKey user = SymKey.of(BwCrypto.random(64)), org = SymKey.of(BwCrypto.random(64));
    final ArrayNode ciphers = M.createArrayNode(), folders = M.createArrayNode();
    String passwordHash, protectedKey, protectedPrivateKey, protectedOrgKey;

    public static void main(String[] args) throws Exception {
        var port = Integer.parseInt(args[0]);
        if (Settings.exists(Places.settings())) throw new IllegalStateException("not on a machine that already has " + Places.settings());
        var s = new StandInServer();
        s.fill();
        var http = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        http.createContext("/", s::handle);
        http.start();
        Files.createDirectories(Places.home());
        Files.writeString(Places.settings(), "server = 'http://127.0.0.1:" + port + "'\nemail = '" + EMAIL
            + "'\nlockAfterMinutes = 0\nlockOnSystemLock = true\nhotkey = 'Ctrl+Alt+B'\n");
        System.out.println("stand-in server on " + port);
    }

    void fill() throws Exception {
        var master = BwCrypto.masterKey(PASSWORD, EMAIL, ITERATIONS);
        passwordHash = BwCrypto.masterPasswordHash(master, PASSWORD);
        protectedKey = EncString.encrypt(user.bytes(), BwCrypto.stretch(master));
        var pair = BwCrypto.rsaPair();
        protectedPrivateKey = EncString.encrypt(pair[1], user);
        var rsa = Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding");
        rsa.init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(pair[0])));
        protectedOrgKey = "4." + BwCrypto.B64.encodeToString(rsa.doFinal(org.bytes()));
        folders.addObject().put("id", "f-work").put("name", EncString.encrypt("Work", user));
        login("GitHub", "alice@example.org", "correct-Horse-7", "https://github.example.com/login");
        login("Mail", "alice@example.org", "m4il-Secret", "https://mail.example.com");
        login("Old", "oldnick", "forum123", "https://forum.example.net");
    }

    void login(String name, String username, String password, String uri) {
        var c = ciphers.addObject().put("id", UUID.randomUUID().toString()).put("type", 1).put("folderId", "f-work")
            .put("name", EncString.encrypt(name, user)).put("revisionDate", "2026-01-01T00:00:00.000Z");
        c.putNull("organizationId");
        var l = c.putObject("login").put("username", EncString.encrypt(username, user)).put("password", EncString.encrypt(password, user));
        l.put("totp", EncString.encrypt("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", user));
        l.putArray("uris").addObject().put("uri", EncString.encrypt(uri, user));
    }

    synchronized void handle(HttpExchange x) throws IOException {
        var path = x.getRequestURI().getPath();
        var method = x.getRequestMethod();
        var body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        System.out.println(method + " " + path);
        try {
            if (path.equals("/identity/accounts/prelogin")) answer(x, 200, M.createObjectNode().put("kdf", 0).put("kdfIterations", ITERATIONS));
            else if (path.equals("/identity/connect/token")) token(x, form(body));
            else if (!"Bearer trial-access".equals(x.getRequestHeaders().getFirst("Authorization"))) answer(x, 401, M.createObjectNode());
            else if (path.equals("/api/sync")) answer(x, 200, sync());
            else if (path.equals("/api/folders")) {
                var f = (ObjectNode) read(body);
                f.put("id", UUID.randomUUID().toString());
                folders.add(f);
                answer(x, 200, f);
            } else if (method.equals("POST") && path.startsWith("/api/ciphers")) {
                var in = read(body);
                var c = (ObjectNode) (in.has("cipher") ? in.get("cipher") : in);
                c.put("id", UUID.randomUUID().toString()).put("revisionDate", "2026-01-02T00:00:00.000Z");
                ciphers.add(c);
                answer(x, 200, c);
            } else if (method.equals("PUT") && path.startsWith("/api/ciphers/")) {
                var id = path.split("/")[3];
                for (int i = 0; i < ciphers.size(); i++) {
                    if (!id.equals(str(ciphers.get(i), "id"))) continue;
                    if (path.endsWith("/delete")) ((ObjectNode) ciphers.get(i)).put("deletedDate", "2026-01-03T00:00:00.000Z");
                    else ciphers.set(i, ((ObjectNode) read(body)).put("id", id));
                    answer(x, 200, ciphers.get(i));
                    return;
                }
                answer(x, 404, M.createObjectNode());
            } else answer(x, 404, M.createObjectNode());
        } catch (RuntimeException e) { e.printStackTrace(); answer(x, 500, M.createObjectNode()); }
    }

    void token(HttpExchange x, Map<String, String> f) throws IOException {
        if ("password".equals(f.get("grant_type")) && !passwordHash.equals(f.get("password"))) {
            answer(x, 400, M.createObjectNode().put("error_description", "invalid_username_or_password"));
            return;
        }
        answer(x, 200, M.createObjectNode().put("access_token", "trial-access").put("refresh_token", "trial-refresh").put("expires_in", 3600)
            .put("Key", protectedKey).put("PrivateKey", protectedPrivateKey));
    }

    ObjectNode sync() {
        var out = M.createObjectNode();
        var profile = out.putObject("profile").put("id", "trial-user");
        profile.putArray("organizations").addObject().put("id", ORG).put("name", "Team").put("key", protectedOrgKey);
        out.set("folders", folders);
        out.set("ciphers", ciphers);
        out.putArray("collections").addObject().put("id", "col-1").put("organizationId", ORG).put("name", EncString.encrypt("Shared", org)).put("readOnly", false);
        return out;
    }

    static Map<String, String> form(String body) {
        var out = new HashMap<String, String>();
        for (var pair : body.split("&")) {
            var kv = pair.split("=", 2);
            if (kv.length == 2) out.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        return out;
    }

    static void answer(HttpExchange x, int status, com.fasterxml.jackson.databind.JsonNode json) throws IOException {
        var bytes = json.toString().getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "application/json");
        x.sendResponseHeaders(status, bytes.length);
        try (var out = x.getResponseBody()) { out.write(bytes); }
    }
}
