package org.perazimchurch.app.ai.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Every explicit reference in one question is quoted, in the order given. An invalid reference is stated plainly and not quoted;
 * a duplicate is quoted once; a single reference is left to its own route.
 */
public class MultiReferenceQuoteTest {
    private static KjvVerseText kjv;

    @BeforeClass
    public static void load() throws Exception {
        kjv = KjvVerseText.fromFiles(new File("src/main/assets/bible/text/KJV.tsv.gz"),
                new File("src/main/assets/bible/kjv_manifest.json"));
    }

    @Test
    public void twoReferencesInOneBookAreBothQuotedInOrder() {
        String text = NamedPassages.quoteAll(kjv, "Read Mark 1:1 and Mark 1:2.");
        assertTrue(text, text.contains("Mark 1:1 (King James Version)"));
        assertTrue(text, text.contains("Mark 1:2 (King James Version)"));
        assertTrue(text, text.indexOf("Mark 1:1 (King James") < text.indexOf("Mark 1:2 (King James"));
    }

    @Test
    public void twoReferencesInDifferentBooksAreBothQuoted() {
        String text = NamedPassages.quoteAll(kjv, "Read Genesis 1:1 and John 1:1.");
        assertTrue(text, text.contains("Genesis 1:1 (King James Version)"));
        assertTrue(text, text.contains("John 1:1 (King James Version)"));
    }

    @Test
    public void threeReferencesWithAliasesAreAllQuotedInTheOrderGiven() {
        String text = NamedPassages.quoteAll(kjv, "Read Matt 5:3, Phil 4:13 and Heb 11:1.");
        int a = text.indexOf("Matthew 5:3 (King James Version)");
        int b = text.indexOf("Philippians 4:13 (King James Version)");
        int c = text.indexOf("Hebrews 11:1 (King James Version)");
        assertTrue(text, a >= 0 && b > a && c > b);
    }

    @Test
    public void reversedOrderKeepsTheOrderTheMemberGave() {
        String text = NamedPassages.quoteAll(kjv, "Read John 3:16 and Genesis 1:1.");
        assertTrue(text, text.indexOf("John 3:16 (King James Version)") < text.indexOf("Genesis 1:1 (King James Version)"));
    }

    @Test
    public void aValidReferenceIsQuotedAndAnInvalidOneIsStatedNotQuoted() {
        String text = NamedPassages.quoteAll(kjv, "Read Genesis 1:1 and John 99:1.");
        assertTrue(text, text.contains("Genesis 1:1 (King James Version)"));
        assertTrue(text, text.contains("I could not find John 99:1 in the King James Version text, so I have not quoted it."));
        assertFalse(text, text.contains("John 99:1 (King James Version)"));
    }

    @Test
    public void aDuplicateReferenceIsQuotedOnce() {
        String text = NamedPassages.quoteAll(kjv, "Read John 3:16 and John 3:16 again.");
        assertEquals(text, 1, count(text, "John 3:16 (King James Version)"));
    }

    @Test
    public void aRangeAndASingleVerseAreBothQuoted() {
        String text = NamedPassages.quoteAll(kjv, "Read John 3:16-17 and Romans 8:28.");
        assertTrue(text, text.contains("John 3:16-17 (King James Version)"));
        assertTrue(text, text.contains("God so loved the world"));
        assertTrue(text, text.contains("Romans 8:28 (King James Version)"));
    }

    @Test
    public void noValidReferenceGivesTheHonestFallbackWithoutAQuote() {
        String text = NamedPassages.quoteAll(kjv, "Read John 99:1 and Genesis 99:1.");
        assertFalse(text, text.contains("(King James Version)"));
        assertTrue(text, text.contains("I could not find John 99:1 in the King James Version text"));
        assertTrue(text, text.endsWith("Please check the references, or ask a church leader."));
    }

    @Test
    public void aSingleReferenceIsLeftToItsOwnRoute() {
        assertNull(NamedPassages.quoteAll(kjv, "Read John 3:16."));
    }

    private static int count(String text, String needle) {
        int n = 0;
        int i = text.indexOf(needle);
        while (i >= 0) {
            n++;
            i = text.indexOf(needle, i + needle.length());
        }
        return n;
    }
}
