package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.perazimchurch.app.ai.library.KjvVerseText;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;

/** Scripture top-up uses the verified KJV bundle, not the optional encrypted Room text database. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class OfflineKnowledgeStoreKjvFallbackTest {
    @Test
    public void nonDoctrineBibleQuestionCanRetrieveWithoutRoomOrInstalledPackage() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();

        JSONArray evidence = OfflineKnowledgeStore.retrieve(context, Collections.emptyMap(),
                org.perazimchurch.app.BuildConfig.VERSION_NAME, System.currentTimeMillis(),
                "A friend asked about holy spirit force. Give a careful comparison only where our sources support it, and cite Scripture separately.");

        assertTrue("bundled KJV should provide evidence without Room", evidence.length() > 0);
        JSONObject first = evidence.getJSONObject(0);
        assertEquals("Bible", first.getString("sourceId"));
        assertEquals("KJV", first.getString("version"));
        assertTrue(first.getString("location").matches(".+ \\d+:\\d+"));
    }

    @Test
    public void draftTopicIndexCanOnlyReturnExactVerifiedKjvText() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String question = "What does the Bible say about salvation by works?";
        JSONArray evidence = OfflineKnowledgeStore.retrieve(context, Collections.emptyMap(),
                org.perazimchurch.app.BuildConfig.VERSION_NAME, System.currentTimeMillis(), question);
        KjvVerseText kjv = KjvVerseText.load(context);

        boolean foundEphesians8 = false;
        boolean foundEphesians9 = false;
        boolean foundEphesians10 = false;
        for (int i = 0; i < evidence.length(); i++) {
            JSONObject item = evidence.getJSONObject(i);
            String location = item.getString("location");
            if ("Ephesians 2:8".equals(location)) foundEphesians8 = true;
            if ("Ephesians 2:9".equals(location)) foundEphesians9 = true;
            if ("Ephesians 2:10".equals(location)) foundEphesians10 = true;
            ScriptureReferenceNormalizer.Result normalized = ScriptureReferenceNormalizer.normalize(location);
            assertTrue(normalized != null && normalized.confident);
            String[] ref = normalized.normalized.split("[ :]");
            assertEquals(kjv.verse(kjv.bookNumber(ref[0]), Integer.parseInt(ref[1]), Integer.parseInt(ref[2])),
                    item.getString("text"));
            assertEquals("Bible", item.getString("sourceId"));
        }

        assertTrue("the relevant KJV passage should be retrieved from its draft topic index", foundEphesians8);
        assertTrue(foundEphesians9);
        assertTrue(foundEphesians10);
        assertFalse(evidence.toString().contains("Library draft"));
        assertFalse(evidence.toString().contains("fruit of salvation, not its price"));
    }
}
