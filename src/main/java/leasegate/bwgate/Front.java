package leasegate.bwgate;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;

import static java.lang.foreign.ValueLayout.*;

/// Brings the vault window in front when its key is pressed. Windows refuses the foreground to a
/// window that pops up by itself (rightly: the gate's own approval windows rely on it), but here the
/// human has just asked for this window. So its thread first joins the foreground thread's input
/// for a moment, the way launchers do it; if Windows still refuses, SwitchToThisWindow, which is
/// what Alt+Tab uses. JavaFX cannot be asked whether it worked (it reports focus Windows did not
/// give), so `isFront` asks Windows. FX thread only; off Windows both are no-ops that say yes.
final class Front {

    static MethodHandle find, foreground, threadOf, currentThread, attach, setForeground, toTop, switchTo;

    static synchronized void bind() {
        if (find != null) return;
        var l = Linker.nativeLinker();
        var user32 = SymbolLookup.libraryLookup("user32", Arena.global());
        var kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
        find = l.downcallHandle(user32.findOrThrow("FindWindowW"), FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        foreground = l.downcallHandle(user32.findOrThrow("GetForegroundWindow"), FunctionDescriptor.of(ADDRESS));
        threadOf = l.downcallHandle(user32.findOrThrow("GetWindowThreadProcessId"), FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        currentThread = l.downcallHandle(kernel32.findOrThrow("GetCurrentThreadId"), FunctionDescriptor.of(JAVA_INT));
        attach = l.downcallHandle(user32.findOrThrow("AttachThreadInput"), FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
        setForeground = l.downcallHandle(user32.findOrThrow("SetForegroundWindow"), FunctionDescriptor.of(JAVA_INT, ADDRESS));
        toTop = l.downcallHandle(user32.findOrThrow("BringWindowToTop"), FunctionDescriptor.of(JAVA_INT, ADDRESS));
        switchTo = l.downcallHandle(user32.findOrThrow("SwitchToThisWindow"), FunctionDescriptor.ofVoid(ADDRESS, JAVA_INT));
    }

    /// The window with this exact title, made the foreground window. False when it could not be.
    static boolean bring(String title) {
        if (!Hotkey.WINDOWS) return true;
        try (var arena = Arena.ofConfined()) {
            bind();
            var h = window(arena, title);
            if (h.equals(MemorySegment.NULL)) return false;
            var fg = (MemorySegment) foreground.invokeExact();
            if (fg.address() == h.address()) return true;
            var me = (int) currentThread.invokeExact();
            var them = fg.equals(MemorySegment.NULL) ? 0 : (int) threadOf.invokeExact(fg, MemorySegment.NULL);
            var joined = them != 0 && them != me && (int) attach.invokeExact(me, them, 1) != 0;
            try {
                var ignored = (int) toTop.invokeExact(h);
                ignored = (int) setForeground.invokeExact(h);
            } finally { if (joined) { var ignored = (int) attach.invokeExact(me, them, 0); } }
            if (((MemorySegment) foreground.invokeExact()).address() == h.address()) return true;
            switchTo.invokeExact(h, 1);
            return ((MemorySegment) foreground.invokeExact()).address() == h.address();
        } catch (Throwable t) { return false; }
    }

    /// Whether the window with this title is the one the keyboard types into right now.
    static boolean isFront(String title) {
        if (!Hotkey.WINDOWS) return true;
        try (var arena = Arena.ofConfined()) {
            bind();
            var h = window(arena, title);
            return !h.equals(MemorySegment.NULL) && ((MemorySegment) foreground.invokeExact()).address() == h.address();
        } catch (Throwable t) { return false; }
    }

    static MemorySegment window(Arena arena, String title) throws Throwable {
        return (MemorySegment) find.invokeExact(MemorySegment.NULL, arena.allocateFrom(title, StandardCharsets.UTF_16LE));
    }

    private Front() {}
}
