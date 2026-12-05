package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import org.json.JSONObject;

/** Verifies the one provenance-to-badge mapping and its transcript-safe serialized fields. */
public class ReplyProvenanceTest {
    @Test
    public void everyLayerHasOneCanonicalLabelAndNoneUsesTheOldBuiltInLabel() {
        Set<String> labels = new HashSet<>();
        for (ReplyProvenance.Layer layer : ReplyProvenance.Layer.values()) {
            ReplyProvenance provenance = ReplyProvenance.of(layer, "test-route",
                    Collections.<String>emptyList(), false, null, Collections.<String>emptyList());
            String label = ReplyProvenance.badgeText(provenance);
            assertNotNull(layer.id, label);
            assertFalse(layer.id, label.trim().isEmpty());
            assertFalse(layer.id, label.toLowerCase(java.util.Locale.ROOT).contains("built-in"));
            assertEquals("mapping is deterministic for layer " + layer.id, label,
                    ReplyProvenance.badgeText(provenance));
            labels.add(layer.id + "=" + label);
        }
        assertEquals(ReplyProvenance.Layer.values().length, labels.size());
    }

    @Test
    public void qwenAppearsOnlyWhenThisReplyWasGeneratedByQwen() {
        ReplyProvenance cacheHit = ReplyProvenance.modelAnswer("answer-cache",
                Collections.singletonList("John 21:15"), false, true,
                Collections.singletonList("verified-citations"));
        assertFalse(cacheHit.modelRan);
        assertFalse(ReplyProvenance.badgeText(cacheHit).contains("Qwen"));
        assertEquals("Checked answer · local cache", ReplyProvenance.badgeText(cacheHit));

        ReplyProvenance generated = ReplyProvenance.modelAnswer("qwen-answer",
                Collections.singletonList("John 21:15"), true, false,
                Arrays.asList("verified-citations", "self-check"));
        assertTrue(generated.modelRan);
        assertEquals("Model · Qwen, from approved sources", ReplyProvenance.badgeText(generated));
    }

    @Test
    public void serializesTheRouteSourcesModelStateAndChecksWithoutQuestionText() throws Exception {
        ReplyProvenance provenance = ReplyProvenance.of(ReplyProvenance.Layer.SCRIPTURE_KJV,
                "verse-search", Arrays.asList("Revelation 12:9", "KJV:Revelation 12:9"), false, null,
                Arrays.asList("kjv-lookup", "reference-verified"));
        JSONObject json = provenance.toJson();
        ReplyProvenance restored = ReplyProvenance.fromJson(json);
        assertEquals(provenance.layer, restored.layer);
        assertEquals(provenance.routeId, restored.routeId);
        assertEquals(provenance.sources, restored.sources);
        assertEquals(provenance.modelRan, restored.modelRan);
        assertEquals(provenance.checksPassed, restored.checksPassed);
        assertFalse(json.toString().contains("What Bible passage"));
    }

    @Test
    public void classifiesSoftSafetyMissingStrongsComposedAndBoundaryRoutes() {
        assertEquals(ReplyProvenance.Layer.SOFT_CHECK,
                ReplyProvenance.fromRoute("routed:soft-safety-check", "Please pause.", "I feel worn out").layer);
        assertEquals(ReplyProvenance.Layer.LEXICON,
                ReplyProvenance.fromRoute("routed:strongs-not-found", "I can't find H9999.", "What's H9999").layer);
        assertEquals(ReplyProvenance.Layer.MODEL_COMPOSED,
                ReplyProvenance.fromRoute("composed:routed:approved-prayer-support", "A checked answer.", "Help me pray").layer);
        assertEquals(ReplyProvenance.Layer.BOUNDARY,
                ReplyProvenance.fromRoute("routed:no-go:stocks", "I can't help with that.", "Stock price?").layer);
    }
}
