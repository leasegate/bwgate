package leasegate.bwgate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.node.ObjectNode;

import static leasegate.bwgate.J.M;

/// A vault made up in memory for the trials: made-up items of every type, encrypted with a random
/// key exactly as a server sends them, in a few folders and one organisation, with no server and no
/// account behind it. The account counts as open, so the vault window shows it.
final class FakeVault {

    static final String TOTP = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

    static BwVault vault() {
        var key = SymKey.of(BwCrypto.random(64));
        var account = new BwAccount(new BwApi("http://127.0.0.1:9"), "trial@example.org", "trial-device");
        account.userKey = key;
        var v = new BwVault(account);
        var folders = Map.of("f-work", "Work", "f-home", "Home stuff", "f-servers", "Servers");
        var items = new ArrayList<Item>();
        add(items, key, "GitHub", 1, "f-work", folders, null, true, false, login("alice@example.org", "correct-Horse-7", TOTP, "https://github.com/login"),
            "Recovery email", "alice.backup@example.org", 0, "PIN", "4711", 1);
        add(items, key, "GitLab", 1, "f-work", folders, null, false, false, login("alice.w", "gl-Pässword", null, "https://gitlab.example.org/users/sign_in?redirect_to_referer=yes&return_to=%2Fgroup%2Fsubgroup%2Fproject%2F-%2Fmerge_requests%2F1234%23note_98765"));
        add(items, key, "Deploy server", 1, "f-work", folders, null, false, false, login("ops-bot", "s3rver!", null, "ssh://deploy.example.net"));
        add(items, key, "Jira", 1, "f-work", folders, null, false, false, login("a.wong", "tickets-2026", null, "https://jira.example.com/login.jsp?os_destination=%2Fsecure%2FRapidBoard.jspa%3FrapidView%3D42%26projectKey%3DPROJ%26view%3Dplanning.nodetail"));
        var ssh = M.createObjectNode();
        ssh.putObject("sshKey").put("privateKey", EncString.encrypt("-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAA\n-----END OPENSSH PRIVATE KEY-----", key))
            .put("publicKey", EncString.encrypt("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIExample build@ci", key))
            .put("keyFingerprint", EncString.encrypt("SHA256:3kX2c1Q7l5Yb8mR0dTqZ", key));
        add(items, key, "Build key", 5, "f-work", folders, null, false, false, ssh);
        add(items, key, "Mail", 1, "f-home", folders, null, true, false, login("alice@example.org", "m4il-Secret", null, "https://mail.example.com"));
        add(items, key, "Bank of Example", 1, "f-home", folders, null, false, true, login("12345678", "very-Secret-bank", null, "https://bank.example.com"));
        add(items, key, "Example Bank app", 1, "f-home", folders, null, false, false, login("12345678", "app-pin-0000", null, "androidapp://com.example.bank"));
        add(items, key, "Old forum", 1, null, folders, null, false, false, login("oldnick", "forum123", null, "forum.example.net"));
        var longOne = login("a-very-long-service-account-name-for-the-build-pipeline@automation.example.org",
            "Zx9-kQ2mW7vR4tY8uI1oP6aS3dF5gH0jK2lL9zX7cV4bN1mQ8wE5rT2yU6iO3pA0sD7fG4hJ1kL8zX5cV2bN9mQ6wE3rT0yU7iO4p", null,
            "https://a-very-long-subdomain-name.of-some-internal-service.example.org/with/a/long/path/to/the/login/page?and=query");
        longOne.put("notes", EncString.encrypt("averylongnotewithoutanyspacesatallsothatitcannotwrapanywhereandmustbebrokensomehowbythewindowitselfotherwiseitpushesthewidth", key));
        add(items, key, "Long values", 1, null, folders, null, false, false, longOne);
        add(items, key, "Shared wifi", 1, null, folders, "org-team", false, false, login(null, "guest-network-pass", null, null));
        var card = M.createObjectNode();
        card.putObject("card").put("cardholderName", EncString.encrypt("Alice Wong", key)).put("brand", EncString.encrypt("Visa", key))
            .put("number", EncString.encrypt("4111111111111111", key)).put("expMonth", EncString.encrypt("09", key))
            .put("expYear", EncString.encrypt("2029", key)).put("code", EncString.encrypt("123", key));
        add(items, key, "Visa card", 3, "f-home", folders, null, false, false, card);
        var note = M.createObjectNode().put("notes", EncString.encrypt("Recovery codes for the mail account:\n1111-2222\n3333-4444\n5555-6666", key));
        add(items, key, "Recovery codes", 2, null, folders, null, false, false, note);
        var id = M.createObjectNode();
        id.putObject("identity").put("title", EncString.encrypt("Ms", key)).put("firstName", EncString.encrypt("Alice", key))
            .put("lastName", EncString.encrypt("Wong", key)).put("passportNumber", EncString.encrypt("X1234567", key));
        add(items, key, "Passport", 4, "f-home", folders, null, false, false, id);
        for (var n : new String[][] {{"Router admin", "admin", "http://192.0.2.1"}, {"Cloud storage", "alice", "https://files.example.com"},
            {"Streaming", "alice@example.org", "https://watch.example.tv"}, {"Domain registrar", "awong", "https://dns.example.net"}})
            add(items, key, n[0], 1, "f-servers", folders, null, false, false, login(n[1], "pw-" + n[0].length(), null, n[2]));
        items.sort((x, y) -> x.path().compareToIgnoreCase(y.path()));
        v.items = List.copyOf(items);
        v.folders = folders;
        v.orgs = Map.of("org-team", "Team");
        return v;
    }

    static List<Entry> entries() { return Entry.of(vault()); }

    static ObjectNode login(String user, String password, String totp, String uri) {
        var c = M.createObjectNode();
        var l = c.putObject("login");
        l.put("username", user).put("password", password).put("totp", totp);
        if (uri != null) l.putArray("uris").addObject().put("uri", uri);
        return c;
    }

    /// `fields` are name, value, type (0 text, 1 hidden), repeated.
    static void add(List<Item> out, SymKey key, String name, int type, String folderId, Map<String, String> folders, String org,
                    boolean fav, boolean reprompt, ObjectNode c, Object... fields) {
        var id = UUID.randomUUID().toString();
        c.put("id", id).put("type", type).put("name", EncString.encrypt(name, key)).put("folderId", folderId).put("organizationId", org)
            .put("favorite", fav).put("reprompt", reprompt ? 1 : 0).put("revisionDate", "2026-10-20T08:15:00.000Z");
        var l = c.path("login");
        if (l instanceof ObjectNode login) {
            for (var f : new String[] {"username", "password", "totp"})
                if (login.hasNonNull(f)) login.put(f, EncString.encrypt(login.get(f).asText(), key));
            login.path("uris").forEach(u -> ((ObjectNode) u).put("uri", EncString.encrypt(u.get("uri").asText(), key)));
        }
        if (fields.length > 0) {
            var arr = c.putArray("fields");
            for (var i = 0; i < fields.length; i += 3)
                arr.addObject().put("name", EncString.encrypt((String) fields[i], key)).put("value", EncString.encrypt((String) fields[i + 1], key)).put("type", (int) fields[i + 2]);
        }
        out.add(new Item(id, name, type, folderId, folderId == null ? null : folders.get(folderId), org, key, c));
    }
}
