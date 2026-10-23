package leasegate.bwgate;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;

/// Starting the tray again, for a new server or account: a new process is started with this one's
/// pid in its environment, and waits for this one to be gone (and its pipe free) before it starts.
final class Restart {

    static final String ENV = "BWGATE_RESTART_AFTER";

    /// In the new process: waits up to 20 s for the one that started it to exit.
    static void waitForPrevious() {
        var pid = System.getenv(ENV);
        if (pid == null) return;
        try { ProcessHandle.of(Long.parseLong(pid)).ifPresent(p -> { try { p.onExit().get(20, TimeUnit.SECONDS); } catch (Exception ignored) {} }); }
        catch (NumberFormatException ignored) {}
    }

    static void now(Runnable beforeQuit) {
        var cmd = new ArrayList<String>();
        var exe = ProcessHandle.current().info().command().orElseThrow(() -> new IllegalStateException("cannot tell how bwgate was started"));
        cmd.add(exe);
        var name = exe.replace('\\', '/').toLowerCase();
        if (name.endsWith("/java.exe") || name.endsWith("/javaw.exe") || name.endsWith("/java")) {
            cmd.add("-cp");
            cmd.add(System.getProperty("java.class.path"));
            cmd.add(BwgateMain.class.getName());
        }
        var pb = new ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.environment().put(ENV, String.valueOf(ProcessHandle.current().pid()));
        try { pb.start(); } catch (Exception e) { throw new IllegalStateException("cannot start bwgate again: " + e.getMessage(), e); }
        Places.log("restarting for new settings");
        Thread.ofPlatform().start(() -> { beforeQuit.run(); Platform.exit(); System.exit(0); });
    }

    private Restart() {}
}
