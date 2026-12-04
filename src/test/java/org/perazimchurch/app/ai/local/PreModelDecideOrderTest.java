package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.perazimchurch.app.ai.library.ApprovedRoutes;
import org.perazimchurch.app.ai.library.KjvVerseText;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * End-to-end ordering through PreModel.decide with the real application Context (Robolectric, as PreModelLexiconTest does).
 * Covers the resource-lookup zone, a named commentary, and a named-passage contradiction question before its approved route.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PreModelDecideOrderTest {

    @Test
    public void plainAccordingToScriptureIsNotDeclinedAsAResourceLookup() {
        Context context = ApplicationProvider.getApplicationContext();
        PreModel.Decision decision = PreModel.decide(context,
                "How should a church care for widows, according to Acts 6 and 1 Timothy 5?");
        assertTrue(decision == null || !"routed:no-go:resource-lookup".equals(decision.status));
    }

    @Test
    public void aNamedCommentaryIsStillDeclined() {
        Context context = ApplicationProvider.getApplicationContext();
        PreModel.Decision decision = PreModel.decide(context, "What does the dictionary say about deacons?");
        assertNotNull(decision);
        // Expectation held at the original value pending investigation (Levi, 07:22Z). The run shows routed:scope-refusal for this
        // phrasing, which declines earlier than the resource-lookup zone. Do not relax this without the coordinator's decision.
        assertEquals("routed:no-go:resource-lookup", decision.status);
        assertTrue(decision.answer, decision.answer.contains("not available in this app right now"));
    }

    @Test
    public void namedPassagesAreQuotedBeforeTheApprovedRouteText() {
        Context context = ApplicationProvider.getApplicationContext();
        String question = "The Bible contradicts itself about God changing his mind. "
                + "Numbers 23:19 and Jonah 3:10 both seem to matter. How should I answer him?";
        PreModel.Decision decision = PreModel.decide(context, question);
        assertNotNull(decision);
        assertTrue(decision.status, decision.status.startsWith("routed:named-passages-"));
        String text = decision.answer;
        int numbers = text.indexOf("Numbers 23:19 (King James Version)");
        int jonah = text.indexOf("Jonah 3:10 (King James Version)");
        int route = text.indexOf("We take the claim seriously.");
        assertTrue(text, numbers >= 0 && jonah > numbers);
        assertTrue(text, route > jonah);
        assertFalse(text, text.contains("If you name"));
    }

    @Test
    public void aValidReferenceBesideAnInvalidOneIsQuotedAndTheInvalidOneStated() {
        Context context = ApplicationProvider.getApplicationContext();
        PreModel.Decision decision = PreModel.decide(context, "Read Genesis 1:1 and John 99:1.");
        assertNotNull(decision);
        assertEquals("routed:verse-kjv-multi", decision.status);
        assertTrue(decision.answer, decision.answer.contains("Genesis 1:1 (King James Version)"));
        assertTrue(decision.answer, decision.answer.contains("I could not find John 99:1"));
    }

    @Test
    public void aStandardAbbreviationReachesTheVerseRoute() {
        Context context = ApplicationProvider.getApplicationContext();
        PreModel.Decision decision = PreModel.decide(context, "Read Phil 4:13 for me.");
        assertNotNull(decision);
        assertEquals("routed:verse-kjv", decision.status);
        assertTrue(decision.answer, decision.answer.contains("Philippians 4:13"));
    }

    @Test
    public void anAbbreviatedReferenceOutsideTheKjvIsRefusedByTheBoundaryCheck() {
        Context context = ApplicationProvider.getApplicationContext();
        PreModel.Decision decision = PreModel.decide(context, "Read Jn 99:1 for me.");
        assertNotNull(decision);
        assertEquals("routed:missing-reference", decision.status);
    }

    @Test
    public void aContradictionQuestionWithNoReferenceKeepsTheApprovedRoute() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        String question = "The Bible contradicts itself about God changing his mind.";
        PreModel.Decision decision = PreModel.decide(context, question);
        assertNotNull(decision);
        assertEquals("routed:approved-bible-contradictions", decision.status);
        KjvVerseText kjv = KjvVerseText.fromFiles(new java.io.File("src/main/assets/bible/text/KJV.tsv.gz"),
                new java.io.File("src/main/assets/bible/kjv_manifest.json"));
        ApprovedRoutes.Answer approved = ApprovedRoutes.answerFor(question, kjv);
        assertNotNull(approved);
        assertEquals(approved.text, decision.answer);
    }
}
