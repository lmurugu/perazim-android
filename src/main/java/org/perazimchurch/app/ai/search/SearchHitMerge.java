package org.perazimchurch.app.ai.search;

import org.perazimchurch.app.data.mapper.BibleMapper;
import org.perazimchurch.app.domain.model.BibleVerse;
import org.perazimchurch.app.domain.model.ScriptureReference;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The one list the Bible tab's search shows. It merges the shared KJV hits with the verses the tab's own search found, by
 * unique reference, so a verse appears once and every row names a reference the reader can open. A verse the tab's search
 * found keeps its text in the selected translation. A verse only the shared search found shows its verbatim KJV text.
 */
public final class SearchHitMerge {

    /** The translation of a verse that only the shared KJV search found. */
    public static final String SHARED_TRANSLATION = "KJV";

    private SearchHitMerge() {}

    /**
     * Merges one search's verses. Shared hits come first, in the shared ranking; verses only the tab's search found follow,
     * in the tab's order. Each unique reference appears once. A shared hit whose reference cannot be opened is left out,
     * so no row is shown without a way to open it.
     */
    public static List<BibleVerse> merge(List<BibleVerse> tabVerses, List<BibleSearchService.Hit> sharedHits) {
        List<BibleVerse> tab = tabVerses != null ? tabVerses : new ArrayList<BibleVerse>();
        Map<String, BibleVerse> tabByKey = new HashMap<>();
        for (BibleVerse verse : tab) {
            tabByKey.putIfAbsent(keyOf(verse), verse);
        }
        List<BibleVerse> merged = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (sharedHits != null) {
            for (BibleSearchService.Hit hit : sharedHits) {
                ScriptureReference ref = ScriptureReference.parse(hit.reference);
                if (ref == null || !ref.namesVerse()) {
                    continue;
                }
                String key = key(ref.bookNumber, ref.chapter, ref.verseStart);
                if (!seen.add(key)) {
                    continue;
                }
                BibleVerse match = tabByKey.get(key);
                merged.add(match != null ? match : sharedVerse(ref, key, hit.text));
            }
        }
        for (BibleVerse verse : tab) {
            if (seen.add(keyOf(verse))) {
                merged.add(verse);
            }
        }
        return merged;
    }

    /** The unique reference of a verse: canonical book number, chapter and verse. */
    static String keyOf(BibleVerse verse) {
        return key(BibleMapper.resolveBookNumber(verse.getBookId()), verse.getChapterNumber(), verse.getVerseNumber());
    }

    private static String key(int bookNumber, int chapter, int verse) {
        return bookNumber + ":" + chapter + ":" + verse;
    }

    private static BibleVerse sharedVerse(ScriptureReference ref, String key, String text) {
        return new BibleVerse("shared:" + key, SHARED_TRANSLATION, BibleMapper.getBookIdFromNumber(ref.bookNumber),
                ref.chapter, ref.verseStart, text, false, null);
    }
}
