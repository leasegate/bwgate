package leasegate.bwgate;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

/// One row of the item list: a round mark with the site's first letter, the name with the username
/// and site under it, and where the item lives (folder or organisation) on the right.
final class EntryCell extends ListCell<Entry> {

    static final String[] COLORS = {"#175ddc", "#2e7d32", "#9a6700", "#7b3fb8", "#c2410c", "#0f766e", "#be185d", "#475569"};

    /// A zero preferred width lets the cell follow the list's width, so long names are cut with an
    /// ellipsis instead of widening the list into a horizontal scroll.
    EntryCell() { setPrefWidth(0); }

    @Override protected void updateItem(Entry e, boolean empty) {
        super.updateItem(e, empty);
        setText(null);
        if (empty || e == null) { setGraphic(null); return; }
        var name = new Label(e.name());
        name.getStyleClass().add("cell-name");
        var sub = new Label(e.subtitle());
        sub.getStyleClass().add("cell-sub");
        var text = new VBox(1, name, sub);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        var row = new HBox(10, avatar(e, 15));
        row.getChildren().add(text);
        if (e.favorite()) { var s = new Label("★"); s.getStyleClass().add("star"); s.setMinWidth(Region.USE_PREF_SIZE); row.getChildren().add(s); }
        var where = e.org() != null ? e.org() : e.folder();
        if (where != null) { var t = new Label(where); t.getStyleClass().add("tag"); t.setMinWidth(Region.USE_PREF_SIZE); row.getChildren().add(t); }
        row.setAlignment(Pos.CENTER_LEFT);
        setGraphic(row);
    }

    static Node avatar(Entry e, double r) {
        var key = e.hosts().isEmpty() ? e.name() : e.hosts().getFirst();
        var letter = key.isBlank() ? "?" : key.substring(0, 1).toUpperCase();
        var circle = new Circle(r, Color.web(e.item().type() == 1 ? COLORS[Math.floorMod(key.hashCode(), COLORS.length)] : "#8a94a6"));
        var t = new Text(e.item().type() == 1 ? letter : switch (e.item().type()) { case 2 -> "≡"; case 3 -> "▭"; case 4 -> "☺"; case 5 -> "⚿"; default -> letter; });
        t.setFont(Font.font("Segoe UI", FontWeight.BOLD, r));
        t.setFill(Color.WHITE);
        var p = new StackPane(circle, t);
        p.setMinSize(r * 2, r * 2);
        return p;
    }
}
