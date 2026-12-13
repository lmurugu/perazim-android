package org.perazimchurch.app.ai.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Explicit references are quoted from the KJV before a generic approved route answers. The route never replaces a resolved
 * reference, a naming request is dropped once the passages are given, and a question with no reference keeps the route as it was.
 */
public class NamedPassagesTest {
    private static KjvVerseText kjv;

    @BeforeClass
    public static void load() throws Exception {
        kjv = KjvVerseText.fromFiles(new File("src/main/assets/bible/text/KJV.tsv.gz"),
                new File("src/main/assets/bible/kjv_manifest.json"));
    }

    private static String route(String question) {
        ApprovedRoutes.Answer answer = ApprovedRoutes.answerFor(question, kjv);
        assertNotNull("approved route expected for: " + question, answer);
        return answer.text;
    }

    private static String named(String question) {
        // The route body only: when a named passage resolves, the route's fixed Scripture quotes are not added.
        ApprovedRoutes.Answer answer = ApprovedRoutes.answerFor(question, kjv);
        assertNotNull("approved route expected for: " + question, answer);
        return NamedPassages.withNamedPassages(kjv, question, answer.body);
    }

    @Test
    public void contradictionWithTwoNamedReferencesQuotesBothAndDropsTheNamingRequest() {
        String q = "My friend says the Bible contradicts itself about God changing his mind. "
                + "Numbers 23:19 and Jonah 3:10 both seem to matter. How should I answer him?";
        String text = named(q);
        assertNotNull(text);
        assertTrue(text, text.contains("Numbers 23:19 (King James Version): “God is not a man"));
        assertTrue(text, text.contains("Jonah 3:10 (King James Version): “And God saw their works"));
        assertFalse(text, text.contains("If you name"));
        assertFalse(text, text.toLowerCase().contains("name two passages"));
        // Only the naming-request sentence is removed; the rest of the approved route text is unchanged.
        String sentence = " If you name two passages, we will examine that specific example together, in its context.";
        String expectedRouteTail = ApprovedRoutes.answerFor(q, kjv).body.replace(sentence, "");
        assertFalse("fixed Scripture quotes must not be added when a named passage resolves", text.contains("Scripture:"));
        assertTrue("route text changed beyond the naming sentence", text.endsWith(expectedRouteTail));
        assertTrue("route wording kept", text.contains("The method is: identify the exact passages"));
    }

    @Test
    public void howToQuestionWithOneReferenceQuotesThatReference() {
        String q = "The Bible contradicts itself about grace. How should I answer, using Romans 3:23?";
        String text = named(q);
        assertNotNull(text);
        assertTrue(text, text.contains("Romans 3:23 (King James Version): “"));
        assertFalse(text, text.toLowerCase().contains("you name"));
    }

    @Test
    public void comparisonWithTwoReferencesQuotesBoth() {
        String q = "The Bible contradicts itself: compare Genesis 1:1 with John 1:1.";
        String text = named(q);
        assertNotNull(text);
        assertTrue(text, text.contains("Genesis 1:1 (King James Version)"));
        assertTrue(text, text.contains("John 1:1 (King James Version)"));
    }

    @Test
    public void standardAbbreviationsResolveInsideANamedComparison() {
        String q = "The Bible contradicts itself: compare Gen 1:1 with Jn 1:1.";
        String text = named(q);
        assertNotNull(text);
        assertTrue(text, text.contains("Genesis 1:1 (King James Version)"));
        assertTrue(text, text.contains("John 1:1 (King James Version)"));
    }

    @Test
    public void rangeReferenceQuotesEveryVerseInTheRange() {
        String text = named("The Bible contradicts itself: John 3:16-17.");
        assertNotNull(text);
        assertTrue(text, text.contains("John 3:16-17 (King James Version): “"));
        assertTrue(text, text.contains("God so loved the world"));
        assertTrue(text, text.contains("For God sent not his Son"));
    }

    @Test
    public void faithRouteWithOneReferenceQuotesThatReference() {
        String q = "Is faith without evidence acceptable? Read Hebrews 11:1.";
        String text = named(q);
        assertNotNull(text);
        assertTrue(text, text.contains("Hebrews 11:1 (King James Version)"));
    }

    @Test
    public void referenceOutsideTheKjvIsReportedAndNotQuoted() {
        String text = named("The Bible contradicts itself: Numbers 23:99 and Jonah 3:10.");
        assertNotNull(text);
        assertTrue(text, text.contains("I could not find Numbers 23:99 in the King James Version text"));
        assertFalse(text, text.contains("Numbers 23:99 (King James Version)"));
        assertTrue(text, text.contains("Jonah 3:10 (King James Version)"));
    }

    @Test
    public void bookNameWithoutAChapterAddsNothing() {
        assertNull(NamedPassages.withNamedPassages(kjv, "The Bible contradicts itself about Jonah.",
                route("The Bible contradicts itself about Jonah.")));
    }

    @Test
    public void questionWithNoReferenceKeepsTheRouteExactlyAsItWas() {
        String q = "The Bible contradicts itself about God changing his mind.";
        assertNull(NamedPassages.withNamedPassages(kjv, q, route(q)));
    }
}
