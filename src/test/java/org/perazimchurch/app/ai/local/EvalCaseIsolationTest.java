package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.perazimchurch.app.ai.guide.GuideRuntime;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Regression coverage for evaluation-case isolation: a timed-out case must not poison the cases that follow it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class EvalCaseIsolationTest {
    private static final String QUESTION = "Explain Romans 8:28 in its immediate context. What is stated directly, and what is inference?";
    private static final String BUSY_MESSAGE = "An on-phone AI operation is already running.";

    @Test
    public void timedOutCaseReleasesThePipelineBeforeTheNextCaseStarts() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        GuideRuntime.forget(c);
        CountDownLatch stuckEntered = new CountDownLatch(1);
        CountDownLatch modelStopped = new CountDownLatch(1);
        OnDeviceAi.ModelRunner previous = OnDeviceAi.testRunner;
        OnDeviceAi.testRunner = (prompt, grammar, limit) -> {
            stuckEntered.countDown();
            // Stands in for a model process that runs past its case budget until the harness stops it.
            awaitQuietly(modelStopped);
            throw new IOException("model process stopped");
        };
        AtomicReference<String> timedOutOutcome = new AtomicReference<>();
        try {
            OnDeviceAi.ask(c, QUESTION, Collections.emptyList(), recordInto(timedOutOutcome));
            assertTrue("the first question should reach the model", stuckEntered.await(20, TimeUnit.SECONDS));
            assertTrue("the stuck generation owns the pipeline", OnDeviceAi.isBusy());

            EvalCaseIsolation.abandon(modelStopped::countDown, 15_000);
            assertFalse("abandoning the timed-out case must free the pipeline", OnDeviceAi.isBusy());
            assertNotNull("the timed-out case reports an error", timedOutOutcome.get());
            assertTrue("the timed-out case must not report an answer", timedOutOutcome.get().startsWith("error:"));

            // The next case must start a fresh model call instead of being rejected by the busy guard.
            CountDownLatch nextEntered = new CountDownLatch(1);
            OnDeviceAi.testRunner = (prompt, grammar, limit) -> {
                nextEntered.countDown();
                return "unverified draft";
            };
            AtomicReference<String> nextOutcome = new AtomicReference<>();
            OnDeviceAi.ask(c, QUESTION, Collections.emptyList(), recordInto(nextOutcome));
            assertTrue("the next case should reach the model", nextEntered.await(20, TimeUnit.SECONDS));
            assertTrue("the next case should finish", EvalCaseIsolation.awaitIdle(15_000));
            assertNotNull("the next case reports an outcome", nextOutcome.get());
            assertFalse("the next case must not be rejected as busy", nextOutcome.get().contains(BUSY_MESSAGE));
        } finally {
            modelStopped.countDown();
            OnDeviceAi.testRunner = previous;
            GuideRuntime.forget(c);
        }
    }

    @Test
    public void stuckPipelineAbortsTheRunInsteadOfRecordingFalseBusyAnswers() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        GuideRuntime.forget(c);
        CountDownLatch stuckEntered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        OnDeviceAi.ModelRunner previous = OnDeviceAi.testRunner;
        OnDeviceAi.testRunner = (prompt, grammar, limit) -> {
            stuckEntered.countDown();
            awaitQuietly(release);
            throw new IOException("released");
        };
        try {
            OnDeviceAi.ask(c, QUESTION, Collections.emptyList(), recordInto(new AtomicReference<>()));
            assertTrue("the question should reach the model", stuckEntered.await(20, TimeUnit.SECONDS));
            try {
                EvalCaseIsolation.abandon(() -> { }, 500);
                fail("a generation that never stops must abort the run");
            } catch (IllegalStateException expected) {
                assertTrue("the run is aborted while the slot is still held", OnDeviceAi.isBusy());
            }
        } finally {
            release.countDown();
            EvalCaseIsolation.awaitIdle(15_000);
            OnDeviceAi.testRunner = previous;
            GuideRuntime.forget(c);
        }
    }

    /** Waits up to 30 seconds for the latch; the model seam may only throw IOException. */
    private static void awaitQuietly(CountDownLatch latch) throws IOException {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while waiting for the model stub", e);
        }
    }

    private static OnDeviceAi.Callback recordInto(AtomicReference<String> outcome) {
        return new OnDeviceAi.Callback() {
            @Override public void onSuccess(String answer) { outcome.set("answer:" + answer); }
            @Override public void onError(String error) { outcome.set("error:" + error); }
        };
    }
}
