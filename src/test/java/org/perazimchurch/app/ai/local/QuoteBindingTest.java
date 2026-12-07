package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Citation binding (2026-12-01): a quotation is checked only against the verses cited in its own sentence.
 *
 * <p>Pure Java, no Bible data and no Robolectric. The verse texts are stand-ins, so these tests state the general rule
 * and do not depend on any particular draft or on KJV wording. Each test names the rule it expresses.
 */
public class QuoteBindingTest {

    private static final Pattern QUOTED = Pattern.compile("[“\"]([^”\"]{1,400})[”\"]");

    /** A cited reference, as it is written in the answer, and the stand-in text of that verse. */
    private static final class Cited {
        final String ref;
        final String verse;

        Cited(String ref, String verse) {
            this.ref = ref;
            this.verse = verse;
        }
    }

    private static final String MATTHEW = "Ask and receive, and it shall be given you";
    private static final String LUKE = "Ask, and it shall be given you";

    /** Runs the binding for the quotation that begins with {@code quoteOpening}, given the cited references. */
    private static List<String> attachedFor(String text, String quoteOpening, Cited... cited) {
        int open = text.indexOf(quoteOpening);
        assertTrue("quotation not found: " + quoteOpening, open >= 0);
        int quoteStart = -1;
        int quoteEnd = -1;
        Matcher m = QUOTED.matcher(text);
        while (m.find()) {
            if (m.start() == open) {
                quoteStart = m.start();
                quoteEnd = m.end();
            }
        }
        assertTrue("quotation match not found: " + quoteOpening, quoteStart >= 0);
        List<Integer> starts = new ArrayList<>();
        List<String> verses = new ArrayList<>();
        for (Cited c : cited) {
            int at = text.indexOf(c.ref);
            assertTrue("reference not found in text: " + c.ref, at >= 0);
            starts.add(at);
            verses.add(c.verse);
        }
        return QuoteBinding.attachedVerseTexts(text, QUOTED, quoteStart, quoteEnd, starts, verses);
    }

    /** True when some verse in the list contains the words, which is the test stand-in for an exact quotation. */
    private static boolean quoteFoundIn(List<String> verses, String words) {
        String wanted = words.toLowerCase(Locale.ROOT);
        for (String verse : verses) {
            if (verse.toLowerCase(Locale.ROOT).contains(wanted)) return true;
        }
        return false;
    }

    // Rule: a quotation is checked against the verse attached to its own sentence.
    @Test
    public void quotationIsCheckedOnlyAgainstTheVerseInItsOwnSentence() {
        String text = "Jesus said, “Ask and receive.” (Romans 3:24). He also says it (John 16:24).";
        List<String> attached = attachedFor(text, "“Ask",
                new Cited("Romans 3:24", "ROMANS STAND-IN"), new Cited("John 16:24", MATTHEW));
        assertEquals(Collections.singletonList("ROMANS STAND-IN"), attached);
    }

    // Rule: a verse cited elsewhere in the answer does not authorize a quotation attributed to a different verse.
    @Test
    public void verseCitedElsewhereDoesNotAuthorizeAQuotationAttributedToAnotherVerse() {
        String text = "Jesus said, “Ask and receive.” (Luke 11:9). "
                + "John records the same words (John 16:24).";
        List<String> attached = attachedFor(text, "“Ask",
                new Cited("Luke 11:9", LUKE), new Cited("John 16:24", MATTHEW));
        assertEquals(Collections.singletonList(LUKE), attached);
        assertFalse("the identical text cited in another sentence must not validate this quotation",
                quoteFoundIn(attached, "ask and receive"));
    }

    // Rule: a valid quotation may have several references in its own sentence; it is checked against all of them.
    @Test
    public void validQuotationWithSeveralReferencesInTheSameSentenceIsCheckedAgainstAllOfThem() {
        String text = "Jesus said, “Ask and receive.” (Romans 3:24) and (John 16:24).";
        List<String> attached = attachedFor(text, "“Ask",
                new Cited("Romans 3:24", "ROMANS STAND-IN"), new Cited("John 16:24", MATTHEW));
        assertEquals(Arrays.asList("ROMANS STAND-IN", MATTHEW), attached);
        assertTrue(quoteFoundIn(attached, "ask and receive"));
    }

