package leasegate.bwgate;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import com.fasterxml.jackson.databind.JsonNode;

import leasegate.core.IdleTrim;
import leasegate.core.access.PassphraseGate;
import leasegate.frame.*;
import leasegate.ui.PassphrasePrompt;

/// The human's own view of the vault, opened with the vault window key (Win+') or from the tray:
/// type to search, arrows to choose, Enter copies the password and gets out of the way. Letters
/// belong to the search box, so every action is a function key and every key is a button in the
/// row along the bottom. Made when opened and thrown away when closed, with everything it decrypted,
/// so an idle tray holds no window; a lock closes it.
final class VaultWindow {

    final Brand brand;
    final BwVault vault;
    final Locker locker;
    final PassphraseGate gate;
    final Map<String, String> managed;
    GateFrame frame;
    TextField search;
    ListView<Entry> list;
    ItemDetail detail;
    FilterPane filters;
    Label count, status;
    List<Entry> all = List.of();
    JsonNode shown;
    final Set<String> confirmed = new HashSet<>();
    final VaultActions act = new VaultActions(this);
    boolean maximized;

    VaultWindow(Brand brand, BwVault vault, Locker locker, PassphraseGate gate, Map<String, String> managed) {
        this.brand = brand;
        this.vault = vault;
        this.locker = locker;
        this.gate = gate;
        this.managed = managed;
    }

    /// F10 / the legend button: unlock the Bitwarden extension in the managed browser profiles that
    /// are open, each with its credential item from this vault. Off the FX thread (it drives cdpg).
    void unlockBrowsers() {
        if (managed == null || managed.isEmpty()) { say("no browser profiles set — add [browserProfiles] to settings.toml", Parts.AMBER); return; }
        locker.touch();
        say("unlocking browser Bitwarden in open profiles…", Parts.GREY);
        Thread.ofPlatform().daemon().start(() -> {
            try {
                var lines = new BrowserUnlock(vault, managed).unlockActive();
                Platform.runLater(() -> say(String.join("   ·   ", lines), Parts.GREEN));
            } catch (RuntimeException e) { Platform.runLater(() -> say("browser unlock failed: " + e.getMessage(), Parts.RED)); }
        });
    }

    /// The key: opens the window (after the unlock window when locked), or closes it when it is
    /// already in front. Any thread.
    void toggle() {
        if (!vault.account.open()) {
            Thread.ofPlatform().daemon().start(() -> {
                try { locker.ensureOpen(); Platform.runLater(this::show); } catch (RuntimeException ignored) {}
            });
            return;
        }
        Platform.runLater(() -> { if (frame != null && Front.isFront(frame.stage.getTitle())) close(); else show(); });
    }

    void show() {
        if (!vault.account.open()) { toggle(); return; }
        locker.touch();
        if (frame == null) build();
        if (vault.items().isEmpty()) vault.reload();
        all = Entry.of(vault);
        refresh();
        var fresh = !frame.stage.isShowing();
        frame.stage.show();
        if (fresh && maximized && !frame.isMaximized()) frame.toggleMaximized();
        frame.stage.toFront();
        if (!Front.bring(frame.stage.getTitle())) Places.log("vault window: Windows did not give it the foreground");
        frame.stage.requestFocus();
        search.requestFocus();
        search.selectAll();
        act.sync(false);
    }

    void close() {
        if (frame == null) return;
        detail.stop();
        maximized = frame.isMaximized();
        frame.stage.close();
        frame = null;
        search = null; list = null; detail = null; filters = null;
        all = List.of();
        shown = null;
        confirmed.clear();
        CompletableFuture.delayedExecutor(5, TimeUnit.SECONDS).execute(IdleTrim::trim);
    }

