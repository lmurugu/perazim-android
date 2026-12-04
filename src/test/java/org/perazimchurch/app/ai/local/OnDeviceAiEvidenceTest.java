package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class OnDeviceAiEvidenceTest {
    @Test
    public void contextOnlyEvidenceCannotBeUsedToBuildCitationGrammar() throws Exception {
        JSONArray evidence = new JSONArray().put(new JSONObject()
                .put("sourceId", "Bible")
                .put("version", "KJV")
                .put("location", "John 11:36")
                .put("citationEligible", false));
        assertFalse(CitationEvidence.hasEligible(evidence));
    }

    @Test
    public void approvedCitationEvidenceIsAvailableToGroundModelOutput() throws Exception {
        JSONArray evidence = new JSONArray().put(new JSONObject()
                .put("sourceId", "Bible")
                .put("version", "KJV")
                .put("location", "John 11:36")
                .put("citationEligible", true));
        assertTrue(CitationEvidence.hasEligible(evidence));
        assertTrue(CitationEvidence.hasEligible(new JSONArray()
                .put(new JSONObject().put("sourceId", "Bible").put("location", "John 11:36"))));
    }
}
