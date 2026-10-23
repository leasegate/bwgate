package leasegate.bwgate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import com.fasterxml.jackson.databind.JsonNode;

import static leasegate.bwgate.J.*;

/// The right side of the vault window: the chosen item, decrypted. Secrets show as dots until F9 is
/// held; a click on any row copies its value. The authenticator code counts down while it shows.
/// `shown` is null for an item that asks for the master password again and has not had it yet.
final class ItemDetail {

    static final String DOTS = "••••••••••••";
    static final String[][] CARD = {{"cardholderName", "Cardholder"}, {"brand", "Brand"}, {"number", "Number"}, {"expMonth", "Expires (month)"},
        {"expYear", "Expires (year)"}, {"code", "Security code"}};
    static final String[][] SSH = {{"keyFingerprint", "Fingerprint"}, {"publicKey", "Public key"}, {"privateKey", "Private key"}};

    final VBox box = new VBox(14);
    final ScrollPane node = new ScrollPane(box);
    final BiConsumer<String, String> copy;
    final Map<Label, String> secrets = new LinkedHashMap<>();
    final Timeline tick = new Timeline();
    boolean revealed;

    ItemDetail(BiConsumer<String, String> copy) {
        this.copy = copy;
        box.getStyleClass().add("detail-box");
        node.getStyleClass().add("detail");
        node.setFitToWidth(true);
        node.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        tick.setCycleCount(Animation.INDEFINITE);
        empty("Nothing matches. Clear the search with Esc.");
    }

    void empty(String text) {
        stop();
        var l = new Label(text);
        l.getStyleClass().add("empty");
        l.setWrapText(true);
        box.getChildren().setAll(l);
    }

    void show(Entry e, JsonNode shown) {
        stop();
        var name = new Label(e.name());
        name.getStyleClass().add("detail-name");
        name.setWrapText(true);
        if (e.favorite()) {
            var star = new Label("★");
            star.getStyleClass().add("star");
            star.setStyle("-fx-font-size: 18;");
            name.setGraphic(star);
            name.setContentDisplay(ContentDisplay.RIGHT);
        }
        var where = new Label(e.item().typeName() + "  ·  " + (e.org() != null ? "organisation " + e.org() : "my vault") + (e.folder() != null ? "  ·  folder " + e.folder() : ""));
        where.getStyleClass().add("detail-where");
        var head = new HBox(14, EntryCell.avatar(e, 24), new VBox(2, name, where));
        head.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().setAll(head);
        var main = card();
        if (e.username() != null) row(main, "USERNAME", e.username(), false, "F3 copy");
        if (shown == null) {
            if (e.item().type() == 1) row(main, "PASSWORD", DOTS, false, "F4 asks for the master password");
            if (!main.getChildren().isEmpty()) box.getChildren().add(main);
            box.getChildren().add(muted("This item asks for the master password again before its secrets show. Press F4, F5 or F9."));
            websites(e);
            return;
        }
        var password = text(shown, "password");
        if (password != null) row(main, "PASSWORD", password, true, "F4 copy · hold F9 to see");
        var totp = text(shown, "totp");
        if (totp != null) totpRow(main, totp);
        if (!main.getChildren().isEmpty()) box.getChildren().add(main);
        websites(e);
        section(shown.path("card"), CARD, "number", "code");
        section(shown.path("sshKey"), SSH, "privateKey", null);
        if (shown.path("identity").isObject()) {
            var c = card();
            shown.path("identity").properties().forEach(p -> { if (!p.getValue().isNull()) row(c, p.getKey().toUpperCase(), p.getValue().asText(), false, null); });
            if (!c.getChildren().isEmpty()) box.getChildren().add(c);
        }
        fields(e);
        var notes = text(shown, "notes");
        if (notes != null) {
            var c = card();
            var r = row(c, "NOTES", notes, false, "click to copy");
            ((Label) ((VBox) r.getChildren().getFirst()).getChildren().get(1)).getStyleClass().add("notes");
            box.getChildren().add(c);
        }
        var revised = str(e.item().raw(), "revisionDate");
        if (revised != null) box.getChildren().add(muted("Updated " + revised.replace('T', ' ').replaceAll("\\..*", "") + " UTC"));
    }

