package cc.irori.hyinit.mixin;

import cc.irori.hyinit.HyinitLogger;
import cc.irori.hyinit.LoaderDiagnostics;
import cc.irori.hyinit.shared.DiagnosticsStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CrashBlame implements Thread.UncaughtExceptionHandler {

    private final Thread.UncaughtExceptionHandler delegate;

    private CrashBlame(Thread.UncaughtExceptionHandler delegate) {
        this.delegate = delegate;
    }

    public static synchronized void install() {
        Thread.UncaughtExceptionHandler current = Thread.getDefaultUncaughtExceptionHandler();
        if (!(current instanceof CrashBlame)) {
            Thread.setDefaultUncaughtExceptionHandler(new CrashBlame(current));
        }
    }

    @Override
    public void uncaughtException(Thread thread, Throwable error) {
        if (delegate != null) {
            delegate.uncaughtException(thread, error);
        } else {
            System.err.print("Exception in thread \"" + thread.getName() + "\" ");
            error.printStackTrace(System.err);
        }
        blame(error);
    }

    public static void blame(Throwable error) {
        String blame = describe(error);
        if (blame != null) {
            HyinitLogger.get().error(blame);
        }
    }

    static String describe(Throwable error) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = error; cause != null && seen.add(cause); cause = cause.getCause()) {
            for (StackTraceElement frame : cause.getStackTrace()) {
                Map<String, List<DiagnosticsStore.MethodRecord>> methods =
                        LoaderDiagnostics.WRITER.methodsOf(frame.getClassName());
                List<DiagnosticsStore.MethodRecord> overloads =
                        methods == null ? null : methods.get(frame.getMethodName());
                if (overloads == null) {
                    continue;
                }
                List<String> parts = new ArrayList<>();
                for (DiagnosticsStore.MethodRecord overload : overloads) {
                    if (!covers(overload, frame.getLineNumber())) {
                        continue;
                    }
                    for (DiagnosticsStore.MethodOrigin origin : overload.origins()) {
                        String part = origin.mixin() + " from " + origin.source();
                        if ((origin.config() == null || !origin.config().startsWith("_hyinit"))
                                && !parts.contains(part)) {
                            parts.add(part);
                        }
                    }
                }
                if (!parts.isEmpty()) {
                    return "This crash passed through " + frame.getClassName() + "." + frame.getMethodName()
                            + " changed by " + String.join(" and ", parts) + ".";
                }
            }
        }
        return null;
    }

    private static boolean covers(DiagnosticsStore.MethodRecord overload, int line) {
        return line <= 0
                || overload.firstLine() <= 0
                || overload.lastLine() <= 0
                || (overload.firstLine() <= line && line <= overload.lastLine());
    }
}