    void build() {
        frame = GateFrame.resizable(brand, "vault").notOnTop().maximizable().onClose(this::close);
        search = new TextField();
        search.setPromptText("Search name, site, username…   f:folder  d:domain  u:user  o:org  t:card  is:fav  has:totp  -word");
        search.getStyleClass().add("search");
        HBox.setHgrow(search, Priority.ALWAYS);
        count = new Label();
        count.getStyleClass().add("count");
        var top = new HBox(12, search, count);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(12, 14, 10, 14));
        list = new ListView<>();
        list.getStyleClass().add("items");
        list.setCellFactory(v -> new EntryCell());
        list.setMinWidth(340);
        list.setMaxWidth(340);
        list.setFocusTraversable(false);
        detail = new ItemDetail(act::copy);
        HBox.setHgrow(detail.node, Priority.ALWAYS);
        detail.node.setMinWidth(0);
        detail.node.setPrefWidth(0);
        filters = new FilterPane(f -> {
            var text = f.key() == null ? strip(search.getText()) : Query.with(search.getText(), f.key(), f.value());
            search.setText(text);
            search.positionCaret(text.length());
            search.requestFocus();
        });
        var middle = new HBox(filters.node, list, detail.node);
        VBox.setVgrow(middle, Priority.ALWAYS);
        status = new Label(" ");
        status.getStyleClass().add("status");
        var keys = new FKeys()
            .bind(KeyCode.ENTER, "Copy password, close", Parts.GREEN, act::primary)
            .bind(KeyCode.F3, "Username", brand.color(), () -> act.copyField("username"))
            .bind(KeyCode.F4, "Password", brand.color(), () -> act.copyField("password"))
            .bind(KeyCode.F5, "Code", brand.color(), () -> act.copyField("totp"))
            .bind(KeyCode.F6, "Open site", brand.color(), act::openSite)
            .bind(KeyCode.F7, "Sync", Parts.GREY, () -> act.sync(true))
            .bind(KeyCode.F8, "Lock", Parts.GREY, () -> locker.lock("locked from the vault window"))
            .bind(KeyCode.F10, "Unlock browsers", brand.color(), this::unlockBrowsers)
            .bind(KeyCode.F11, "Maximize", Parts.GREY, () -> frame.toggleMaximized())
            .bind(KeyCode.ESCAPE, "Close", "#555", () -> { if (search.getText().isEmpty()) close(); else search.clear(); });
        keys.bar.getChildren().add(Parts.button("F9 hold  Show", Parts.GREY, () -> { if (reveal()) detail.reveal(!detail.revealed); }));
        var bottom = new VBox(6, keys.bar, new HBox(status), Parts.small("↑↓ choose · Enter copy password and close · click a row to copy it · copies clear in "
            + Clip.SECONDS + "s · Esc clears the search, then closes", "#8a94a6"));
        bottom.getStyleClass().add("bottom");
        var body = new VBox(top, middle, bottom);
        body.getStyleClass().add("vault");
        body.setPrefSize(1080, 640);
        var scene = frame.scene(body);
        scene.getStylesheets().add(VaultWindow.class.getResource("vault.css").toExternalForm());
        keys.install(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::keys);
        scene.addEventFilter(KeyEvent.KEY_RELEASED, e -> { if (e.getCode() == SecretField.KEY) { detail.reveal(false); e.consume(); } });
        search.textProperty().addListener((o, was, now) -> refresh());
        list.getSelectionModel().selectedItemProperty().addListener((o, was, now) -> select(now));
        frame.stage.focusedProperty().addListener((o, was, now) -> { if (!now && detail != null) detail.reveal(false); });
    }

    void keys(KeyEvent e) {
        if (list == null) return;   // Esc just closed the window: this is the same key event, still on its way
        var sm = list.getSelectionModel();
        var n = list.getItems().size();
        var step = switch (e.getCode()) { case DOWN -> 1; case UP -> -1; case PAGE_DOWN -> 10; case PAGE_UP -> -10; default -> 0; };
        if (step != 0 && n > 0) {
            var i = Math.max(0, Math.min(n - 1, sm.getSelectedIndex() + step));
            sm.select(i);
            list.scrollTo(Math.max(0, i - 3));
            e.consume();
        } else if (e.getCode() == SecretField.KEY) {
            if (reveal()) detail.reveal(true);
            e.consume();
        }
    }

    void refresh() {
        locker.touch();
        var q = Query.parse(search.getText());
        var hits = q.apply(all);
        var before = list.getSelectionModel().getSelectedItem();
        list.getItems().setAll(hits);
        count.setText(hits.size() + " of " + all.size());
        filters.show(all, search.getText());
        var keep = before == null ? -1 : hits.stream().map(x -> x.item().id()).toList().indexOf(before.item().id());
        if (hits.isEmpty()) detail.empty(emptyText());
        else list.getSelectionModel().select(Math.max(0, keep));
        list.scrollTo(Math.max(0, list.getSelectionModel().getSelectedIndex() - 3));
    }

    String emptyText() {
        if (!all.isEmpty()) return "Nothing matches. Esc clears the search.";
        return act.syncing ? "Fetching your vault from the server… the status line below shows how it is going." : "Nothing here yet. F7 asks the server again.";
    }

    void refreshEmpty() { if (frame != null && list.getItems().isEmpty()) detail.empty(emptyText()); }

    void reindex() {
        if (frame == null) return;
        all = Entry.of(vault);
        refresh();
    }

    void select(Entry e) {
        if (e == null || detail == null) return;
        locker.touch();
        shown = e.reprompt() && !confirmed.contains(e.item().id()) ? null : Reveal.item(e.item());
        detail.show(e, shown);
    }

    /// Opens an item that asks for the master password again. True when its secrets may show.
    boolean reveal() {
        var e = list.getSelectionModel().getSelectedItem();
        if (e == null) return false;
        if (shown != null) return true;
        if (!PassphrasePrompt.confirmOnce(gate, brand, "master password", "\"" + e.name() + "\" asks for the master password before its secrets show.")) return false;
        confirmed.add(e.item().id());
        select(e);
        return true;
    }

    void say(String text, String color) {
        if (status == null) return;
        status.setText(text);
        status.setStyle("-fx-text-fill: " + color + ";");
    }

    /// The search text without the left column's filters (what "All items" leaves).
    static String strip(String text) {
        var t = text;
        for (var k : FilterPane.SCOPE) t = Query.with(t, k, null);
        return t;
    }
}
