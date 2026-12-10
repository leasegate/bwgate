package leasegate.bwgate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.dataformat.toml.TomlMapper;

import datapotter.datahelper.Data;

/// `~/leasegate/bwgate/settings.toml`: which server and which account, when the vault locks itself
/// (Bitwarden's vault timeout: after `lockAfterMinutes` without a request, 0 for never, and when
/// Windows locks; `timeoutAction` "lock" or "logout"), and the key that opens the vault window. No
/// password here; it is typed into the tray and kept nowhere. Written by the setup window.
@Data
public final class Settings extends Settings_A {
    String server;
    String email;
    int lockAfterMinutes = 15;
    boolean lockOnSystemLock = true;
    String timeoutAction = "lock";
    String hotkey = "Win+'";
    /// How windows are framed: 'glow' or 'native' (the platform's frame, maximize and snap); `resizableWindows`
    /// for the ones that resize, such as the vault window.
    String windows = "glow";
    String resizableWindows = "native";
    /// Browser profiles whose Bitwarden extension bwgate may unlock, each mapped to the vault item
    /// (login) holding that profile's Bitwarden credentials. A profile not listed here is never
    /// touched; a profile on a different Bitwarden account simply names a different item. `[browserProfiles]`.
    java.util.Map<String, String> browserProfiles = new java.util.LinkedHashMap<>();

    public boolean logoutOnTimeout() { return "logout".equalsIgnoreCase(timeoutAction); }

    static final TomlMapper TOML = TomlMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    public static boolean exists(Path file) { return Files.exists(file); }

    public static Settings load(Path file) {
        if (!Files.exists(file)) throw new IllegalStateException("bwgate has no settings yet: write " + file + " with server = '...' and email = '...'");
        try {
            var s = TOML.readValue(file.toFile(), Settings.class);
            if (s.getServer() == null || s.getEmail() == null) throw new IllegalStateException("server and email are both needed");
            return s;
        } catch (IllegalStateException e) { throw new IllegalStateException(file + ": " + e.getMessage(), e); }
        catch (Exception e) { throw new IllegalStateException("cannot read " + file + ": " + e.getMessage(), e); }
    }

    public void save(Path file) {
        var m = new LinkedHashMap<String, Object>();
        m.put("server", server);
        m.put("email", email);
        m.put("lockAfterMinutes", lockAfterMinutes);
        m.put("lockOnSystemLock", lockOnSystemLock);
        m.put("timeoutAction", timeoutAction);
        m.put("hotkey", hotkey);
        m.put("windows", windows);
        m.put("resizableWindows", resizableWindows);
        if (browserProfiles != null && !browserProfiles.isEmpty()) m.put("browserProfiles", browserProfiles);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, TOML.writeValueAsString(m));
        } catch (Exception e) { throw new IllegalStateException("cannot write " + file + ": " + e.getMessage(), e); }
    }

    public Settings copy() {
        var s = new Settings();
        s.server = server;
        s.email = email;
        s.lockAfterMinutes = lockAfterMinutes;
        s.lockOnSystemLock = lockOnSystemLock;
        s.timeoutAction = timeoutAction;
        s.hotkey = hotkey;
        s.windows = windows;
        s.resizableWindows = resizableWindows;
        s.browserProfiles = new java.util.LinkedHashMap<>(browserProfiles);
        return s;
    }
}
