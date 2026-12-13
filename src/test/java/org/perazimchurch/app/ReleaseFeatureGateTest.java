package org.perazimchurch.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Guard against accidentally restoring unreviewed client-side services. */
public class ReleaseFeatureGateTest {
    @Test public void contentFeedSyncOnlyUsesTheSharedHttpsFeed() {
        // The only remote content source is the reviewed shared church feed.
        assertEquals(!BuildConfig.CONTENT_FEED_BASE_URL.isEmpty(), BuildConfig.REMOTE_SHEET_FEEDS_ENABLED);
        if (BuildConfig.REMOTE_SHEET_FEEDS_ENABLED) {
            assertTrue(BuildConfig.CONTENT_FEED_BASE_URL.startsWith("https://"));
        }
    }

    @Test public void remoteFeaturesStayDisabledAndQwenIsValidationOnly() {
        assertFalse(BuildConfig.ONLINE_AI_ENABLED);
        // On-phone Qwen is debug/validation-only: release must keep it off until gate L7 passes.
        if ("release".equals(BuildConfig.BUILD_TYPE)) {
            assertFalse(BuildConfig.OFFLINE_QWEN_ENABLED);
        }
    }
}
