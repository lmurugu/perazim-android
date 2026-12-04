package org.perazimchurch.app.ai.local;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * Harness-only launcher for the llama.cpp child used by the evaluation pipeline. A launch and a cancel share one lock:
 * a child is published inside the same critical section that checks the cancel flag, so cancel either stops a published
 * child or refuses a launch that comes after it. A child that survives its bounded kill poisons the run, so no later case
 * can start. Nothing here runs in production code.
 */
final class EvalLlamaChildren {
    private static final Object LOCK = new Object();
    private static Process published;   // guarded by LOCK: the one child cancel is allowed to stop
    private static boolean cancelled;   // guarded by LOCK: set by cancelAndKill, cleared by reset
    private static int starts;          // guarded by LOCK: every process actually started
    private static volatile boolean poisoned;  // sticky for the run: a child survived its bounded kill

    private EvalLlamaChildren() { }

    /** Clears the cancel flag before a new case. Call only when no launch is in flight. Never clears poisoning. */
    static void reset() {
        synchronized (LOCK) {
            cancelled = false;
            published = null;
        }
    }

    /** Starts the child and publishes it inside the lock. Refuses, without starting anything, once cancel has run. */
    static Process launch(ProcessBuilder builder) throws IOException {
        synchronized (LOCK) {
            if (cancelled) throw new IOException("llama launch refused: the case was cancelled");
            Process p = builder.start();
            starts++;
            published = p;
            return p;
        }
    }

    /** Called when the child exits on its own, so it is no longer the published child. */
    static void release(Process p) {
        synchronized (LOCK) {
            if (published == p) published = null;
        }
    }

    /**
     * Sets the cancel flag and takes the published child under the lock, then kills it and waits up to {@code waitMillis}.
     * Returns false when the child is still alive after the bound; the run is then poisoned and must abort.
     */
    static boolean cancelAndKill(long waitMillis) throws InterruptedException {
        Process p;
        synchronized (LOCK) {
            cancelled = true;
            p = published;
            published = null;
        }
        if (p == null) return true;
        return killAndAwait(p, waitMillis);
    }

    /** Destroys one child forcibly and waits up to {@code waitMillis}. A child still alive after the bound poisons the run. */
    static boolean killAndAwait(Process p, long waitMillis) throws InterruptedException {
        p.destroyForcibly();
        boolean exited = p.waitFor(waitMillis, TimeUnit.MILLISECONDS);
        if (!exited) poisoned = true;
        return exited;
    }

    /** True once a child has survived its bounded kill. The harness checks this before every case and aborts the run. */
    static boolean isPoisoned() {
        return poisoned;
    }

    /** Number of processes actually started through {@link #launch}. */
    static int startCount() {
        synchronized (LOCK) {
            return starts;
        }
    }
}
