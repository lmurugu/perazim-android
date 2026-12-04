package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Standard book abbreviations resolve to their canonical book when a chapter and verse follow, for all 66 books. Ordinary
 * words are not read as books, and a chapter-only reference resolves to the book and chapter.
 */
public class ScriptureAliasNormalizationTest {

    /** Canonical name, then one standard abbreviation (or the full name) for each of the 66 books. */
    private static final String[][] BOOKS = {
            {"Genesis", "Gen"}, {"Exodus", "Exod"}, {"Leviticus", "Lev"}, {"Numbers", "Num"}, {"Deuteronomy", "Deut"},
            {"Joshua", "Josh"}, {"Judges", "Judg"}, {"Ruth", "Ru"}, {"1 Samuel", "1 Sam"}, {"2 Samuel", "2 Sam"},
            {"1 Kings", "1 Kgs"}, {"2 Kings", "2 Kgs"}, {"1 Chronicles", "1 Chr"}, {"2 Chronicles", "2 Chr"}, {"Ezra", "Ezr"},
            {"Nehemiah", "Neh"}, {"Esther", "Esth"}, {"Job", "Jb"}, {"Psalms", "Ps"}, {"Proverbs", "Prov"},
            {"Ecclesiastes", "Eccl"}, {"Song of Solomon", "Song of Songs"}, {"Isaiah", "Isa"}, {"Jeremiah", "Jer"},
            {"Lamentations", "Lam"}, {"Ezekiel", "Ezek"}, {"Daniel", "Dan"}, {"Hosea", "Hos"}, {"Joel", "Jl"},
            {"Amos", "Amos"}, {"Obadiah", "Obad"}, {"Jonah", "Jnh"}, {"Micah", "Mic"}, {"Nahum", "Nah"},
            {"Habakkuk", "Hab"}, {"Zephaniah", "Zeph"}, {"Haggai", "Hag"}, {"Zechariah", "Zech"}, {"Malachi", "Mal"},
            {"Matthew", "Mt"}, {"Mark", "Mrk"}, {"Luke", "Luk"}, {"John", "Jn"}, {"Acts", "Act"},
            {"Romans", "Rom"}, {"1 Corinthians", "1 Cor"}, {"2 Corinthians", "2 Cor"}, {"Galatians", "Gal"},
            {"Ephesians", "Eph"}, {"Philippians", "Phil"}, {"Colossians", "Col"}, {"1 Thessalonians", "1 Thess"},
            {"2 Thessalonians", "2 Thess"}, {"1 Timothy", "1 Tim"}, {"2 Timothy", "2 Tim"}, {"Titus", "Tit"},
            {"Philemon", "Phlm"}, {"Hebrews", "Heb"}, {"James", "Jas"}, {"1 Peter", "1 Pet"}, {"2 Peter", "2 Pet"},
            {"1 John", "1 Jn"}, {"2 John", "2 Jn"}, {"3 John", "3 Jn"}, {"Jude", "Jud"}, {"Revelation", "Rev"},
    };

    @Test
    public void everyBookResolvesByItsFullNameAndByAStandardAbbreviation() {
        assertEquals(66, BOOKS.length);
        for (String[] pair : BOOKS) {
            assertResolves(pair[0], "Read " + pair[0] + " 1:1 for me.", pair[0] + " 1:1");
            assertResolves(pair[1], "Read " + pair[1] + " 1:1 for me.", pair[0] + " 1:1");
        }
    }

    @Test
    public void chapterAndVerseBoundariesAreCarriedThrough() {
        assertResolves("Gen", "Read Gen 50:26 please.", "Genesis 50:26");
        assertResolves("Phil", "Read Phil 4:13 please.", "Philippians 4:13");
        assertResolves("1 Cor", "Please read 1 Cor 13:4 only.", "1 Corinthians 13:4");
    }

    @Test
    public void aChapterOnlyReferenceResolvesToItsBookAndChapter() {
        assertTrue(ScriptureReferenceNormalizer.resolvesBookChapter("Read Jn 3, please."));
        String[] bookAndChapter = ScriptureReferenceNormalizer.bookAndChapter("Read Jn 3, please.");
        assertNotNull(bookAndChapter);
        assertEquals("John", bookAndChapter[0]);
        assertEquals("3", bookAndChapter[1]);
    }

    @Test
    public void ordinaryWordsAreNotReadAsBooks() {
        assertFalse(ScriptureReferenceNormalizer.resolvesReference("I am 3:4 years into this."));
        assertFalse(ScriptureReferenceNormalizer.resolvesBookChapter("Chapter 2:3 of the manual is wrong."));
        assertNull(ScriptureReferenceNormalizer.canonicalBookOf("am"));
    }

    private static void assertResolves(String label, String question, String expected) {
        ScriptureReferenceNormalizer.Result result = ScriptureReferenceNormalizer.normalize(question);
        assertNotNull(label + " in: " + question, result);
        assertEquals(label + " in: " + question, expected, result.normalized);
        assertTrue(label + " must be confident", result.confident);
        assertTrue(label + " in: " + question, ScriptureReferenceNormalizer.resolvesReference(question));
    }
}
