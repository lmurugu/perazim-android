package org.perazimchurch.app.ai.local;

import java.util.concurrent.TimeUnit;
import org.robolectric.shadows.ShadowLooper;

/**
 * Keeps one evaluation case from contaminating the next. A case that exceeds its budget must cancel its generation and
 * release the single on-device slot before the next case is sent. Otherwise every later ask is rejected as "busy" and
 * recorded as if the pipeline had answered it.
 */
final class EvalCaseIsolation {
    private EvalCaseIsolation() { }

    /**
     * Waits until the on-device pipeline is idle, running posted callbacks on the main looper while it waits.
     * Returns false when the slot is still held at the deadline.
     */
    static boolean awaitIdle(long timeoutMillis) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        while (OnDeviceAi.isBusy()) {
            if (System.nanoTime() >= deadline) return false;
            ShadowLooper.idleMainLooper();
            Thread.sleep(20);
        }
        ShadowLooper.idleMainLooper();
        return true;
    }

    /**
     * Stops a case that ran past its budget: kills its model process, cancels the generation, and proves the slot is free.
     * Throws when the slot is still held, so the run stops instead of writing rows that look like real answers.
     */
    static void abandon(Runnable killModelProcess, long timeoutMillis) throws InterruptedException {
        killModelProcess.run();
        OnDeviceAi.cancel();
        if (!awaitIdle(timeoutMillis)) {
            throw new IllegalStateException(
                    "on-device pipeline is still busy after the case was cancelled; aborting the run");
        }
    }
}
