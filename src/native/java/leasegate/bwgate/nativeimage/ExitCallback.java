package leasegate.bwgate.nativeimage;

import org.graalvm.nativeimage.c.function.*;

/// jr's `void(*)(void)`, called when the app exits through System.exit.
public interface ExitCallback extends CFunctionPointer {
    @InvokeCFunctionPointer
    void invoke();
}
