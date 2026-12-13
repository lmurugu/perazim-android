package org.perazimchurch.app.ai.search;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Count semantics of the AI overview, checked by hand on a fixed set of hits. The total is the union over the search words
 * of KJV-text matches and original-word gloss matches, each verse counted once. The KJV count and the gloss-only count say
 * how that total splits, so the overview never implies that a gloss-only verse is a phrase or KJV-text match.
 */
public class SearchOverviewCountTest {

    /** Hits keyed by a lower-case search word. Verses have no KJV text unless a hit carries it. */
    private static final class FakeSources implements SearchOverviewBuilder.Sources {
        private final Map<String, List<SearchOverviewBuilder.VerseHit>> kjv = new HashMap<>();
        private final Map<String, List<SearchOverviewBuilder.GlossHit>> gloss = new HashMap<>();

        FakeSources kjv(String word, SearchOverviewBuilder.VerseHit... hits) {
            kjv.put(word, new ArrayList<>(java.util.Arrays.asList(hits)));
            return this;
        }

        FakeSources gloss(String word, SearchOverviewBuilder.GlossHit... hits) {
            gloss.put(word, new ArrayList<>(java.util.Arrays.asList(hits)));
            return this;
        }

        @Override
        public List<SearchOverviewBuilder.VerseHit> keywordVerses(String word) {
            List<SearchOverviewBuilder.VerseHit> found = kjv.get(word.toLowerCase());
            return found != null ? found : Collections.<SearchOverviewBuilder.VerseHit>emptyList();
        }

        @Override
        public List<SearchOverviewBuilder.GlossHit> glossWords(String word) {
            List<SearchOverviewBuilder.GlossHit> found = gloss.get(word.toLowerCase());
            return found != null ? found : Collections.<SearchOverviewBuilder.GlossHit>emptyList();
        }

        @Override
        public String kjvVerse(int bookNumber, int chapter, int verse) {
            return null;
        }

        @Override
        public SearchOverviewBuilder.LexiconEntry lexicon(int strongsNumber, boolean hebrew) {
            return null;
        }
    }

    @Test
    public void totalIsTheUniqueUnionAndSplitsIntoKjvAndGlossOnlyVerses() {
        // Verse A has both words in its KJV text. D has "lord" in KJV text. B and C match only by gloss.
        FakeSources sources = new FakeSources()
                .kjv("fear", new SearchOverviewBuilder.VerseHit(1, 1, 1, "the fear of the LORD"))
                .kjv("lord", new SearchOverviewBuilder.VerseHit(1, 1, 1, "the fear of the LORD"),
                        new SearchOverviewBuilder.VerseHit(19, 23, 1, "The LORD is my shepherd"))
                .gloss("fear", new SearchOverviewBuilder.GlossHit(19, 2, 3, 1, "φοβος", "phobos"))
                .gloss("lord", new SearchOverviewBuilder.GlossHit(40, 1, 1, 2, "kurios", "kurios"));

        SearchOverview overview = new SearchOverviewBuilder(sources).build("fear lord");

        assertEquals("A, B, C and D, each counted once", 4, overview.totalVerses);
        assertEquals("A and D have a search word in the KJV text", 2, overview.kjvVerses);
        assertEquals("B and C are gloss-only", 2, overview.glossOnlyVerses);
        assertEquals("the split adds up to the total", overview.totalVerses, overview.kjvVerses + overview.glossOnlyVerses);
        assertEquals("a gloss-only verse with no KJV text is not cited", 2, overview.verses.size());
    }

    @Test
    public void aKjvOnlySearchHasNoGlossOnlyVerses() {
        FakeSources sources = new FakeSources()
                .kjv("lord", new SearchOverviewBuilder.VerseHit(1, 1, 1, "the LORD"),
                        new SearchOverviewBuilder.VerseHit(19, 23, 1, "The LORD is my shepherd"));

        SearchOverview overview = new SearchOverviewBuilder(sources).build("lord");

        assertEquals(2, overview.totalVerses);
        assertEquals(2, overview.kjvVerses);
        assertEquals(0, overview.glossOnlyVerses);
    }

    @Test
    public void aVerseThatMatchesTwoWordsCountsOnce() {
        FakeSources sources = new FakeSources()
                .kjv("fear", new SearchOverviewBuilder.VerseHit(1, 1, 1, "the fear of the LORD"))
                .kjv("lord", new SearchOverviewBuilder.VerseHit(1, 1, 1, "the fear of the LORD"));

        SearchOverview overview = new SearchOverviewBuilder(sources).build("fear lord");

        assertEquals(1, overview.totalVerses);
        assertEquals(1, overview.kjvVerses);
        assertEquals(0, overview.glossOnlyVerses);
    }
}
