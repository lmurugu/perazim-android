package org.perazimchurch.app.ai.guide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

/** Drift anchors must use the verified KJV bundle, without opening the encrypted app database. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class DriftEvidenceKjvRetrievalTest {
    @Test
    public void purgatoryAnchorsLoadFromTheBundledKjv() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        JSONObject entry = DriftEvidence.entry(context, "purgatory");

        List<JSONObject> passages = DriftEvidence.passagesFor(context, entry);

        assertEquals(DriftEvidence.MIN_PASSAGES, passages.size());
        assertEquals("Hebrews 10:14", passages.get(0).getString("location"));
        assertEquals("1 John 1:7", passages.get(1).getString("location"));
        assertTrue(passages.get(0).getString("text").length() > 20);
        assertTrue(passages.get(1).getString("text").length() > 20);
    }
}
