package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import org.junit.Test;

/** Plain JVM regression coverage for the per-case timing fields written by the evaluation harness. */
public class EvalCaseTimingTest {

    @Test
    public void timestampsUseUtcMillisecondPrecision() {
        assertEquals("2026-12-01T21:00:00.123Z",
                EvalCaseTiming.isoMillis(Instant.parse("2026-12-01T21:00:00.123456Z")));
    }

    @Test
    public void elapsedTimeIsWholeMilliseconds() {
        assertEquals(1500L, EvalCaseTiming.elapsedMillis(0L, 1_500_000_000L));
        assertEquals(0L, EvalCaseTiming.elapsedMillis(10L, 10L));
    }

    @Test
    public void pidOfAStartedProcessIsPositive() throws Exception {
        Process process = new ProcessBuilder("sh", "-c", "exit 0").start();
        process.waitFor();
        assertTrue("the pid of a started process is positive", EvalCaseTiming.pidOf(process) > 0L);
    }

    @Test
    public void pidIsRecordedOnlyForACaseThatStartedAModelProcess() {
        assertEquals(Long.valueOf(4242L), EvalCaseTiming.pidOrNull(4242L));
        assertNull(EvalCaseTiming.pidOrNull(-1L));
    }
}
