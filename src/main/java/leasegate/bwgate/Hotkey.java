package leasegate.bwgate;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import static java.lang.foreign.ValueLayout.*;

/// A key that works from any program (Windows' RegisterHotKey), here the one that opens the vault
/// window. A thread of its own registers it and waits in GetMessage, so it costs nothing until the
/// key is pressed. Written as in the settings: `Win+'`, `Ctrl+Alt+B`, `Win+Shift+F7`.
final class Hotkey {

    record Combo(int modifiers, int vk) {}

    static final int MOD_ALT = 1, MOD_CONTROL = 2, MOD_SHIFT = 4, MOD_WIN = 8, MOD_NOREPEAT = 0x4000, WM_HOTKEY = 0x0312;
    static final Map<String, Integer> KEYS = Map.ofEntries(Map.entry("'", 0xDE), Map.entry(";", 0xBA), Map.entry(",", 0xBC),
        Map.entry(".", 0xBE), Map.entry("/", 0xBF), Map.entry("`", 0xC0), Map.entry("[", 0xDB), Map.entry("]", 0xDD),
        Map.entry("\\", 0xDC), Map.entry("-", 0xBD), Map.entry("=", 0xBB), Map.entry("space", 0x20));
    static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    static Combo parse(String spec) {
        var mods = 0;
        var parts = spec.trim().split("\\+(?=.)");
        for (var i = 0; i < parts.length - 1; i++)
            mods |= switch (parts[i].trim().toLowerCase(Locale.ROOT)) {
                case "win" -> MOD_WIN;
                case "ctrl", "control" -> MOD_CONTROL;
                case "alt" -> MOD_ALT;
                case "shift" -> MOD_SHIFT;
                default -> throw new IllegalArgumentException("vault window key: unknown modifier " + parts[i] + " (Win, Ctrl, Alt, Shift)");
            };
        if (mods == 0 || mods == MOD_SHIFT) throw new IllegalArgumentException("vault window key: needs Win, Ctrl or Alt, like Win+'");
        var k = parts[parts.length - 1].trim();
        var low = k.toLowerCase(Locale.ROOT);
        if (KEYS.containsKey(low)) return new Combo(mods, KEYS.get(low));
        if (low.matches("f([1-9]|1[0-9]|2[0-4])")) return new Combo(mods, 0x6F + Integer.parseInt(low.substring(1)));
        if (k.length() == 1 && Character.isLetterOrDigit(k.charAt(0)) && k.charAt(0) < 128) return new Combo(mods, Character.toUpperCase(k.charAt(0)));
        throw new IllegalArgumentException("vault window key: unknown key " + k);
    }

    /// Calls `pressed` on its own thread each time the key goes down; `failed` once, with the reason,
    /// when the key cannot be had (another program holds it, or this is not Windows).
    static void listen(String spec, Runnable pressed, Consumer<String> failed) {
        if (!WINDOWS) { failed.accept("the vault window key works on Windows only for now"); return; }
        Combo c;
        try { c = parse(spec); } catch (IllegalArgumentException e) { failed.accept(e.getMessage()); return; }
        Thread.ofPlatform().name("bwgate-hotkey").daemon().start(() -> {
            try {
                var linker = Linker.nativeLinker();
                var user32 = SymbolLookup.libraryLookup("user32", Arena.global());
                MethodHandle register = linker.downcallHandle(user32.findOrThrow("RegisterHotKey"), FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT));
                MethodHandle getMessage = linker.downcallHandle(user32.findOrThrow("GetMessageW"), FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT));
                if ((int) register.invokeExact(MemorySegment.NULL, 1, c.modifiers() | MOD_NOREPEAT, c.vk()) == 0) {
                    failed.accept(spec + " is taken by another program: choose another key in Account and settings");
                    return;
                }
                try (var arena = Arena.ofConfined()) {
                    var msg = arena.allocate(48, 8);
                    while ((int) getMessage.invokeExact(msg, MemorySegment.NULL, 0, 0) > 0)
                        if (msg.get(JAVA_INT, 8) == WM_HOTKEY) pressed.run();
                }
            } catch (Throwable t) { failed.accept("the vault window key could not be set up: " + t.getMessage()); }
        });
    }

    private Hotkey() {}
}
