package leasegate.bwgate;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.util.Duration;

import leasegate.core.access.PassphraseGate;
import leasegate.frame.*;

/// The vault window over the made-up vault (FakeVault), no server. `shots <dir>` walks through
/// searches, filters and item types and saves a picture of each to `<dir>`, then exits; `live`
/// leaves it running with the vault window key registered, to try by hand (the master password of
/// a re-prompting item is `trial`). Run with a scratch `-Dbwgate.home` so nothing touches the real one.
/// java -Dbwgate.home=<scratch> -cp <classes> leasegate.bwgate.VaultWindowTrial shots <dir> | live
public class VaultWindowTrial extends Application {

    public static void main(String[] args) { launch(args); }

    @Override public void start(Stage stage) {
        Platform.setImplicitExit(false);
        GateFrame.styles(GateFrame.Style.GLOW, GateFrame.Style.of(System.getProperty("resizable", "native")));
        var args = getParameters().getRaw();
        var brand = new Brand(Places.PRODUCT, BwgateApp.COLOR, new GateIcons(BwgateApp.class, "bwgate"));
        var vault = FakeVault.vault();
        vault.syncedAt = Instant.now().plusSeconds(3600);
        var settings = new Settings();
        var gate = PassphraseGate.external("trial"::equals);
        gate.unlock("trial");
        var locker = new Locker(settings, vault.account, vault, () -> {}, () -> false);
        var w = new VaultWindow(brand, vault, locker, gate, java.util.Map.of());
        if (args.isEmpty() || args.getFirst().equals("live")) {
            Hotkey.listen("Win+'", () -> { System.out.println("hotkey pressed"); w.toggle(); }, why -> System.out.println("hotkey: " + why));
            System.out.println("live: press Win+'");
            return;
        }
        var dir = Path.of(args.get(1));
        if (args.getFirst().equals("setup")) {
            var p = new PauseTransition(Duration.millis(900));
            p.setOnFinished(e -> {
                var s = javafx.stage.Window.getWindows().stream().filter(x -> x.isShowing() && x.getScene() != null).toList().getLast();
                save(s.getScene(), dir, "20-setup-first-run");
                ((Stage) s).close();
            });
            p.play();
            SetupWindow.show(brand, null, true);
            Platform.exit();
            System.exit(0);
            return;
        }
        w.show();
        if (args.getFirst().equals("maxshot")) {
            var steps = new ArrayList<Runnable>();
            steps.add(() -> w.frame.toggleMaximized());
            steps.add(() -> {});
            steps.add(() -> {
                try {
                    var r = new java.awt.Robot().createScreenCapture(new java.awt.Rectangle(java.awt.Toolkit.getDefaultToolkit().getScreenSize()));
                    ImageIO.write(r, "png", dir.resolve("40-maximized-screen.png").toFile());
                    System.out.println("maximized " + w.frame.isMaximized() + " stage " + w.frame.stage.getX() + "," + w.frame.stage.getY() + " " + w.frame.stage.getWidth() + "x" + w.frame.stage.getHeight()
                        + "  work area " + javafx.stage.Screen.getPrimary().getVisualBounds());
                } catch (Exception e) { System.out.println("capture failed: " + e); }
                w.frame.toggleMaximized();
            });
            steps.add(() -> { System.out.println("restored, maximized=" + w.frame.isMaximized()); Platform.exit(); System.exit(0); });
            run(steps, 0);
            return;
        }
        if (args.getFirst().equals("motion")) {
            var gaps = new ArrayList<Long>();
            var last = new long[1];
            var steps = new ArrayList<Runnable>();
            w.frame.stage.widthProperty().addListener((o, a, b) -> { var now = System.nanoTime(); if (last[0] != 0 && now - last[0] < 300_000_000L) gaps.add((now - last[0]) / 1_000_000); last[0] = now; });
            steps.add(() -> w.frame.toggleMaximized());
            steps.add(() -> w.frame.toggleMaximized());
            steps.add(() -> w.frame.toggleMaximized());
            steps.add(() -> w.frame.toggleMaximized());
            steps.add(() -> {

                var s = gaps.stream().mapToLong(Long::longValue).summaryStatistics();
                var slow = gaps.stream().filter(g -> g > 25).count();
                System.out.println("gaps " + gaps);
                System.out.println("frames " + s.getCount() + "  mean " + String.format("%.1f", s.getAverage()) + " ms  max " + s.getMax() + " ms  over 25 ms: " + slow);
                Platform.exit();
                System.exit(0);
            });
            run(steps, 0);
            return;
        }
        if (args.getFirst().equals("shake")) {
            var widths = new ArrayList<String>();
            var steps = new ArrayList<Runnable>();

            for (var i = 0; i < w.list.getItems().size(); i++) {
                var n = i;
                steps.add(() -> {
                    w.list.getSelectionModel().select(n);
                    if (!w.list.getItems().get(n).reprompt()) press(w, KeyCode.F9);
                });
                steps.add(() -> widths.add(String.format("%-18s side %4.0f  list %4.0f  detail %4.0f  window %4.0f", w.list.getSelectionModel().getSelectedItem().name(),
                    w.filters.node.getWidth(), w.list.getWidth(), w.detail.node.getWidth(), w.frame.stage.getWidth())));
            }
            steps.add(() -> { w.search.setText("long"); press(w, KeyCode.F9); });
            steps.add(() -> shot(w, dir, "30-long-values"));
            var before = new double[2];
            steps.add(() -> { before[0] = w.frame.stage.getWidth(); before[1] = w.frame.stage.getHeight(); press(w, KeyCode.F11); });
            steps.add(() -> { shot(w, dir, "31-maximized"); widths.add("maximized: " + w.frame.isMaximized() + " " + w.frame.stage.getWidth() + "x" + w.frame.stage.getHeight() + "  list " + w.list.getWidth() + " detail " + w.detail.node.getWidth()); press(w, KeyCode.F11); });
            steps.add(() -> widths.add("restored: " + !w.frame.isMaximized() + " same size " + (w.frame.stage.getWidth() == before[0] && w.frame.stage.getHeight() == before[1])));
            steps.add(() -> { widths.forEach(System.out::println); Platform.exit(); System.exit(0); });
            run(steps, 0);
            return;
        }
        var steps = new ArrayList<Runnable>();
        steps.add(() -> shot(w, dir, "01-open"));
        steps.add(() -> w.search.setText("git"));
        steps.add(() -> shot(w, dir, "02-search-git"));
        steps.add(() -> { press(w, KeyCode.F9); });
        steps.add(() -> shot(w, dir, "03-git-F9-held"));
        steps.add(() -> { release(w, KeyCode.F9); w.search.setText("f:work "); });
        steps.add(() -> shot(w, dir, "04-folder-work"));
        steps.add(() -> { w.search.setText("bank"); });
        steps.add(() -> shot(w, dir, "05-bank-reprompt"));
        steps.add(() -> w.search.setText("t:card"));
        steps.add(() -> shot(w, dir, "06-card"));
        steps.add(() -> w.search.setText("build"));
        steps.add(() -> shot(w, dir, "07-ssh-key"));
        steps.add(() -> w.search.setText("passport"));
        steps.add(() -> shot(w, dir, "08-identity"));
        steps.add(() -> w.search.setText("recovery"));
        steps.add(() -> shot(w, dir, "09-note"));
        steps.add(() -> { w.search.setText("mail"); press(w, KeyCode.F4); });
        steps.add(() -> shot(w, dir, "10-copied"));
        steps.add(() -> w.search.setText("zzzz"));
        steps.add(() -> shot(w, dir, "11-nothing"));
        steps.add(() -> { w.search.setText(""); press(w, KeyCode.DOWN); press(w, KeyCode.DOWN); });
        steps.add(() -> shot(w, dir, "12-arrows"));
        steps.add(() -> { Platform.exit(); System.exit(0); });
        run(steps, 0);
    }

