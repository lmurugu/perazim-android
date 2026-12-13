package org.perazimchurch.app.ai.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.perazimchurch.app.data.mapper.BibleMapper;
import org.perazimchurch.app.domain.model.BibleVerse;
import org.perazimchurch.app.domain.model.ScriptureReference;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The Bible tab's single search list: one row per unique reference, the selected translation's text where the tab's search
 * matched, and a reference the reader can open on every row.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SearchHitMergeTest {

    private static BibleVerse tabVerse(String bookId, int chapter, int verse, String text) {
        return new BibleVerse("tab-" + bookId + chapter + ":" + verse, "NIV", bookId, chapter, verse, text, false, null);
    }

    private static BibleSearchService.Hit hit(String reference, String text) {
        return new BibleSearchService.Hit(reference, text, 1);
    }

    @Test
    public void aReferenceFoundByBothSourcesAppearsOnceWithTheSelectedTranslationText() {
        List<BibleVerse> merged = SearchHitMerge.merge(
                Collections.singletonList(tabVerse("GEN", 46, 32, "tab wording")),
                Collections.singletonList(hit("Genesis 46:32", "kjv wording")));
        assertEquals("one row for one reference", 1, merged.size());
        assertEquals("the tab's match keeps its own translation text", "tab wording", merged.get(0).getText());
        assertEquals("NIV", merged.get(0).getTranslationId());
    }

    @Test
    public void aSharedOnlyHitShowsItsVerbatimKjvTextAndOpensItsReference() {
        List<BibleVerse> merged = SearchHitMerge.merge(Collections.<BibleVerse>emptyList(),
                Collections.singletonList(hit("Genesis 46:33", "kjv only")));
        assertEquals(1, merged.size());
        BibleVerse row = merged.get(0);
        assertEquals("kjv only", row.getText());
        assertEquals(SearchHitMerge.SHARED_TRANSLATION, row.getTranslationId());
        assertEquals("the row's book opens the same book the reference names", 1,
                BibleMapper.resolveBookNumber(row.getBookId()));
        assertEquals(46, row.getChapterNumber());
        assertEquals(33, row.getVerseNumber());
    }

    @Test
    public void sharedRankingComesFirstAndTabOnlyVersesFollowWithoutRepeats() {
        List<BibleVerse> merged = SearchHitMerge.merge(
                Arrays.asList(tabVerse("GEN", 46, 32, "tab genesis"), tabVerse("PSA", 1, 1, "tab psalm"),
                        tabVerse("JOB", 28, 28, "tab only")),
                Arrays.asList(hit("Psalms 1:1", "kjv psalm"), hit("Genesis 46:32", "kjv genesis")));
        assertEquals("three unique references, each shown once", 3, merged.size());
        assertEquals("the shared ranking puts Psalms first, with the tab's text", "tab psalm", merged.get(0).getText());
        assertEquals("then Genesis, with the tab's text", "tab genesis", merged.get(1).getText());
        assertEquals("a tab-only verse follows the shared hits", "tab only", merged.get(2).getText());
    }

    @Test
    public void aTabOnlyVerseIsKeptAfterTheSharedHits() {
        List<BibleVerse> merged = SearchHitMerge.merge(
                Arrays.asList(tabVerse("JOB", 28, 28, "tab only")),
                Collections.singletonList(hit("Genesis 46:33", "kjv only")));
        assertEquals(2, merged.size());
        assertEquals("kjv only", merged.get(0).getText());
        assertEquals("tab only", merged.get(1).getText());
    }

    @Test
    public void noSourcesGiveNoRowsSoTheEmptyStateCanShow() {
        assertTrue(SearchHitMerge.merge(null, null).isEmpty());
        assertTrue(SearchHitMerge.merge(Collections.<BibleVerse>emptyList(), Collections.<BibleSearchService.Hit>emptyList())
                .isEmpty());
    }

    @Test
    public void aSharedReferenceThatCannotBeOpenedIsLeftOut() {
        List<BibleVerse> merged = SearchHitMerge.merge(Collections.<BibleVerse>emptyList(),
                Collections.singletonList(hit("not a reference", "text")));
        assertTrue("a row with no way to open it is never shown", merged.isEmpty());
    }

    @Test
    public void everyRealKjvHitForTheSampleSearchesOpensItsOwnReference() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        for (String query : Arrays.asList("wisdom", "Jebusites", "tares", "Song of Solomon", "Psalms")) {
            BibleSearchService.Result result = BibleSearchService.search(context, query);
            List<BibleVerse> merged = SearchHitMerge.merge(Collections.<BibleVerse>emptyList(), result.hits);
            assertEquals("query '" + query + "': every shared hit has a reference the reader can open",
                    result.hits.size(), merged.size());
            for (int i = 0; i < merged.size(); i++) {
                ScriptureReference ref = ScriptureReference.parse(result.hits.get(i).reference);
                assertNotNull("query '" + query + "': " + result.hits.get(i).reference + " parses", ref);
                BibleVerse row = merged.get(i);
                assertEquals(ref.bookNumber, BibleMapper.resolveBookNumber(row.getBookId()));
                assertEquals(ref.chapter, row.getChapterNumber());
                assertEquals(ref.verseStart, row.getVerseNumber());
                assertFalse(row.getText().isEmpty());
            }
        }
    }
}
