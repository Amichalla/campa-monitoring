package in.gov.campa.monitoring.logging;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Remembers which exceptions were already logged (and the method where they first surfaced)
 * so that the same failure is written with a stack trace only once while it bubbles up through
 * the service and controller layers.
 */
public final class LoggedExceptions {

    private static final Map<Throwable, String> ORIGINS = Collections.synchronizedMap(new WeakHashMap<>());

    private LoggedExceptions() {
    }

    /** Records the origin method if this exception has not been seen yet. Returns true the first time. */
    public static boolean markFirst(Throwable t, String method) {
        synchronized (ORIGINS) {
            if (ORIGINS.containsKey(t)) return false;
            ORIGINS.put(t, method);
            return true;
        }
    }

    public static boolean isLogged(Throwable t) {
        return ORIGINS.containsKey(t);
    }

    /** Method ("Class.method") where the exception first surfaced, or null if unknown. */
    public static String originOf(Throwable t) {
        return ORIGINS.get(t);
    }
}
