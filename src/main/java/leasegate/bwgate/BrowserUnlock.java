package leasegate.bwgate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static leasegate.bwgate.J.*;

/// Unlocks the Bitwarden extension in the managed browser profiles that are currently loaded, each
/// with its own credential item from the vault. bwgate must be open: the vault key reads the
/// credentials, and nothing is written anywhere. One outcome line per managed profile.
final class BrowserUnlock {

    final BwVault vault;
    final Map<String, String> managed;

    BrowserUnlock(BwVault vault, Map<String, String> managed) {
        this.vault = vault;
        this.managed = managed == null ? Map.of() : managed;
    }

    List<String> unlockActive() {
        if (!vault.account.open()) throw new IllegalStateException("bwgate is locked");
        if (managed.isEmpty()) return List.of("no browser profiles set — add [browserProfiles] to settings.toml");
        var loaded = loadedNames();
        var out = new ArrayList<String>();
        for (var e : managed.entrySet()) {
            if (!loaded.contains(e.getKey())) { out.add(e.getKey() + ": not open, skipped"); continue; }
            try { out.add(e.getKey() + ": " + one(e.getKey(), e.getValue())); }
            catch (RuntimeException x) { out.add(e.getKey() + ": failed — " + x.getMessage()); }
        }
        return out;
    }

    String one(String profile, String credItem) {
        var cdpg = new Cdpg(profile);
        var sw = cdpg.serviceWorker();
        if (sw == null) return "Bitwarden not loaded here";
        var state = cdpg.eval(sw, BrowserJs.STATE, true, false);
        if (state.equals("unlocked")) return "already unlocked";
        var item = vault.find(credItem);
        var pw = Reveal.field(item, "password");
        var drive = new BrowserDrive(cdpg);
        return switch (state) {
            case "locked" -> drive.unlock(pw);
            case "loggedout" -> drive.login(Reveal.field(item, "username"), pw);
            default -> "unexpected state: " + state;
        };
    }

    Set<String> loadedNames() {
        var set = new HashSet<String>();
        for (var p : Cdpg.profiles()) if (p.path("loaded").asBoolean(false)) set.add(str(p, "name"));
        return set;
    }
}