    void websites(Entry e) {
        if (e.uris().isEmpty()) return;
        var c = card();
        for (var i = 0; i < e.uris().size(); i++) row(c, i == 0 ? "WEBSITE" : "WEBSITE " + (i + 1), e.uris().get(i), false, i == 0 ? "F6 open · click to copy" : "click to copy");
        box.getChildren().add(c);
    }

    void section(JsonNode sec, String[][] names, String secret1, String secret2) {
        if (!sec.isObject()) return;
        var c = card();
        for (var n : names) {
            var v = text(sec, n[0]);
            if (v != null) row(c, n[1].toUpperCase(), v, n[0].equals(secret1) || n[0].equals(secret2), null);
        }
        if (!c.getChildren().isEmpty()) box.getChildren().add(c);
    }

    /// Custom fields, read off the cipher so a hidden one (type 1) stays dots until F9.
    void fields(Entry e) {
        var c = card();
        at(e.item().raw(), "fields").forEach(f -> {
            try {
                var n = Reveal.dec(str(f, "name"), e.item());
                var v = Reveal.dec(str(f, "value"), e.item());
                if (n != null && v != null) row(c, n.toUpperCase(), v, at(f, "type").asInt(0) == 1, null);
            } catch (RuntimeException ignored) {}
        });
        if (!c.getChildren().isEmpty()) box.getChildren().add(c);
    }

    void totpRow(VBox c, String spec) {
        Totp t;
        try { t = Totp.parse(spec); } catch (RuntimeException x) { row(c, "AUTHENTICATOR", "(unreadable key: " + x.getMessage() + ")", false, null); return; }
        var code = new Label();
        code.getStyleClass().add("totp");
        var left = new Label();
        left.getStyleClass().add("totp-left");
        Runnable paint = () -> {
            var now = Instant.now().getEpochSecond();
            var v = t.code(now);
            code.setText(v.length() == 6 ? v.substring(0, 3) + " " + v.substring(3) : v);
            left.setText(t.secondsLeft(now) + "s");
        };
        paint.run();
        tick.getKeyFrames().setAll(new KeyFrame(Duration.seconds(1), x -> paint.run()));
        tick.play();
        var r = shell(c, "AUTHENTICATOR CODE", new HBox(10, code, left), "F5 copy");
        r.setOnMouseClicked(x -> copy.accept("authenticator code", t.code(Instant.now().getEpochSecond())));
    }

    HBox row(VBox c, String label, String value, boolean secret, String key) {
        var v = new Label(secret && !revealed ? DOTS : value);
        v.getStyleClass().add("row-value");
        v.setWrapText(true);
        if (secret) { v.getStyleClass().add("secret"); secrets.put(v, value); }
        var r = shell(c, label, v, key);
        r.setOnMouseClicked(x -> copy.accept(label.toLowerCase(), value));
        return r;
    }

    HBox shell(VBox c, String label, Node value, String key) {
        var l = new Label(label);
        l.getStyleClass().add("row-label");
        var left = new VBox(2, l, value);
        left.setMinWidth(0);
        HBox.setHgrow(left, Priority.ALWAYS);
        var r = new HBox(10, left);
        if (key != null) { var k = new Label(key); k.getStyleClass().add("row-key"); k.setMinWidth(Region.USE_PREF_SIZE); r.getChildren().add(k); }
        r.setAlignment(Pos.CENTER_LEFT);
        r.getStyleClass().add("row");
        if (!c.getChildren().isEmpty()) r.getStyleClass().add("row-sep");
        c.getChildren().add(r);
        return r;
    }

    static VBox card() {
        var c = new VBox();
        c.getStyleClass().add("card");
        return c;
    }

    static Label muted(String text) {
        var l = new Label(text);
        l.getStyleClass().add("muted");
        l.setWrapText(true);
        return l;
    }

    static String text(JsonNode n, String field) {
        var v = n.path(field);
        return v.isMissingNode() || v.isNull() || v.asText().isEmpty() ? null : v.asText();
    }

    void reveal(boolean on) {
        revealed = on;
        secrets.forEach((l, v) -> l.setText(on ? v : DOTS));
    }

    void stop() {
        revealed = false;
        tick.stop();
        secrets.clear();
    }
}
