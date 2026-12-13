package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Model timeout on a Bible question shows the retrieved KJV passages verbatim (validation prototype, 2 Dec). Any other error gets
 * no passage reply. The no-source reply is the approved short wording.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TimeoutFallbackTest {

    private static JSONArray evidence() throws Exception {
        JSONArray a = new JSONArray();
        a.put(new JSONObject().put("sourceId", "Bible").put("location", "John 3:16")
                .put("text", "For God so loved the world, that he gave his only begotten Son."));
        a.put(new JSONObject().put("sourceId", "Other").put("location", "note").put("text", "not scripture"));
        a.put(new JSONObject().put("sourceId", "Bible").put("location", "1 John 4:8")
                .put("text", "He that loveth not knoweth not God; for God is love."));
        return a;
    }

    @Test
    public void timeoutShowsRetrievedKjvPassagesWithLocations() throws Exception {
        String reply = OnDeviceAi.modelTimeoutTopicFallback(new IOException("The local model timed out. Try a shorter question."),
                evidence());
        assertTrue(reply, reply.startsWith("The model did not finish in time."));
        assertTrue(reply, reply.contains("John 3:16"));
        assertTrue(reply, reply.contains("1 John 4:8"));
        assertTrue(reply, !reply.contains("not scripture"));
    }

    @Test
    public void otherErrorsGetNoPassageReply() throws Exception {
        assertNull(OnDeviceAi.modelTimeoutTopicFallback(new IOException("The local model stopped (code 1)."), evidence()));
        assertNull(OnDeviceAi.modelTimeoutTopicFallback(new IOException("The local model timed out. Try a shorter question."),
                new JSONArray()));
    }

    @Test
    public void noSourceReplyIsTheApprovedShortWording() {
        assertEquals("I couldn't find a reliable source for that.", OnDeviceAi.NO_SOURCE_MESSAGE);
    }
}
