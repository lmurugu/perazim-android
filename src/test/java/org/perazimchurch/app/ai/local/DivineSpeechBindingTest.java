package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Divine-speaker claims are supported only by a verse cited in their own sentence (2026-12-01).
 *
 * <p>Pure Java with stand-in verse wording for the speaker and the verse, so the test states the rule and does not
 * depend on KJV loading.
 */
public class DivineSpeechBindingTest {

    private static final Pattern QUOTED = Pattern.compile("[“\"]([^”\"]{1,400})[”\"]");
    private static final String GEN_1_3 = "And God said, Let there be light: and there was light.";
    private static final String GEN_1_4 = "And God saw the light, that it was good.";

    private static final class Cited {
        final String ref;
        final String verse;

        Cited(String ref, String verse) {
            this.ref = ref;
            this.verse = verse;
        }
    }

    /** Runs the sentence binding for the claim phrase in {@code text}, given the cited references. */
    private static List<String> attachedFor(String text, String claimPhrase, Cited... cited) {
        int claim = text.indexOf(claimPhrase);
        assertTrue("claim not found: " + claimPhrase, claim >= 0);
        List<Integer> starts = new ArrayList<>();
        List<String> verses = new ArrayList<>();
        for (Cited c : cited) {
            int at = text.indexOf(c.ref);
            assertTrue("reference not found: " + c.ref, at >= 0);
            starts.add(at);
            verses.add(c.verse);
        }
        return QuoteBinding.sentenceVerseTexts(text, QUOTED, claim, claim + claimPhrase.length(), starts, verses);
    }

    private static boolean supports(List<String> verses, String speakerAndVerb) {
        for (String verse : verses) {
            if (verse.toLowerCase(Locale.ROOT).contains(speakerAndVerb.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    // Rule: a claim is supported by the verse cited in its own sentence.
    @Test
    public void claimIsSupportedByTheVerseCitedInItsOwnSentence() {
        String text = "God said it was light (Genesis 1:3). Light is from God (Genesis 1:4).";
        List<String> attached = attachedFor(text, "God said",
                new Cited("Genesis 1:3", GEN_1_3), new Cited("Genesis 1:4", GEN_1_4));
        assertEquals(Collections.singletonList(GEN_1_3), attached);
        assertTrue(supports(attached, "God said"));
    }

    // Rule: a verse cited in another sentence does not support the claim, even when it contains the same words.
    @Test
    public void verseCitedInAnotherSentenceDoesNotSupportTheClaim() {
        String text = "God said the light was good (Genesis 1:4). The first light came at creation (Genesis 1:3).";
        List<String> attached = attachedFor(text, "God said",
                new Cited("Genesis 1:4", GEN_1_4), new Cited("Genesis 1:3", GEN_1_3));
        assertEquals(Collections.singletonList(GEN_1_4), attached);
        assertFalse("the claim must not be supported by a verse cited in a different sentence", supports(attached, "God said"));
        assertTrue("the answer-wide check would have accepted it", supports(Arrays.asList(GEN_1_3, GEN_1_4), "God said"));
    }

    // Rule: a claim whose sentence has no citation has nothing to be supported by.
    @Test
    public void claimWithoutACitationInItsOwnSentenceGetsNoSupport() {
        String text = "God said it was good. Light came first (Genesis 1:3).";
        assertTrue(attachedFor(text, "God said", new Cited("Genesis 1:3", GEN_1_3)).isEmpty());
    }

    // Rule: a claim and a quotation in one sentence, with the citation after the closing mark, bind together.
    @Test
    public void claimAndQuotationWithCitationInOneSentenceBind() {
        String text = "God said, “Let there be light.” (Genesis 1:3).";
        List<String> attached = attachedFor(text, "God said", new Cited("Genesis 1:3", GEN_1_3));
        assertEquals(Collections.singletonList(GEN_1_3), attached);
    }

    // Rule: a sentence boundary separates the claim from a citation that follows it.
    @Test
    public void citationInTheNextSentenceDoesNotSupportTheClaim() {
        String text = "God said it. Let there be light (Genesis 1:3).";
        assertTrue(attachedFor(text, "God said", new Cited("Genesis 1:3", GEN_1_3)).isEmpty());
    }
}
