package leasegate.bwgate.nativeimage;

public final class ExitHookThread extends Thread {

    final ExitCallback callback;

    ExitHookThread(ExitCallback callback) { this.callback = callback; }

    @Override public void run() { callback.invoke(); }
}
