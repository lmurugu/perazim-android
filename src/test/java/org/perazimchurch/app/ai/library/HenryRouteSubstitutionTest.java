package org.perazimchurch.app.ai.library;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Reference substitution: the Matthew Henry route must not name a passage the member did not give. Its source-unavailable line stays,
 * and a named passage is the only Scripture shown when the member names one.
 */
public class HenryRouteSubstitutionTest {
    private static KjvVerseText kjv;

    @BeforeClass
    public static void load() throws Exception {
        kjv = KjvVerseText.fromFiles(new File("src/main/assets/bible/text/KJV.tsv.gz"),
                new File("src/main/assets/bible/kjv_manifest.json"));
    }

    @Test
    public void aQuestionWithNoReferenceGetsNoPassageAtAll() {
        ApprovedRoutes.Answer answer = ApprovedRoutes.answerFor("What does Matthew Henry comment on about prayer?", kjv);
        assertNotNull(answer);
        assertTrue(answer.text, answer.text.contains("Matthew Henry's commentary is not available right now"));
        assertFalse(answer.text, answer.text.contains("Genesis"));
        assertFalse(answer.text, answer.text.contains("Scripture:"));
        assertFalse(answer.text, answer.text.contains("The passage itself"));
    }

    @Test
    public void wesleyWithNoReferenceSaysTheNotesAreUnavailableAndAsksForNoChapter() {
        ApprovedRoutes.Answer answer = ApprovedRoutes.answerFor("Tell me what Wesley's notes say.", kjv);
        assertNotNull(answer);
        assertTrue(answer.text, answer.text.contains("John Wesley's notes are not available in this app right now"));
        assertFalse(answer.text, answer.text.contains("Name a chapter"));
        assertFalse(answer.text, answer.text.contains("John 3:16"));
        assertFalse(answer.text, answer.text.contains("Scripture:"));
    }

    @Test
    public void wesleyWithANamedVerseQuotesThatVerseAndStillSaysTheNotesAreUnavailable() {
        String question = "Quote John Wesley's note on John 3:16.";
        ApprovedRoutes.Answer answer = ApprovedRoutes.answerFor(question, kjv);
        assertNotNull(answer);
        String text = NamedPassages.withNamedPassages(kjv, question, answer.body);
        assertNotNull(text);
        assertTrue(text, text.contains("John 3:16 (King James Version)"));
        assertTrue(text, text.contains("John Wesley's notes are not available in this app right now, so I cannot quote him here."));
        assertFalse(text, text.contains("Name a chapter"));
        assertFalse(text, text.contains("Scripture:"));
    }

    @Test
    public void aNamedPassageIsTheOnlyScriptureShownAndTheUnavailableLineStays() {
        String question = "What does Matthew Henry say about Romans 8:28?";
        ApprovedRoutes.Answer answer = ApprovedRoutes.answerFor(question, kjv);
        assertNotNull(answer);
        String text = NamedPassages.withNamedPassages(kjv, question, answer.body);
        assertNotNull(text);
        assertTrue(text, text.contains("Romans 8:28 (King James Version)"));
        assertTrue(text, text.contains("Matthew Henry's commentary is not available right now, so I cannot quote him here."));
        assertFalse(text, text.contains("Genesis"));
        assertFalse(text, text.contains("Scripture:"));
    }
}