    // Rule: identical verse text is not ambiguous for the sentence. The sentence's own reference decides.
    @Test
    public void duplicateVerseTextIsCheckedAgainstTheVerseTheSentenceCites() {
        String sameSentence = "Jesus said, “Ask and receive.” (Matthew 7:7). Luke gives it too (Luke 11:9).";
        List<String> ok = attachedFor(sameSentence, "“Ask",
                new Cited("Matthew 7:7", MATTHEW), new Cited("Luke 11:9", LUKE));
        assertEquals(Collections.singletonList(MATTHEW), ok);
        assertTrue("the sentence cites the verse that contains the words", quoteFoundIn(ok, "ask and receive"));

        String differentVerse = "Jesus said, “Ask and receive.” (Luke 11:9). Matthew gives it too (Matthew 7:7).";
        List<String> wrong = attachedFor(differentVerse, "“Ask",
                new Cited("Matthew 7:7", MATTHEW), new Cited("Luke 11:9", LUKE));
        assertEquals(Collections.singletonList(LUKE), wrong);
        assertFalse("identical text in another cited verse must not validate the quotation",
                quoteFoundIn(wrong, "ask and receive"));
    }

    // Rule: a citation block written after the sentence's end punctuation belongs to that sentence.
    @Test
    public void citationBlockAfterSentenceEndPunctuationBelongsToThatSentence() {
        String beforePeriod = "Jesus said, “Ask and receive.” [Bible@KJV: Matthew 7:7]. Grace is free [Bible@KJV: Romans 3:24].";
        assertEquals(Collections.singletonList(MATTHEW), attachedFor(beforePeriod, "“Ask",
                new Cited("Matthew 7:7", MATTHEW), new Cited("Romans 3:24", "ROMANS STAND-IN")));

        String afterPeriod = "Jesus said, \u201cAsk and receive.\u201d Grace is free. [Bible@KJV: Matthew 7:7] Paul wrote more.";
        assertTrue("a citation after a later sentence does not bind to an earlier sentence-final quotation",
                attachedFor(afterPeriod, "“Ask", new Cited("Matthew 7:7", MATTHEW)).isEmpty());
    }

    // Rule (a): a citation written directly after a sentence-final quoted period binds to that quotation.
    @Test
    public void citationImmediatelyAfterASentenceFinalQuotationBindsToIt() {
        String bracket = "Jesus said, “Ask and receive.” [Bible@KJV: Matthew 7:7] Grace is free.";
        assertEquals(Collections.singletonList(MATTHEW), attachedFor(bracket, "“Ask",
                new Cited("Matthew 7:7", MATTHEW)));
        String parenthesised = "Jesus said, “Ask and receive.” (Matthew 7:7). Grace is free.";
        assertEquals(Collections.singletonList(MATTHEW), attachedFor(parenthesised, "“Ask",
                new Cited("Matthew 7:7", MATTHEW)));
        String semicolon = "Jesus said, “Ask and receive.” (Matthew 7:7); (Luke 11:9).";
        assertEquals(Arrays.asList(MATTHEW, LUKE), attachedFor(semicolon, "“Ask",
                new Cited("Matthew 7:7", MATTHEW), new Cited("Luke 11:9", LUKE)));
    }

    // Rule (b): a citation after a subsequent sentence does not bind to the quotation before it.
    @Test
    public void citationAfterASubsequentSentenceDoesNotBindToTheQuotation() {
        String text = "Jesus said, “Ask and receive.” Grace is free. [Bible@KJV: Matthew 7:7]";
        assertTrue(attachedFor(text, "“Ask", new Cited("Matthew 7:7", MATTHEW)).isEmpty());
    }

