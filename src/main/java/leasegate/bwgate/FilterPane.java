package leasegate.bwgate;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/// The column on the left, as in Bitwarden: all items, favourites, the types, the folders and the
/// organisations, each with its count. A click writes the filter into the search box (`f:Work`), so
/// the box stays the one place a search is made, and the keyboard does the same by typing it.
final class FilterPane {

    static final String[] SCOPE = {"is", "t", "f", "o"};

    final VBox box = new VBox(1);
    final ScrollPane node = new ScrollPane(box);
    final Consumer<VaultFilter> chosen;

    FilterPane(Consumer<VaultFilter> chosen) {
        this.chosen = chosen;
        box.getStyleClass().add("side-box");
        node.getStyleClass().add("side");
        node.setFitToWidth(true);
        node.setMinWidth(200);
        node.setMaxWidth(200);
        node.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    }

    /// Rebuilds the column for these items, marking the filters the search text already has.
    void show(List<Entry> all, String text) {
        var q = Query.parse(text);
        box.getChildren().clear();
        head("VAULT");
        item(new VaultFilter(null, null, "All items"), all.size(), q.terms().stream().noneMatch(t -> t.key() != null && List.of(SCOPE).contains(t.key())));
        item(new VaultFilter("is", "fav", "Favourites"), count(all, Entry::favorite), has(q, "is", "fav"));
        head("TYPES");
        for (var t : new String[][] {{"login", "Logins"}, {"card", "Cards"}, {"identity", "Identities"}, {"note", "Secure notes"}, {"ssh", "SSH keys"}}) {
            var n = count(all, e -> e.item().typeName().startsWith(t[0]));
            if (n > 0) item(new VaultFilter("t", t[0], t[1]), n, has(q, "t", t[0]));
        }
        group("FOLDERS", all, Entry::folder, "f", "No folder", q);
        if (all.stream().anyMatch(e -> e.org() != null)) group("ORGANISATIONS", all, Entry::org, "o", "My vault", q);
    }

    void group(String title, List<Entry> all, java.util.function.Function<Entry, String> of, String key, String none, Query q) {
        var counts = new TreeMap<String, Integer>(String.CASE_INSENSITIVE_ORDER);
        var without = 0;
        for (var e : all) { var v = of.apply(e); if (v == null) without++; else counts.merge(v, 1, Integer::sum); }
        if (counts.isEmpty()) return;
        head(title);
        for (Map.Entry<String, Integer> c : counts.entrySet()) item(new VaultFilter(key, c.getKey(), c.getKey()), c.getValue(), has(q, key, c.getKey().toLowerCase()));
        if (without > 0) item(new VaultFilter(key, "none", none), without, has(q, key, "none"));
    }

    static boolean has(Query q, String key, String value) { return q.terms().stream().anyMatch(t -> key.equals(t.key()) && !t.not() && t.value().equals(value)); }

    static int count(List<Entry> all, Predicate<Entry> p) { return (int) all.stream().filter(p).count(); }

    void head(String text) {
        var l = new Label(text);
        l.getStyleClass().add("side-head");
        box.getChildren().add(l);
    }

    void item(VaultFilter f, int n, boolean active) {
        var name = new Label(f.label());
        name.setMinWidth(0);
        name.setStyle("-fx-font-size: 12.5; -fx-text-fill: " + (active ? "white" : "#26324a") + ";");
        var count = new Label(String.valueOf(n));
        count.getStyleClass().add("filter-count");
        var gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        var row = new HBox(6, name, gap, count);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("filter");
        if (active) row.getStyleClass().add("active");
        row.setOnMouseClicked(e -> chosen.accept(f));
        box.getChildren().add(row);
    }
}
