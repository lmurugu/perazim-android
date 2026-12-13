package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

/**
 * Plain JUnit boundary regression for the per-case verdict: the row status and the cleanup decision must agree, and the
 * timeout path must run exactly when the row says timeout. No Robolectric runtime is needed.
 */
public class EvalCaseVerdictTest {

    /**
     * A latch that counts its reads and runs an injected callback either just before a chosen read or just after it.
     * This models a completion arriving at the verdict boundary.
     */
    private static final class InjectingLatch extends CountDownLatch {
        private int beforeRead = -1;
        private int afterRead = -1;
        private Runnable injected = () -> { };
        private int reads;

        InjectingLatch(int count) {
            super(count);
        }

        void arm(int beforeRead, int afterRead, Runnable injected) {
            this.beforeRead = beforeRead;
            this.afterRead = afterRead;
            this.injected = injected;
        }

        @Override
        public long getCount() {
            reads++;
            if (reads == beforeRead) injected.run();
            long value = super.getCount();
            if (reads == afterRead) injected.run();
            return value;
        }

        int reads() {
            return reads;
        }
    }

    /** The callback as the harness wires it: status and text are written before countDown. */
    private static void completeWith(CountDownLatch done, AtomicReference<String> status, AtomicReference<String> text,
                                     String callbackStatus, String callbackText) {
        status.set(callbackStatus);
        text.set(callbackText);
        done.countDown();
    }

    private static void assertRowAndCleanupAgree(EvalCaseVerdict.Verdict verdict) {
        assertEquals("the timeout path runs exactly when the row says timeout",
                verdict.timedOut, "timeout".equals(verdict.status));
    }

    @Test
    public void completionBetweenTheOldTwoReadsCannotSplitTheVerdict() {
        // Old code read the latch for the row and again for cleanup; a callback between those reads split them.
        AtomicReference<String> status = new AtomicReference<>("error");
        AtomicReference<String> text = new AtomicReference<>("");
        InjectingLatch done = new InjectingLatch(1);
        done.arm(-1, 1, () -> completeWith(done, status, text, "answer", "late answer that must not be recorded"));

        EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(done, status, text);

        assertEquals("the verdict reads the latch exactly once", 1, done.reads());
        assertTrue("the first read saw no completion, so the case timed out", verdict.timedOut);
        assertEquals("timeout", verdict.status);
        assertEquals("", verdict.text);
        assertRowAndCleanupAgree(verdict);
    }

    @Test
    public void completionExactlyAtTheDeadlineIsAnAnswerAndSkipsCleanup() {
        AtomicReference<String> status = new AtomicReference<>("error");
        AtomicReference<String> text = new AtomicReference<>("");
        CountDownLatch done = new CountDownLatch(1);
        completeWith(done, status, text, "answer", "answered at the deadline");

        EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(done, status, text);

        assertFalse("a completed case does not run the timeout path", verdict.timedOut);
        assertEquals("answer", verdict.status);
        assertEquals("answered at the deadline", verdict.text);
        assertRowAndCleanupAgree(verdict);
    }

    @Test
    public void completionJustAfterTheDeadlineIsATimeoutAndIgnoresTheLateCallback() {
        AtomicReference<String> status = new AtomicReference<>("error");
        AtomicReference<String> text = new AtomicReference<>("");
        CountDownLatch done = new CountDownLatch(1);

        EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(done, status, text);
        completeWith(done, status, text, "answer", "arrived after the verdict");

        assertTrue("the verdict was taken before the callback", verdict.timedOut);
        assertEquals("timeout", verdict.status);
        assertEquals("", verdict.text);
        assertRowAndCleanupAgree(verdict);
    }

    @Test
    public void everyCallbackPositionKeepsRowAndCleanupInAgreement() {
        // Inject the completion before the single read, after it, or never. No position may split the verdict.
        int[][] positions = { {-1, -1}, {1, -1}, {-1, 1} };
        for (int[] position : positions) {
            AtomicReference<String> status = new AtomicReference<>("error");
            AtomicReference<String> text = new AtomicReference<>("");
            InjectingLatch done = new InjectingLatch(1);
            done.arm(position[0], position[1], () -> completeWith(done, status, text, "route-or-error", "late reply"));

            EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(done, status, text);

            assertRowAndCleanupAgree(verdict);
            if (verdict.timedOut) {
                assertEquals("", verdict.text);
            } else {
                assertEquals("late reply", verdict.text);
            }
        }
    }
}
