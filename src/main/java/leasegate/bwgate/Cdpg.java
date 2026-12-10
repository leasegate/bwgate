package leasegate.bwgate;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

import static leasegate.bwgate.J.*;

/// The browser gate (cdpg) as bwgate drives it: one profile, scoped to the Bitwarden extension. Each
/// call shells cdpg and returns the JSON reply. The human approves bwgate in cdpgate's window the
/// first time. Runtime.evaluate params (and so the master password) go over stdin, never argv.
final class Cdpg {

    static final String EXT = "nngceckbapebfimnlniiiahkandclblb";
    static final String POPUP = "chrome-extension://" + EXT + "/popup/index.html";
    static final int TIMEOUT = 20000;

    final String profile;
    Cdpg(String profile) { this.profile = profile; }

    /// The profiles cdpg reports, as its `profiles` array. Throws when cdpg or the browser is not up.
    static JsonNode profiles() {
        var root = run(List.of("cdpg", "profiles", "--json"), null);
        if (!root.path("ok").asBoolean(false)) throw new IllegalStateException("cdpg not available (is cdpgate running and unlocked?)");
        return at(root, "profiles");
    }

    JsonNode send(String method, JsonNode params, String target) {
        var cmd = new ArrayList<>(List.of("cdpg", "send", method));
        // params go over stdin, never argv: Windows ProcessBuilder mangles an argument that has both
        // spaces and quotes (JS and values like "Log in" and the password both have spaces).
        if (params != null) cmd.add("--params-stdin");
        if (target != null) { cmd.add("--target"); cmd.add(target); }
        cmd.add("--profiles"); cmd.add(profile);
        cmd.add("--domains"); cmd.add(EXT + ",extensions");
        cmd.add("--timeout"); cmd.add(String.valueOf(TIMEOUT));
        return run(cmd, params == null ? null : params.toString());
    }

    String serviceWorker() {
        for (var t : at(at(send("Target.getTargets", null, null), "result"), "targetInfos"))
            if ("service_worker".equals(str(t, "type"))) return str(t, "targetId");
        return null;
    }

    /// Evaluate `expr` in `target` and return its string value; `__VALUE__` must already be spliced in.
    String eval(String target, String expr, boolean await, boolean gesture) {
        var p = M.createObjectNode().put("expression", expr).put("returnByValue", true);
        if (await) p.put("awaitPromise", true);
        if (gesture) p.put("userGesture", true);
        var r = send("Runtime.evaluate", p, target);
        var v = at(at(at(r, "result"), "result"), "value");
        if (v.isMissingNode()) throw new IllegalStateException("cdpg eval: " + (at(r, "error").isMissingNode() ? r.toString() : str(at(r, "error"), "message")));
        return v.asText();
    }

    String openPopup() {
        var p = M.createObjectNode().put("url", POPUP).put("newWindow", true);
        return str(at(send("Target.createTarget", p, null), "result"), "targetId");
    }

    void activate(String target) { send("Target.activateTarget", M.createObjectNode().put("targetId", target), null); }
    void closeTarget(String target) { send("Target.closeTarget", M.createObjectNode().put("targetId", target), null); }

    static JsonNode run(List<String> cmd, String stdin) {
        try {
            var pb = new ProcessBuilder(cmd).redirectErrorStream(true);
            var p = pb.start();
            if (stdin != null) try (var os = p.getOutputStream()) { os.write(stdin.getBytes(StandardCharsets.UTF_8)); }
            JsonNode last = null;
            var tail = new StringBuilder();
            try (var r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    var j = tryJson(line);
                    if (j != null) last = j; else if (!line.isBlank()) { tail.setLength(0); tail.append(line.strip()); }
                }
            }
            p.waitFor();
            if (last != null) return last;
            throw new IllegalStateException("cdpg gave no JSON reply" + (tail.isEmpty() ? "" : ": " + tail));
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException("interrupted waiting for cdpg"); }
        catch (java.io.IOException e) { throw new IllegalStateException("cannot run cdpg (on PATH?): " + e.getMessage()); }
    }

    static JsonNode tryJson(String line) {
        var t = line.strip();
        if (!t.startsWith("{")) return null;
        try { return M.readTree(t); } catch (Exception e) { return null; }
    }

    /// A string value as a JSON/JS string literal, properly escaped, for splicing into `__VALUE__`.
    static String jsStr(String value) { return M.getNodeFactory().textNode(value).toString(); }
}
