package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/**
 * GroundedAnswer matches straight and curly apostrophes as the same mark (2026-12-01). KJV evidence uses U+2019.
 */
public class GroundedAnswerApostropheTest {

    private static JSONArray evidence(String text, String location) throws Exception {
        JSONArray a = new JSONArray();
        JSONObject e = new JSONObject();
        e.put("sourceId", "test");
        e.put("title", "KJV");
        e.put("location", location);
        e.put("text", text);
        a.put(e);
        return a;
    }

    // Rule: a framing quotation with a straight apostrophe is kept when the curly-apostrophe evidence supports it.
    @Test
    public void straightApostropheQuotationIsAcceptedAgainstCurlyEvidence() throws Exception {
        JSONArray ev = evidence("Pharaoh’s heart was hardened, as the LORD had said.", "Exodus 9:12");
        assertTrue(GroundedAnswer.accepts("The text says “Pharaoh's heart was hardened” (Exodus 9:12).",
                "What happened to Pharaoh?", ev));
    }

    // Rule: a curly-apostrophe quotation is kept when straight-apostrophe evidence supports it.
    @Test
    public void curlyApostropheQuotationIsAcceptedAgainstStraightEvidence() throws Exception {
        JSONArray ev = evidence("God doesn't change.", "Malachi 3:6");
        assertTrue(GroundedAnswer.accepts("The text says “God doesn’t change” (Malachi 3:6).",
                "Does God change?", ev));
    }

    // Rule: the apostrophe change does not loosen the check: a different word is still rejected.
    @Test
    public void apostropheTolerantQuotationStillRejectsADifferentWord() throws Exception {
        JSONArray ev = evidence("Pharaoh’s heart was hardened, as the LORD had said.", "Exodus 9:12");
        assertFalse(GroundedAnswer.accepts("The text says “Pharaoh's heart was softened” (Exodus 9:12).",
                "What happened to Pharaoh?", ev));
    }
}
