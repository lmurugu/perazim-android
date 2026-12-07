package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Verifies Strong's questions use the packaged approved lexicon in the actual pre-model route. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PreModelLexiconTest {

    @Test
    public void greekStrongsAnswerIncludesDistinctLicensedLexiconEvidence() {
        Context context = ApplicationProvider.getApplicationContext();
        PreModel.Decision decision = PreModel.lexiconDecision(context, "What does G26 mean?");

        assertNotNull(decision);
        assertEquals("routed:strongs-lexicon", decision.status);
        assertTrue(decision.answer, decision.answer.contains("Strong's Exhaustive Concordance"));
        assertTrue(decision.answer, decision.answer.contains("Additional lexicon evidence (not Scripture)"));
        assertTrue(decision.answer, decision.answer.contains("Word: G26"));
        assertTrue(decision.answer, decision.answer.contains("STEPBible.org"));
        assertTrue(decision.answer, decision.answer.contains("CC BY 4.0"));
        assertTrue(decision.answer, decision.answer.contains("Scripture determines doctrine"));
    }

    @Test
    public void typedGreekWordStudyUsesTheApprovedLexiconEntry() {
        Context context = ApplicationProvider.getApplicationContext();
        String question = "What does the Greek term logos mean in John 1:1?";

        assertTrue(PreModel.isLexiconWordStudyQuestion(question));
        PreModel.Decision decision = PreModel.decide(context, question);
        assertNotNull(decision);
        assertEquals("routed:lexicon-reference", decision.status);
        assertTrue(decision.answer, decision.answer.contains("λόγος"));
        assertTrue(decision.answer, decision.answer.contains("Source:"));
    }

    @Test
    public void englishGlossQuestionFindsGreekLemmaAndKjvExamples() {
        Context context = ApplicationProvider.getApplicationContext();
        PreModel.Decision decision = PreModel.decide(context, "What is the Greek meaning of faith?");

        assertNotNull(decision);
        assertEquals("routed:lexicon-reference", decision.status);
        assertTrue(decision.answer, decision.answer.contains("G4102 "));
        assertFalse("source-internal trailing language suffix must not be shown as part of Strong's", decision.answer.contains("G4102G"));
        assertTrue(decision.answer, decision.answer.contains("pistis"));
        assertTrue(decision.answer, decision.answer.contains("faith"));
        assertTrue(decision.answer, decision.answer.contains("KJV examples:"));
        assertTrue(decision.answer, decision.answer.contains("Hebrews 11:1")
                || decision.answer.contains("Romans 1:17") || decision.answer.contains("Matthew 8:10")
                || decision.answer.contains("Ephesians 4:5"));
    }

    @Test
    public void inflectedGreekTransliterationResolvesToItsLemma() {
        Context context = ApplicationProvider.getApplicationContext();
        PreModel.Decision decision = PreModel.decide(context,
                "In Greek, what does the form pistin mean in relation to pistis?");

        assertNotNull(decision);
        assertEquals("routed:lexicon-reference", decision.status);
        assertTrue(decision.answer, decision.answer.contains("G4102 "));
        assertFalse("source-internal trailing language suffix must not be shown as part of Strong's", decision.answer.contains("G4102G"));
        assertTrue(decision.answer, decision.answer.contains("pistis"));
    }
}
