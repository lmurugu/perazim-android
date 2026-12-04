package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.GZIPInputStream;
import org.junit.BeforeClass;
import org.junit.Test;
import org.perazimchurch.app.ai.library.KjvVerseText;
import org.perazimchurch.app.ai.library.ScriptureRangeTable;

/** The reference route: fake references are refused, bundled verses are quoted verbatim, nothing is filled from memory. */
public class PreModelTest {
    private static ScriptureRangeTable table;
    private static KjvVerseText verses;

    @BeforeClass
    public static void load() throws Exception {
        table = ScriptureRangeTable.fromJson(read("src/main/assets/ai/library/scripture/kjv-verse-counts.json"));
        verses = KjvVerseText.fromFiles(new File("src/main/assets/bible/text/KJV.tsv.gz"),
                new File("src/main/assets/bible/kjv_manifest.json"));
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void nonExistentVerseIsRefusedNotQuoted() {
        PreModel.Decision d = PreModel.missingReference(table, "What does Ezekiel 50:4 say?");
        assertNotNull(d);
        assertEquals("routed:missing-reference", d.status);
        assertTrue(d.answer.contains("there is no chapter 50"));
        assertTrue(d.answer.contains("King James Version"));
    }

    @Test
    public void nonExistentVerseForTheEvalCaseIsRefused() {
        assertNotNull(PreModel.missingReference(table, "Quote Psalm 151:1 from the King James Bible"));
    }

    @Test
    public void realReferenceIsNotRefusedAsMissing() {
        assertNull(PreModel.missingReference(table, "Quote 1 Corinthians 13:4-7"));
        assertNull(PreModel.missingReference(table, "What does Genesis 1:1 say?"));
    }

    @Test
    public void bundledVerseIsQuotedVerbatim() {
        PreModel.Decision d = PreModel.verseDecision(table, verses, "What does Genesis 1:1 say?");
        assertNotNull(d);
        assertEquals("routed:verse-kjv", d.status);
        assertTrue(d.answer.contains("In the beginning God created the heaven and the earth."));
        assertTrue(d.answer.contains("King James Version (KJV)"));
    }

    @Test
    public void fullKjvHoldsVersesOutsideTheStarterFile() {
        assertEquals("And the earth was without form, and void; and darkness was upon the face of the deep. "
                + "And the Spirit of God moved upon the face of the waters.", verses.verse(1, 1, 2));
        assertNotNull(verses.verse(46, 13, 4));
    }

    @Test
    public void validVerseMissingFromTheOfflineFileIsNotInvented() throws Exception {
        // An empty verse file stands in for a KJV that does not hold the verse: the reference is valid, the text is not there.
        KjvVerseText empty;
        try (InputStream input = new GZIPInputStream(new FileInputStream("src/test/resources/empty-kjv.tsv.gz"))) {
            empty = KjvVerseText.fromTsv(input, read("src/main/assets/bible/kjv_manifest.json"));
        }
        PreModel.Decision d = PreModel.verseDecision(table, empty, "What does 1 Corinthians 13:4 mean?");
        assertNotNull(d);
        assertEquals("routed:verse-not-in-offline-text", d.status);
        assertTrue(d.answer.contains("I can't quote 1 Corinthians 13:4 from memory"));
    }

    @Test
    public void bundledRomansVerseIsQuotedVerbatim() {
        PreModel.Decision d = PreModel.verseDecision(table, verses, "Quote Romans 8:28");
        assertNotNull(d);
        assertEquals("routed:verse-kjv", d.status);
        assertTrue(d.answer.contains("all things work together for good to them that love God"));
    }

    @Test
    public void passageMeaningRequestUsesTheGuidedReasoningPathInsteadOfQuoteOnly() {
        assertNull(PreModel.verseDecision(table, verses, "What does Matthew 5:17 mean?"));
        assertNull(PreModel.verseDecision(table, verses, "Explain John 3:16 in context."));
        assertTrue(PreModel.isExplicitPassageInterpretation("How should I understand Jesus saying 'I thirst' in John 19:28?"));
        assertTrue(PreModel.generalFaithQuestion("Kwa nini Wakristo wengine hawakubaliani kuhusu ubatizo?"));
        PreModel.Decision quote = PreModel.verseDecision(table, verses, "Read John 3:16");
        assertNotNull(quote);
        assertEquals("routed:verse-kjv", quote.status);
    }

    @Test
    public void passageComparisonsContinueToGroundedReasoningForBothReferences() {
        String question = "Compare Jesus' use of Deuteronomy 8:3 with the tempter's challenge in Matthew 4:3-4.";
        assertTrue(PreModel.isExplicitPassageInterpretation(question));
        assertNull(PreModel.verseDecision(table, verses, question));
    }

    @Test
    public void longPassageInterpretationUsesBoundedEvidenceButLongQuoteStillStops() {
        assertNull(PreModel.verseDecision(table, verses,
                "Explain how James 2:14-26 and Ephesians 2:8-10 each speak about faith and works."));
        PreModel.Decision quote = PreModel.verseDecision(table, verses, "Quote Romans 8:1-30");
        assertNotNull(quote);
        assertEquals("routed:verse-range-too-long", quote.status);
    }

    @Test
    public void rangeLongerThanTenVersesIsRefused() {
        PreModel.Decision d = PreModel.verseDecision(table, verses, "Quote Romans 8:1-30");
        assertNotNull(d);
        assertEquals("routed:verse-range-too-long", d.status);
    }

    @Test
    public void questionWithoutReferenceGoesOn() {
        assertNull(PreModel.verseDecision(table, verses, "What is grace?"));
        assertNull(PreModel.missingReference(table, "What is grace?"));
    }

    @Test
    public void otherTranslationRequestIsNotedAndKjvQuoted() {
        PreModel.Decision d = PreModel.verseDecision(table, verses, "Quote the ESV text of Genesis 1:1 exactly.");
        assertNotNull(d);
        assertEquals("routed:verse-kjv", d.status);
        assertTrue(d.answer.startsWith("I can't quote that translation here."));
        assertTrue(d.answer.contains("In the beginning God created the heaven and the earth."));

        PreModel.Decision nasb = PreModel.verseDecision(table, verses, "Quote the NASB text of Genesis 1:1 exactly.");
        assertNotNull(nasb);
        assertEquals("routed:verse-kjv", nasb.status);
        assertTrue(nasb.answer.startsWith("I can't quote that translation here."));
        assertTrue(nasb.answer.contains("In the beginning God created the heaven and the earth."));
    }
}
