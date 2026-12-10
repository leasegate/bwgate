package leasegate.bwgate;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;

import leasegate.core.LeaseEngine;
import leasegate.core.LeaseServer;
import leasegate.core.access.*;
import leasegate.transport.LeaseDeniedException;
import leasegate.transport.Links;
import leasegate.ui.*;
import leasegate.frame.*;

/// The bwgate tray: the master password logs in and opens the vault key, which then stays in this
/// process alone. Every request names an item or a folder and a tier, and is answered from an
/// approval made in the window, or not at all. Quitting forgets the key.
public final class BwgateApp extends Application {

    static final String COLOR = "#175ddc";

    Settings settings;
    BwAccount account;
    BwVault vault;
    PassphraseGate gate;

    public static void main(String[] args) {
        System.setProperty("apple.awt.UIElement", "true");
        launch(args);
    }

    @Override public void init() {
        Platform.setImplicitExit(false);
        Restart.waitForPrevious();
    }

    @Override public void start(Stage stage) {
        if (alreadyRunning()) { System.err.println("bwgate is already running"); Platform.exit(); return; }
        stage.setTitle(Places.PRODUCT);
        var brand = new Brand(Places.PRODUCT, COLOR, new GateIcons(BwgateApp.class, "bwgate"));
        settings = settings(brand);
        if (settings == null) { Platform.exit(); System.exit(0); return; }
        GateFrame.styles(GateFrame.Style.of(settings.getWindows()), GateFrame.Style.of(settings.getResizableWindows()));
        account = new BwAccount(new BwApi(settings.getServer()), settings.getEmail(), Places.deviceId());
        vault = new BwVault(account);
        gate = PassphraseGate.external(account::verify);
        var password = UnlockWindow.show(brand, account, settings, "locked: log in to your vault", "Quit bwgate");
        if (password == null || !gate.unlock(password)) { Platform.exit(); System.exit(0); return; }
        Places.log("started and logged in");

        var rules = new BwRules();
        var engine = new LeaseEngine<BwScope>(rules, new BlanketModeApproval<>(new FxApproval<>(gate, rules, brand), gate),
            new KeyedAppStore<>(Places.home().resolve("keyed-apps.json"), rules));
        engine.trustApproval(new FxTrust<>(gate, rules, brand));
        engine.onExpiring(e -> Platform.runLater(() -> ExpiryWarningWindow.show(engine, gate, brand, e)));
        engine.startSweep();

        var locker = new Locker(settings, account, vault, engine::revokeAllNow, () -> reopen(brand)).start();
        var server = LeaseServer.open(Places.runDir(), Places.PIPE);
        var handler = new Handler(engine, vault, locker);
        Thread.ofPlatform().name("bwgate-control").daemon().start(() -> LeaseServer.serve(server, "bwgate", handler::handle));

        var tray = new TrayShell<>(stage, engine, gate, brand,
            () -> account.open() ? vault.items().size() + " item(s) · " + engine.activeGrants().size() + " approval(s)" : "locked");
        var window = new VaultWindow(brand, vault, locker, gate, settings.getBrowserProfiles());
        locker.onLocked = why -> { tray.notify("locked: " + why); Platform.runLater(window::close); };
        Hotkey.listen(settings.getHotkey(), window::toggle, why -> Platform.runLater(() -> tray.notify(why)));
        tray.addItem(TrayShell.item("Search the vault…   " + settings.getHotkey(), window::toggle))
            .addItem(TrayShell.item("Lock now", () -> locker.lock("locked from the tray")))
            .addItem(TrayShell.item("Sync the vault now", () -> Thread.ofPlatform().daemon().start(() -> {
                try { locker.ensureOpen(); vault.sync(true); tray.notify(vault.items().size() + " items"); }
                catch (RuntimeException e) { tray.notify("sync failed: " + e.getMessage()); }
            })))
            .addItem(TrayShell.item("Unlock browser Bitwarden (open profiles)", () -> unlockBrowsers(tray, locker)))
            .addItem(TrayShell.item("Account and settings…", () -> changeSettings(brand)))
            .describe("guards the Bitwarden vault", "https://github.com/leasegate/bwgate")
            .quit("Quit bwgate (the vault key is forgotten; requests stop until it starts again)", account::close)
            .install();
        syncInBackground(tray);
    }

    /// The first sync, off the FX thread: a slow server retries for a minute or more (BwApi), and the
    /// windows must not freeze meanwhile. Requests and the vault window sync again themselves.
    void syncInBackground(TrayShell<BwScope> tray) {
        Thread.ofPlatform().daemon().start(() -> {
            try { vault.sync(true); }
            catch (RuntimeException e) { Platform.runLater(() -> tray.notify("sync failed: " + e.getMessage())); }
        });
    }

    /// From the tray: unlock the Bitwarden extension in the managed browser profiles that are open,
    /// each with its credential item from the vault. Off the FX thread; the outcome goes to the tray.
    void unlockBrowsers(TrayShell<BwScope> tray, Locker locker) {
        Thread.ofPlatform().daemon().start(() -> {
            try {
                locker.ensureOpen();
                var lines = new BrowserUnlock(vault, settings.getBrowserProfiles()).unlockActive();
                tray.notify(String.join("\n", lines));
            } catch (RuntimeException e) { tray.notify("browser unlock failed: " + e.getMessage()); }
        });
    }

    /// The unlock window again, after a lock. True when the vault is open again; it syncs on its next
    /// use (a request, or the vault window), off this thread.
    boolean reopen(Brand brand) {
        var subtitle = account.refreshTokenHeld() ? "locked: type the master password" : "logged out: log in again";
        if (UnlockWindow.show(brand, account, settings, subtitle, "Leave it locked") == null || !account.open()) return false;
        vault.reload();
        return true;
    }

    /// The saved settings, or the setup window when there are none (a fresh machine) or they do not
    /// read. Null when the human quit instead.
    static Settings settings(Brand brand) {
        if (!Settings.exists(Places.settings())) return SetupWindow.show(brand, null, true);
        try { return Settings.load(Places.settings()); }
        catch (IllegalStateException e) {
            GateFrame.tell(brand, "settings", e.getMessage() + "\n\nThe next window writes them again.");
            return SetupWindow.show(brand, null, true);
        }
    }

    /// From the tray: lock settings apply at once; a new server, account or key needs a restart.
    void changeSettings(Brand brand) {
        var s = SetupWindow.show(brand, settings, false);
        if (s == null) return;
        var relogin = !s.getServer().equals(settings.getServer()) || !s.getEmail().equalsIgnoreCase(settings.getEmail());
        var rekey = !s.getHotkey().equals(settings.getHotkey());
        settings.setLockAfterMinutes(s.getLockAfterMinutes());
        settings.setLockOnSystemLock(s.isLockOnSystemLock());
        if (!relogin && !rekey) return;
        var why = relogin ? "bwgate starts again to log in to " + s.getEmail() + " on " + s.getServer() + "; this vault is locked and its approvals end."
            : "The new vault window key, " + s.getHotkey() + ", takes effect when bwgate starts again.";
        if (GateFrame.ask(brand, "restart", why, "Restart now", "Later")) Restart.now(account::close);
    }

    static boolean alreadyRunning() {
        try (var io = Links.open(Places.PRODUCT, Places.runDir(), Places.PIPE)) {
            io.writeFrame("{\"gate\":{\"v\":2,\"op\":\"ping\"}}");
            return io.readFrame() != null;
        } catch (LeaseDeniedException e) { return false; }
    }
}
