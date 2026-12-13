package org.perazimchurch.app.ai.reference;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * Approved dictionary lookup for the shared Bible search. Returns entries whose headword matches exactly (case-insensitive)
 * from the approved reference sources only. It never invents an entry: an empty list means the bundled headword is absent.
 */
public final class ReferenceLookup {

    private ReferenceLookup() {}

    /** Dictionary entries for one headword from approved sources, or an empty list when none exist or the index is absent. */
    public static List<ReferenceHit> dictionaryHits(Context context, String headword, int limit) {
        List<ReferenceHit> none = new ArrayList<>();
        if (context == null || headword == null || headword.trim().isEmpty() || limit <= 0) return none;
        ReferenceApprovals approvals = ReferenceGuide.approvals(context);
        if (approvals.isEmpty()) return none;
        ReferenceIndex index = ReferenceIndex.open(context);
        if (index == null) return none;
        try {
            return index.dictionary(headword.trim(), approvals, limit);
        } finally {
            index.close();
        }
    }
}
