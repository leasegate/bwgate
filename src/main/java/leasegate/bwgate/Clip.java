package leasegate.bwgate;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;

/// A value from the vault window on the clipboard for a while, as Bitwarden does it: on Windows kept
/// out of the clipboard history and the cloud clipboard (WinClipboard), and cleared after `SECONDS`
/// unless something else has been copied since. FX thread only.
final class Clip {

    static final int SECONDS = 30;

    static void put(String value) {
        if (Hotkey.WINDOWS) {
            try {
                var seq = WinClipboard.put(value);
                later(() -> { try { WinClipboard.clearIf(seq); } catch (Throwable ignored) {} });
                return;
            } catch (Throwable t) { throw new IllegalStateException(t.getMessage(), t); }
        }
        var c = new ClipboardContent();
        c.putString(value);
        Clipboard.getSystemClipboard().setContent(c);
        later(() -> Platform.runLater(() -> {
            var cb = Clipboard.getSystemClipboard();
            if (value.equals(cb.getString())) cb.clear();
        }));
    }

    static void later(Runnable r) { CompletableFuture.delayedExecutor(SECONDS, TimeUnit.SECONDS).execute(r); }

    private Clip() {}
}
