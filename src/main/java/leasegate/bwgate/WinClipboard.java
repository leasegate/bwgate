package leasegate.bwgate;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;

import static java.lang.foreign.ValueLayout.*;

/// The Windows clipboard through user32, for what JavaFX cannot put there: next to the text, the
/// formats Windows reads to keep a copy out of the clipboard history (Win+V) and the cloud
/// clipboard (`ExcludeClipboardContentFromMonitorProcessing`, and `CanIncludeInClipboardHistory` /
/// `CanUploadToCloudClipboard` as a DWORD 0). `put` returns the clipboard's sequence number, which
/// `clearIf` compares so that only our own copy is cleared, never something copied since.
final class WinClipboard {

    static final int CF_UNICODETEXT = 13, GMEM_MOVEABLE = 2;
    static MethodHandle open, close, empty, set, register, sequence, active, alloc, lock, unlock;

    static synchronized void bind() {
        if (open != null) return;
        var l = Linker.nativeLinker();
        var user32 = SymbolLookup.libraryLookup("user32", Arena.global());
        var kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
        open = l.downcallHandle(user32.findOrThrow("OpenClipboard"), FunctionDescriptor.of(JAVA_INT, ADDRESS));
        close = l.downcallHandle(user32.findOrThrow("CloseClipboard"), FunctionDescriptor.of(JAVA_INT));
        empty = l.downcallHandle(user32.findOrThrow("EmptyClipboard"), FunctionDescriptor.of(JAVA_INT));
        set = l.downcallHandle(user32.findOrThrow("SetClipboardData"), FunctionDescriptor.of(ADDRESS, JAVA_INT, ADDRESS));
        register = l.downcallHandle(user32.findOrThrow("RegisterClipboardFormatW"), FunctionDescriptor.of(JAVA_INT, ADDRESS));
        sequence = l.downcallHandle(user32.findOrThrow("GetClipboardSequenceNumber"), FunctionDescriptor.of(JAVA_INT));
        active = l.downcallHandle(user32.findOrThrow("GetActiveWindow"), FunctionDescriptor.of(ADDRESS));
        alloc = l.downcallHandle(kernel32.findOrThrow("GlobalAlloc"), FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_LONG));
        lock = l.downcallHandle(kernel32.findOrThrow("GlobalLock"), FunctionDescriptor.of(ADDRESS, ADDRESS));
        unlock = l.downcallHandle(kernel32.findOrThrow("GlobalUnlock"), FunctionDescriptor.of(JAVA_INT, ADDRESS));
    }

    /// Call on the FX thread (the active window owns the clipboard while it is set).
    static int put(String text) throws Throwable {
        bind();
        var owner = (MemorySegment) active.invokeExact();
        if (!openRetrying(owner)) throw new IllegalStateException("the clipboard is held by another program");
        try (var arena = Arena.ofConfined()) {
            if ((int) empty.invokeExact() == 0) throw new IllegalStateException("cannot empty the clipboard");
            var utf16 = arena.allocateFrom(text, java.nio.charset.StandardCharsets.UTF_16LE);
            give(CF_UNICODETEXT, utf16, text.length() * 2L + 2);
            var zero = arena.allocate(JAVA_INT);
            give((int) register.invokeExact(arena.allocateFrom("ExcludeClipboardContentFromMonitorProcessing", java.nio.charset.StandardCharsets.UTF_16LE)), zero, 4);
            give((int) register.invokeExact(arena.allocateFrom("CanIncludeInClipboardHistory", java.nio.charset.StandardCharsets.UTF_16LE)), zero, 4);
            give((int) register.invokeExact(arena.allocateFrom("CanUploadToCloudClipboard", java.nio.charset.StandardCharsets.UTF_16LE)), zero, 4);
        } finally { var ignored = (int) close.invokeExact(); }
        return (int) sequence.invokeExact();
    }

    /// Empties the clipboard if nothing has been copied since `seq`.
    static void clearIf(int seq) throws Throwable {
        bind();
        if ((int) sequence.invokeExact() != seq || !openRetrying(MemorySegment.NULL)) return;
        try { var ignored = (int) empty.invokeExact(); }
        finally { var ignored = (int) close.invokeExact(); }
    }

    /// Copies `bytes` bytes of `data` into a movable global block and hands it to the clipboard,
    /// which then owns it (it must not be freed here).
    static void give(int format, MemorySegment data, long bytes) throws Throwable {
        var h = (MemorySegment) alloc.invokeExact(GMEM_MOVEABLE, bytes);
        if (h.equals(MemorySegment.NULL)) throw new IllegalStateException("out of memory for the clipboard");
        var p = ((MemorySegment) lock.invokeExact(h)).reinterpret(bytes);
        p.copyFrom(data.asSlice(0, Math.min(bytes, data.byteSize())));
        if (data.byteSize() < bytes) p.asSlice(data.byteSize()).fill((byte) 0);
        var ignored = (int) unlock.invokeExact(h);
        if (((MemorySegment) set.invokeExact(format, h)).equals(MemorySegment.NULL)) throw new IllegalStateException("the clipboard refused format " + format);
    }

    static boolean openRetrying(MemorySegment owner) throws Throwable {
        for (var i = 0; i < 10; i++) {
            if ((int) open.invokeExact(owner) != 0) return true;
            Thread.sleep(20);
        }
        return false;
    }

    private WinClipboard() {}
}