    static void run(List<Runnable> steps, int i) {
        if (i >= steps.size()) return;
        var p = new PauseTransition(Duration.millis(450));
        p.setOnFinished(e -> Platform.runLater(() -> { steps.get(i).run(); run(steps, i + 1); }));
        p.play();
    }

    static void press(VaultWindow w, KeyCode k) { w.search.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", k, false, false, false, false)); }

    static void release(VaultWindow w, KeyCode k) { w.search.fireEvent(new KeyEvent(KeyEvent.KEY_RELEASED, "", "", k, false, false, false, false)); }

    static void shot(VaultWindow w, Path dir, String name) { save(w.frame.stage.getScene(), dir, name); }

    static void save(javafx.scene.Scene scene, Path dir, String name) {
        var img = scene.snapshot(null);
        var b = new BufferedImage((int) img.getWidth(), (int) img.getHeight(), BufferedImage.TYPE_INT_ARGB);
        var r = img.getPixelReader();
        for (var y = 0; y < b.getHeight(); y++) for (var x = 0; x < b.getWidth(); x++) b.setRGB(x, y, r.getArgb(x, y));
        try {
            Files.createDirectories(dir);
            ImageIO.write(b, "png", dir.resolve(name + ".png").toFile());
            System.out.println("saved " + name);
        } catch (Exception e) { System.out.println("cannot save " + name + ": " + e); }
    }
}
