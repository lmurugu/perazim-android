package org.perazimchurch.app.bible;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.perazimchurch.app.domain.model.BibleVerse;
import org.perazimchurch.app.presentation.bible.BibleNoteReferences;

import java.util.Arrays;

public class BibleNoteReferencesTest {
    @Test
    public void parsesMultipleVerseReferencesAndRanges() {
        java.util.List<BibleNoteReferences.Reference> references = BibleNoteReferences.parse(
                "Isaiah 40:12, Psalm 91:1-10; John 3:16");

        assertEquals(3, references.size());
        assertEquals("Isaiah 40:12", references.get(0).label);
        assertEquals(19, references.get(1).target.bookNumber);
        assertEquals(1, references.get(1).target.verseStart);
        assertEquals(10, references.get(1).target.verseEnd);
        assertEquals(3, BibleNoteReferences.toLinks("Isaiah 40:12, Psalm 91:1-10; John 3:16").size());
    }

    @Test
    public void compressesContiguousSearchResultsWithoutWritingTheirVerseText() {
        BibleVerse twelve = new BibleVerse();
        twelve.setBookId("ISA");
        twelve.setChapterNumber(40);
        twelve.setVerseNumber(12);
        twelve.setText("synthetic text");
        BibleVerse thirteen = new BibleVerse();
        thirteen.setBookId("ISA");
        thirteen.setChapterNumber(40);
        thirteen.setVerseNumber(13);

        String references = BibleNoteReferences.fromVerses(Arrays.asList(twelve, thirteen));

        assertEquals("Isaiah 40:12-13", references);
        assertTrue("The reference-only field must not contain verse prose", !references.contains("synthetic text"));
    }
}
