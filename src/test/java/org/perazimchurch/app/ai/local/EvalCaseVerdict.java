package org.perazimchurch.app.ai.local;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One completion verdict per evaluation case, taken once at the deadline. The row and the cleanup decision both use this
 * single snapshot, so the recorded status and the decision to stop the model child can never disagree. A callback that
 * arrives after the snapshot is ignored for this case.
 */
final class EvalCaseVerdict {
    private EvalCaseVerdict() { }

    static final class Verdict {
        final boolean timedOut;
        final String status;
        final String text;

        Verdict(boolean timedOut, String status, String text) {
            this.timedOut = timedOut;
            this.status = status;
            this.text = text;
        }
    }

    /**
     * Reads the completion latch exactly once. The callback fields are read only when that read says the case completed:
     * a CountDownLatch orders the callback's writes before its countDown, so a completed read sees them. A timed-out
     * verdict never carries text or status from a callback that arrived later.
     */
    static Verdict snapshot(CountDownLatch done, AtomicReference<String> callbackStatus,
                            AtomicReference<String> callbackText) {
        boolean completed = done.getCount() == 0L;
        if (!completed) return new Verdict(true, "timeout", "");
        return new Verdict(false, callbackStatus.get(), callbackText.get());
    }
}
