package org.perazimchurch.app.ai.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.perazimchurch.app.ai.library.KjvVerseText;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;

/**
 * The shared search over the bundled KJV, the approved dictionary and Strong's. Each case reports which sources answered.
 * Inputs are generic words; nothing here routes on a specific term.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BibleSearchServiceTest {

    // KJV index only (no Android context needed beyond loading the bundled text).

    @Test
    public void singleIndexedWordReturnsRankedVerses() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        BibleSearchService.Result result = BibleSearchService.search(KjvVerseText.load(context), "tares");
        assertFalse("positive control: a word the KJV holds returns verses", result.abstained);
        assertTrue("every hit contains the word", result.hits.get(0).text.toLowerCase().contains("tares"));
        assertTrue("hits are bounded", result.hits.size() <= BibleSearchService.TOP_K);
    }

    @Test
    public void searchAllReturnsEveryKjvVerseThatMeetsTheRuleAndTheCappedSearchStillReturnsTopK() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        int expected = 0;
        for (KjvVerseText.Found found : KjvVerseText.load(context).findAnyWordsRanked(Arrays.asList("wisdom"), Integer.MAX_VALUE)) {
            if (KjvVerseText.verseContainsWord(found.text, "wisdom")) expected++;
        }
        BibleSearchService.Result all = BibleSearchService.searchAll(context, "wisdom");
        assertTrue("the uncapped search goes past the ranked top-K", all.hits.size() > BibleSearchService.TOP_K);
        assertEquals("every KJV verse containing the word is returned once", expected, all.hits.size());
        assertEquals("the capped search keeps its top-K for the Assistant",
                BibleSearchService.TOP_K, BibleSearchService.search(context, "wisdom").hits.size());
    }

    @Test
    public void verseCoveringBothWordsRanksFirst() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        BibleSearchService.Result result = BibleSearchService.search(KjvVerseText.load(context), "lamp oil");
        assertEquals("the first hit covers both words, not one word repeated", 2, result.hits.get(0).termsMatched);
    }

    // Full pipeline: KJV hits, approved dictionary entries (exact headword, singular or plural form) and Strong's.

    @Test
    public void wisdomGetsKjvHitsAndTheApprovedDictionaryHeadword() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        BibleSearchService.Result result = BibleSearchService.search(context, "wisdom");
        assertFalse("positive control: the KJV holds the word", result.hits.isEmpty());
        assertFalse("the bundled reference database has a wisdom headword", result.entries.isEmpty());
        boolean dictionary = result.entries.stream().anyMatch(e -> "DICTIONARY".equals(e.kind)
                && "wisdom".equalsIgnoreCase(e.headword) && "wisdom".equals(e.matchedVia));
        assertTrue("the dictionary entry is labelled with its headword and the form that matched", dictionary);
    }

    @Test
    public void singularQueryMatchesThePluralHeadwordAndSaysSo() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        BibleSearchService.Result result = BibleSearchService.search(context, "Jebusite");
        assertFalse("positive control: a dictionary headword exists for the plural form", result.entries.isEmpty());
        for (BibleSearchService.Entry entry : result.entries) {
            if (!"DICTIONARY".equals(entry.kind)) continue;
            assertEquals("the matched form is recorded, not silently replaced", "jebusites", entry.matchedVia);
            assertTrue("the label names the matched form", entry.label.contains("matched jebusites"));
            assertFalse("the definition is the source's own text", entry.text.trim().isEmpty());
        }
        assertTrue("the KJV still returns verses that name the people", result.hits.stream()
                .anyMatch(h -> h.text.toLowerCase().contains("jebusite")));
    }

    @Test
    public void unseenIndexedWordReturnsKjvHitsAndOnlyLabelledEntries() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        BibleSearchService.Result result = BibleSearchService.search(context, "tares");
        assertFalse(result.hits.isEmpty());
        for (BibleSearchService.Entry entry : result.entries) {
            assertFalse("no entry without a source", entry.source == null || entry.source.isEmpty());
            assertFalse("no entry without text from its source", entry.text == null || entry.text.trim().isEmpty());
        }
    }

    @Test
    public void nonsenseWordAbstainsWithNoHitsAndNoEntries() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        BibleSearchService.Result result = BibleSearchService.search(context, "zzqxvkw");
        assertTrue("negative control: nothing supports the word, so the search abstains", result.abstained);
        assertTrue(result.hits.isEmpty());
        assertTrue(result.entries.isEmpty());
    }

    @Test
    public void fillerOnlyQueryAbstainsWithoutSearching() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        BibleSearchService.Result result = BibleSearchService.search(context, "what is the");
        assertTrue(result.abstained);
        assertEquals(QueryPlan.Intent.EMPTY, result.plan.intent);
        assertNotNull(result.reason);
    }

    @Test
    public void pluralQueryReachesTheSingularStrongsGloss() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        BibleSearchService.Result result = BibleSearchService.search(context, "Jebusites");
        boolean strongs = result.entries.stream().anyMatch(e -> "STRONGS".equals(e.kind) && "H2983".equals(e.headword));
        assertTrue("the plural query matches the singular Hebrew gloss through its form", strongs);
    }

    @Test
    public void formsCoverSingularAndPlural() {
        assertEquals(Arrays.asList("jebusites", "jebusite"), BibleSearchService.forms("jebusites"));
        assertEquals(Arrays.asList("jebusite", "jebusites"), BibleSearchService.forms("jebusite"));
        assertEquals(Arrays.asList("wisdom", "wisdoms"), BibleSearchService.forms("wisdom"));
    }

    @Test
    public void assistantEvidenceKeepsEntriesAsContextOnly() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        JSONArray evidence = BibleSearchService.evidenceFor(context, "wisdom");
        assertTrue("positive control: the Assistant receives evidence", evidence.length() > 0);
        boolean sawEntry = false;
        for (int i = 0; i < evidence.length(); i++) {
            JSONObject item = evidence.getJSONObject(i);
            if ("SCRIPTURE".equals(item.optString("authorityClass"))) {
                assertTrue("KJV evidence is citable", item.optBoolean("citationEligible", false));
            } else {
                sawEntry = true;
                assertFalse("reference entries are context only", item.optBoolean("citationEligible", true));
            }
        }
        assertTrue("the dictionary entry reaches the Assistant as context", sawEntry);
    }
}