    // Distinguish: punctuation inside a quotation that is not final does not end the sentence, so a citation at the
    // end of that sentence still binds.
    @Test
    public void internalPunctuationInsideAQuotationDoesNotEndTheSentence() {
        String parenthesised = "Jesus said, “Peace. Be still” (Mark 4:39) and calm.";
        assertEquals(Collections.singletonList("Peace. Be still"),
                attachedFor(parenthesised, "“Peace", new Cited("Mark 4:39", "Peace. Be still")));
        String bracketAtEnd = "Jesus said, “Peace. Be still” is one line. [Bible@KJV: Mark 4:39]";
        assertEquals(Collections.singletonList("Peace. Be still"),
                attachedFor(bracketAtEnd, "“Peace", new Cited("Mark 4:39", "Peace. Be still")));
    }

    // Known, deliberate limit: a sentence-final quotation followed by ordinary words does not take a citation that
    // comes after those words. This is a false reject, chosen so that an unrelated citation cannot authorise the quote.
    @Test
    public void citationAfterWordsFollowingASentenceFinalQuotationIsNotAttached() {
        String text = "Paul writes, “Grace is a gift.” This is taught in Ephesians 2:8.";
        assertTrue(attachedFor(text, "“Grace", new Cited("Ephesians 2:8", "EPHESIANS STAND-IN")).isEmpty());
    }

    // Rule: a parenthesised reference that starts the next sentence is not attached to the quotation before it.
    @Test
    public void referenceInTheNextSentenceIsNotAttachedToTheQuotation() {
        String text = "Jesus said, “Ask and receive.” Grace is free. (Matthew 7:7).";
        assertTrue(attachedFor(text, "“Ask", new Cited("Matthew 7:7", MATTHEW)).isEmpty());
    }

    // Rule: punctuation inside quoted Scripture does not split the sentence.
    @Test
    public void punctuationInsideAQuotationDoesNotSplitTheSentence() {
        String text = "Jesus said, “Peace, be still. Be quiet.” (Mark 4:39). Done.";
        assertEquals(Collections.singletonList("Peace, be still. Be quiet."),
                attachedFor(text, "“Peace", new Cited("Mark 4:39", "Peace, be still. Be quiet.")));
    }

    // Rule: a sentence with a quotation and no cited verse has nothing to check the quotation against.
    @Test
    public void quotationInASentenceWithoutAReferenceGetsNoAttachment() {
        String text = "The verse says “Ask and receive.” It is famous. (Matthew 7:7).";
        assertTrue(attachedFor(text, "“Ask", new Cited("Matthew 7:7", MATTHEW)).isEmpty());
    }

    // Rule: a line break ends the sentence, so a reference on the next line does not attach.
    @Test
    public void lineBreakEndsTheSentence() {
        String text = "Jesus said “Ask and receive.”\n(Matthew 7:7) is the verse.";
        assertTrue(attachedFor(text, "“Ask", new Cited("Matthew 7:7", MATTHEW)).isEmpty());
    }

    // Rule: each quotation is bound to its own sentence, even when several quotations appear in one answer.
    @Test
    public void eachQuotationIsBoundToItsOwnSentence() {
        String text = "Jesus said “Ask and receive.” (Matthew 7:7). Paul wrote “Grace is free.” (Romans 3:24).";
        List<String> attached = attachedFor(text, "“Grace",
                new Cited("Matthew 7:7", MATTHEW), new Cited("Romans 3:24", "ROMANS STAND-IN"));
        assertEquals(Collections.singletonList("ROMANS STAND-IN"), attached);
    }

    // Rule: a reference written in prose and one written as a citation block in the same sentence both attach.
    @Test
    public void proseReferenceAndCitationBlockInOneSentenceBothAttach() {
        String text = "Jesus said “Ask and receive.” [Bible@KJV: Matthew 7:7] (John 16:24).";
        assertEquals(Arrays.asList(MATTHEW, "JOHN STAND-IN"), attachedFor(text, "“Ask",
                new Cited("Matthew 7:7", MATTHEW), new Cited("John 16:24", "JOHN STAND-IN")));
    }

    // Rule: without any cited verse, nothing is attached.
    @Test
    public void noCitedVerseMeansNoAttachment() {
        String text = "Jesus said “Ask and receive.”";
        assertTrue(QuoteBinding.attachedVerseTexts(text, QUOTED, text.indexOf("“"), text.length(),
                Collections.<Integer>emptyList(), Collections.<String>emptyList()).isEmpty());
    }
}
