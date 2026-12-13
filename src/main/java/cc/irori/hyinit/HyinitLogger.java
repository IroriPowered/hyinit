package cc.irori.hyinit;

import cc.irori.hyinit.shared.DiagnosticsStore;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.spongepowered.asm.logging.Level;
import org.spongepowered.asm.logging.LoggerAdapterAbstract;
import org.spongepowered.asm.logging.LoggerAdapterConsole;

public final class HyinitLogger extends LoggerAdapterAbstract {

    private static final String LOGGER_NAME = "Hyinit";
    private static final HyinitLogger INSTANCE = new HyinitLogger();
    private static final LoggerAdapterConsole CONSOLE = new LoggerAdapterConsole(LOGGER_NAME);

    private static List<LogRecord> startupLines = new ArrayList<>();

    private static volatile Logger hytaleLogger;

    private HyinitLogger() {
        super(LOGGER_NAME);
    }

    public static void warnProblem(String message, String source, Throwable cause) {
        if (cause == null) {
            INSTANCE.warn(message);
        } else {
            INSTANCE.warn(message, cause);
        }
        LoaderDiagnostics.WRITER.addProblem(DiagnosticsStore.WARN, message, source, cause);
    }

    public static void errorProblem(String message, String source, Throwable cause) {
        if (cause == null) {
            INSTANCE.error(message);
        } else {
            INSTANCE.error(message, cause);
        }
        LoaderDiagnostics.WRITER.addProblem(DiagnosticsStore.ERROR, message, source, cause);
    }

    @Override
    public String getType() {
        return LOGGER_NAME;
    }

    @Override
    public void catching(Level level, Throwable t) {
        log(Level.WARN, "Catching {}: {}", t.getClass().getName(), t.getMessage(), t);
    }

    @Override
    public void log(Level level, String message, Object... params) {
        Logger logger = hytaleLogger;
        if (logger == null) {
            FormattedMessage formatted = new FormattedMessage(message, params);
            remember(level, formatted.getMessage(), formatted.getThrowable());
            CONSOLE.log(level, message, params);
            return;
        }
        java.util.logging.Level javaLevel = toJavaLevel(level);
        if (logger.isLoggable(javaLevel)) {
            FormattedMessage formatted = new FormattedMessage(message, params);
            logger.log(record(javaLevel, formatted.getMessage(), formatted.getThrowable()));
        }
    }

    @Override
    public void log(Level level, String message, Throwable t) {
        Logger logger = hytaleLogger;
        if (logger == null) {
            remember(level, message, t);
            CONSOLE.log(level, message, t);
            return;
        }
        java.util.logging.Level javaLevel = toJavaLevel(level);
        if (logger.isLoggable(javaLevel)) {
            logger.log(record(javaLevel, message, t));
        }
    }

    @Override
    public <T extends Throwable> T throwing(T t) {
        log(Level.WARN, "Throwing " + t.getClass().getName(), t);
        return t;
    }

    private static java.util.logging.Level toJavaLevel(Level level) {
        return switch (level) {
            case TRACE -> java.util.logging.Level.FINEST;
            case DEBUG -> java.util.logging.Level.FINE;
            case INFO -> java.util.logging.Level.INFO;
            case WARN -> java.util.logging.Level.WARNING;
            case ERROR, FATAL -> java.util.logging.Level.SEVERE;
        };
    }

    private static LogRecord record(java.util.logging.Level level, String message, Throwable t) {
        LogRecord line = new LogRecord(level, message);
        line.setLoggerName(LOGGER_NAME);
        line.setThrown(t);
        return line;
    }

    public static HyinitLogger get() {
        return INSTANCE;
    }

    private static synchronized void remember(Level level, String message, Throwable t) {
        if (startupLines != null) {
            startupLines.add(record(toJavaLevel(level), message, t));
        }
    }

    public static synchronized List<LogRecord> drainStartupLines() {
        List<LogRecord> lines = startupLines == null ? List.of() : startupLines;
        startupLines = null;
        return lines;
    }

    public static void useHytaleLogging(Logger logger) {
        hytaleLogger = logger;
    }
}
