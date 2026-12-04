package org.perazimchurch.app.ai.local;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.TimeUnit;

/** Harness-only timing helpers for evaluation rows. They never touch the production pipeline. */
final class EvalCaseTiming {
    private EvalCaseTiming() { }

    /** ISO-8601 UTC timestamp with millisecond precision, for example 2026-12-01T21:00:00.123Z. */
    static String isoMillis(Instant instant) {
        return instant.truncatedTo(ChronoUnit.MILLIS).toString();
    }

    /** Elapsed wall time between two System.nanoTime readings, in whole milliseconds. */
    static long elapsedMillis(long startNanos, long endNanos) {
        return TimeUnit.NANOSECONDS.toMillis(endNanos - startNanos);
    }

    /**
     * OS pid of a started process, or -1 when the runtime does not expose one. Reflection keeps this compiling against the
     * Android test API surface, which lacks Process.pid().
     */
    static long pidOf(Process process) {
        try {
            return (Long) Process.class.getMethod("pid").invoke(process);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1L;
        }
    }

    /** The llama child pid for a case, or null when the case started no model process (recorded as -1). */
    static Long pidOrNull(long pid) {
        return pid < 0 ? null : pid;
    }
}
