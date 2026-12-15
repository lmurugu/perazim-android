package org.perazimchurch.app.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;
import org.perazimchurch.app.BuildConfig;

/** Offline Guest must carry no service endpoint and keep the real package ID. */
public class OfflineGuestEditionConfigTest {
    @Test
    public void packageIdIsUnchanged() {
        String id = BuildConfig.APPLICATION_ID;
        assertEquals("org.perazimchurch.app", id.replaceFirst("\\.validation$", ""));
    }

    @Test
    public void offlineGuestHasNoServiceEndpoint() {
        if (!BuildConfig.OFFLINE_GUEST_EDITION) return;
        assertEquals("", BuildConfig.API_BASE_URL);
        assertEquals("", BuildConfig.CONTENT_FEED_BASE_URL);
        assertFalse(BuildConfig.REMOTE_SHEET_FEEDS_ENABLED);
        assertFalse(BuildConfig.ONLINE_AI_ENABLED);
    }
}
