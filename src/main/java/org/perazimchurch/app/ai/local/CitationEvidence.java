package org.perazimchurch.app.ai.local;

import org.json.JSONArray;
import org.json.JSONObject;

/** Small citation gate shared by retrieval and grounded model generation. */
final class CitationEvidence {
    private CitationEvidence() {}

    static boolean hasEligible(JSONArray evidence) {
        if (evidence == null) return false;
        for (int i = 0; i < evidence.length(); i++) {
            JSONObject source = evidence.optJSONObject(i);
            if (source != null && (!source.has("citationEligible") || source.optBoolean("citationEligible", false))) {
                return true;
            }
        }
        return false;
    }
}
