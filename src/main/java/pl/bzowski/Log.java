package pl.bzowski;

import java.io.PrintStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Prosty zegarowy dziennik — bez SLF4J, z tagami poziomu.
 * Ustaw GP_DEBUG=1, aby widzieć komunikacje diagnostyczne.
 */
public final class Log {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final boolean DEBUG = "1".equals(System.getenv("GP_DEBUG"))
            || "true".equalsIgnoreCase(System.getenv("GP_DEBUG"));

    private Log() {
    }

    public static void inf(String msg) {
        out("INF", System.out, msg);
    }

    public static void warn(String msg) {
        out("WAR", System.err, msg);
    }

    public static void err(String msg) {
        out("ERR", System.err, msg);
    }

    public static void dbg(String msg) {
        if (DEBUG) {
            out("DBG", System.out, msg);
        }
    }

    private static void out(String tag, PrintStream stream, String msg) {
        stream.println(LocalDateTime.now().format(TS) + " [" + tag + "] " + msg);
    }

    /**
     * Sen z obsługą przerwania — przy SIGINT nie połyka znaczenia interupcji.
     */
    public static void sleepMs(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Główny wątek przerwany (Ctrl+C?)", e);
        }
    }
}
