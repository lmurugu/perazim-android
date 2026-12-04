package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

/**
 * Plain JUnit regression for the harness launch and cancel lock, using real child processes rather than callbacks.
 * It needs no Robolectric runtime. Pid liveness is checked through /proc, so it runs only on Linux.
 */
public class EvalLlamaChildrenRaceTest {
    private static final long BOUND_MILLIS = 5_000L;
    private static final int RACE_ITERATIONS = 200;

    @Before
    public void linuxOnly() {
        Assume.assumeTrue("pid liveness uses /proc", new File("/proc/self").exists());
    }

    private static boolean pidAlive(long pid) {
        return new File("/proc/" + pid).exists();
    }

    @Test
    public void cancelStopsThePublishedChildAndItsPidIsGone() throws Exception {
        EvalLlamaChildren.reset();
        Process child = EvalLlamaChildren.launch(new ProcessBuilder("sleep", "60"));
        long pid = EvalCaseTiming.pidOf(child);
        assertTrue("the real child has a pid", pid > 0L);
        assertTrue("the child is alive before cancel", pidAlive(pid));

        assertTrue("cancel reports no live child", EvalLlamaChildren.cancelAndKill(BOUND_MILLIS));
        assertTrue("the child exited", child.waitFor(BOUND_MILLIS, TimeUnit.MILLISECONDS));
        assertFalse("the child pid is gone after cancel", pidAlive(pid));
        assertFalse("a child that exited within its bound does not poison the run", EvalLlamaChildren.isPoisoned());
    }

    @Test
    public void launchAfterCancelIsRefusedAndStartsNothing() throws Exception {
        EvalLlamaChildren.reset();
        assertTrue(EvalLlamaChildren.cancelAndKill(BOUND_MILLIS));
        int before = EvalLlamaChildren.startCount();
        try {
            EvalLlamaChildren.launch(new ProcessBuilder("sleep", "60"));
            fail("a launch after cancel must be refused");
        } catch (IOException expected) {
            // refused, as required
        }
        assertEquals("no process was started after cancel", before, EvalLlamaChildren.startCount());
    }

    @Test
    public void raceOfLaunchAndCancelNeverLeavesALiveChild() throws Exception {
        int successfulLaunches = 0;
        int startsBefore = EvalLlamaChildren.startCount();
        for (int i = 0; i < RACE_ITERATIONS; i++) {
            EvalLlamaChildren.reset();
            AtomicReference<Process> launched = new AtomicReference<>();
            AtomicReference<Throwable> unexpected = new AtomicReference<>();
            AtomicBoolean cancelReportedDead = new AtomicBoolean();
            CountDownLatch go = new CountDownLatch(1);

            Thread launcher = new Thread(() -> {
                try {
                    go.await();
                    launched.set(EvalLlamaChildren.launch(new ProcessBuilder("sleep", "30")));
                } catch (IOException e) {
                    // Only the refusal that follows cancel is expected; any other start failure is a real error.
                    if (!String.valueOf(e.getMessage()).startsWith("llama launch refused")) unexpected.compareAndSet(null, e);
                } catch (Throwable t) {
                    unexpected.compareAndSet(null, t);
                }
            }, "race-launch");
            Thread canceller = new Thread(() -> {
                try {
                    go.await();
                    cancelReportedDead.set(EvalLlamaChildren.cancelAndKill(BOUND_MILLIS));
                } catch (Throwable t) {
                    unexpected.compareAndSet(null, t);
                }
            }, "race-cancel");

            launcher.start();
            canceller.start();
            go.countDown();
            launcher.join(BOUND_MILLIS * 2);
            canceller.join(BOUND_MILLIS * 2);

            assertEquals("iteration " + i + ": no unexpected error", null, unexpected.get());
            assertTrue("iteration " + i + ": cancel left no live child", cancelReportedDead.get());
            Process child = launched.get();
            if (child != null) {
                successfulLaunches++;
                long pid = EvalCaseTiming.pidOf(child);
                assertTrue("iteration " + i + ": launched child exited after cancel",
                        child.waitFor(BOUND_MILLIS, TimeUnit.MILLISECONDS));
                assertFalse("iteration " + i + ": launched child pid is gone", pidAlive(pid));
            }
        }
        assertEquals("every started process was one of the successful launches",
                startsBefore + successfulLaunches, EvalLlamaChildren.startCount());
        // Show the split so a vacuous run (every launch refused, or none) cannot pass unnoticed.
        System.out.println("race: iterations=" + RACE_ITERATIONS + " launched=" + successfulLaunches
                + " refused=" + (RACE_ITERATIONS - successfulLaunches));
        assertTrue("the race must start at least one real child to exercise the kill path",
                successfulLaunches > 0);
    }
}
