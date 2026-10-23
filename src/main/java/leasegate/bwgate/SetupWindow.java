package leasegate.bwgate;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import leasegate.frame.*;

import static leasegate.bwgate.J.at;

/// Which server and which account, the vault timeout and the window's key: shown on a fresh machine
/// before anything else, and from the tray later. Enter checks the server and the email (a prelogin,
/// which needs no password) and saves; when the check fails, Enter again saves anyway. Returns the
/// saved settings, or null when the human left without saving.
final class SetupWindow {

    static final String US = "https://vault.bitwarden.com", EU = "https://vault.bitwarden.eu";

    static Settings show(Brand brand, Settings current, boolean firstRun) {
        var f = new GateFrame(brand, firstRun ? "first start: which vault?" : "account and settings").modal();
        if (firstRun) f.notClosable();
        var s = current == null ? new Settings() : current.copy();
        var server = field(s.getServer(), "https://vault.example.org  (your Vaultwarden or Bitwarden server)");
        var email = field(s.getEmail(), "the email you log in to the vault with");
        var minutes = field(String.valueOf(s.getLockAfterMinutes()), "0 for never");
        var hotkey = field(s.getHotkey(), "Win+'");
        var onLock = new CheckBox("Lock the vault when Windows locks");
        onLock.setMnemonicParsing(false);
        onLock.setSelected(s.isLockOnSystemLock());
        var status = Parts.line(" ", Parts.GREY);
        var result = new Settings[1];
        var failedFor = new String[1];
        Runnable save = () -> {
            var url = server.getText().trim().replaceAll("/+$", "");
            var mail = email.getText().trim();
            int mins;
            try { mins = Integer.parseInt(minutes.getText().trim()); } catch (NumberFormatException e) { status(status, "lock after: a number of minutes", Parts.RED); return; }
            if (!url.matches("https?://.+")) { status(status, "the server is a URL: https://...", Parts.RED); server.requestFocus(); return; }
            if (!mail.contains("@")) { status(status, "type the account's email", Parts.RED); email.requestFocus(); return; }
            try { Hotkey.parse(hotkey.getText().trim()); } catch (IllegalArgumentException e) { status(status, e.getMessage(), Parts.RED); hotkey.requestFocus(); return; }
            s.setServer(url);
            s.setEmail(mail);
            s.setLockAfterMinutes(Math.max(0, mins));
            s.setLockOnSystemLock(onLock.isSelected());
            s.setHotkey(hotkey.getText().trim());
            var key = url + " " + mail;
            Runnable write = () -> {
                try { s.save(Places.settings()); result[0] = s; f.stage.close(); }
                catch (RuntimeException e) { status(status, e.getMessage(), Parts.RED); }
            };
            if (key.equals(failedFor[0])) { write.run(); return; }
            status(status, "checking " + url + " …", Parts.GREY);
            Thread.ofPlatform().daemon().start(() -> {
                var problem = check(url, mail);
                Platform.runLater(() -> {
                    if (problem == null) { write.run(); return; }
                    failedFor[0] = key;
                    status(status, problem + "  ·  Enter again saves it anyway", Parts.AMBER);
                });
            });
        };
        var keys = new FKeys()
            .bind(KeyCode.ENTER, "Save", Parts.GREEN, save)
            .bind(KeyCode.F3, "Bitwarden US", "#175ddc", () -> { server.setText(US); email.requestFocus(); })
            .bind(KeyCode.F4, "Bitwarden EU", "#175ddc", () -> { server.setText(EU); email.requestFocus(); })
            .bind(KeyCode.ESCAPE, firstRun ? "Quit bwgate" : "Cancel", "#555", f.stage::close);
        var grid = new GridPane(10, 8);
        row(grid, 0, "Server", server);
        row(grid, 1, "Email", email);
        row(grid, 2, "Lock after (min)", minutes);
        row(grid, 3, "Vault window key", hotkey);
        grid.add(onLock, 1, 4);
        var intro = new Label(firstRun
            ? "bwgate keeps your Bitwarden or Vaultwarden vault open in this tray. Tell it where the vault is; the master password comes next, and is kept nowhere."
            : "A new server or email logs in again (bwgate restarts). The lock settings apply at once.");
        intro.setWrapText(true);
        var body = new VBox(12, intro, grid, status, keys.bar,
            Parts.small("Enter save · F3/F4 fill in Bitwarden's cloud · Tab next field · Esc " + (firstRun ? "quit" : "cancel"), "#777"));
        body.setPadding(new Insets(16));
        body.setPrefWidth(560);
        keys.install(f.scene(body));
        f.stage.setOnShown(e -> { f.stage.toFront(); (server.getText().isBlank() ? server : email).requestFocus(); });
        f.stage.showAndWait();
        return result[0];
    }

    /// Null when the server answers a prelogin for this email; otherwise what went wrong.
    static String check(String url, String email) {
        try {
            var a = new BwApi(url).prelogin(email);
            if (!a.ok()) return url + " answered HTTP " + a.status() + " (is it a Bitwarden or Vaultwarden server?)";
            if (at(a.body(), "kdf").asInt(0) != 0) return "this account uses Argon2id; bwgate does PBKDF2 only for now";
            return null;
        } catch (RuntimeException e) { return e.getMessage(); }
    }

    static TextField field(String value, String prompt) {
        var t = new TextField(value == null ? "" : value);
        t.setPromptText(prompt);
        GridPane.setHgrow(t, Priority.ALWAYS);
        return t;
    }

    static void row(GridPane g, int r, String name, Node field) {
        var l = new Label(name);
        l.setStyle("-fx-font-weight: bold;");
        g.addRow(r, l, field);
    }

    static void status(Label l, String text, String color) {
        l.setText(text);
        l.setStyle("-fx-font-size: 11; -fx-font-weight: bold; -fx-text-fill: " + color + ";");
    }

    private SetupWindow() {}
}
