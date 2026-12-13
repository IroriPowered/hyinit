package cc.irori.hyinit;

import java.util.logging.LogManager;
import java.util.logging.Logger;

public class HyinitLogManager extends LogManager {

    private static volatile LogManager delegate;

    @Override
    public void reset() {
        LogManager current = delegate;
        if (current == null) {
            super.reset();
            return;
        }
        current.reset();
    }

    @Override
    public Logger getLogger(String name) {
        LogManager current = delegate;
        if (current == null) {
            return super.getLogger(name);
        }
        return current.getLogger(name);
    }

    private static volatile Runnable finish;

    public static synchronized void enableDelegate(LogManager manager, Runnable finishLogging) {
        if (delegate != null) {
            throw new IllegalStateException("HytaleLogManager delegate is already set");
        }
        delegate = manager;
        finish = finishLogging;
    }

    public static void finishLogging() {
        Runnable current = finish;
        if (current != null) {
            current.run();
        }
    }
}
