package leasegate.bwgate;

import java.awt.Desktop;
import java.net.URI;
import java.time.Instant;

import javafx.application.Platform;

import leasegate.frame.Parts;

/// What the vault window's keys do with the chosen item: copy one of its values, open its site,
/// sync the vault. Every copy goes through `copy`, which is also what a click on a row calls.
final class VaultActions {

    final VaultWindow w;

    VaultActions(VaultWindow w) { this.w = w; }

    Entry chosen() { return w.list.getSelectionModel().getSelectedItem(); }

    void primary() {
        var e = chosen();
        if (e == null || !w.reveal()) return;
        var field = switch (e.item().type()) { case 2 -> "notes"; case 3 -> "number"; default -> ItemDetail.text(w.shown, "password") != null ? "password" : "username"; };
        var v = field.equals("number") ? ItemDetail.text(w.shown.path("card"), "number") : ItemDetail.text(w.shown, field);
        if (copy(field, v)) w.close();
    }

    void copyField(String field) {
        var e = chosen();
        if (e == null) return;
        if (field.equals("username")) { copy("username", e.username()); return; }
        if (!w.reveal()) return;
        var v = ItemDetail.text(w.shown, field);
        if (v != null && field.equals("totp")) v = Totp.parse(v).code(Instant.now().getEpochSecond());
        copy(field.equals("totp") ? "authenticator code" : field, v);
    }

    boolean copy(String what, String value) {
        var e = chosen();
        if (value == null || value.isEmpty()) { w.say((e == null ? "this item" : e.name()) + " has no " + what, Parts.AMBER); return false; }
        w.locker.touch();
        try { Clip.put(value); }
        catch (RuntimeException x) { w.say("not copied: " + x.getMessage(), Parts.RED); return false; }
        Places.log(what + " copied from the vault window");
        w.say(what + (e == null ? "" : " of " + e.name()) + " copied · cleared in " + Clip.SECONDS + "s", Parts.GREEN);
        return true;
    }

    void openSite() {
        var e = chosen();
        if (e == null || e.uris().isEmpty()) { w.say("no website on this item", Parts.AMBER); return; }
        var u = e.uris().getFirst().trim();
        if (!u.contains("://")) u = "https://" + u;
        if (!u.startsWith("http://") && !u.startsWith("https://")) { w.say("not a web address: " + u, Parts.AMBER); return; }
        var target = u;
        Thread.ofPlatform().daemon().start(() -> {
            try { Desktop.getDesktop().browse(URI.create(target)); }
            catch (Exception x) { Platform.runLater(() -> w.say("cannot open " + target + ": " + x.getMessage(), Parts.RED)); }
        });
        w.say("opened " + e.hosts().getFirst(), Parts.GREEN);
    }

    /// Asks the server for the vault off the FX thread (`force` even when the last sync is recent),
    /// showing each retry's countdown in the status line while the server is slow. One at a time.
    void sync(boolean force) {
        if (syncing) return;
        syncing = true;
        if (force || w.vault.items().isEmpty()) w.say("syncing…", Parts.GREY);
        w.refreshEmpty();
        Thread.ofPlatform().daemon().start(() -> {
            try {
                var before = w.vault.syncedAt;
                BwApi.reporting(msg -> Platform.runLater(() -> w.say(msg.isEmpty() ? "syncing…" : msg, Parts.AMBER)), () -> { w.vault.sync(force); return null; });
                var changed = w.vault.syncedAt != before;
                Platform.runLater(() -> {
                    syncing = false;
                    if (changed) w.reindex();
                    w.say(changed ? w.vault.items().size() + " items, synced" : " ", Parts.GREEN);
                });
            } catch (RuntimeException x) {
                Platform.runLater(() -> { syncing = false; w.refreshEmpty(); w.say("sync failed: " + x.getMessage() + "  ·  F7 tries again", Parts.RED); });
            }
        });
    }

    volatile boolean syncing;
}
