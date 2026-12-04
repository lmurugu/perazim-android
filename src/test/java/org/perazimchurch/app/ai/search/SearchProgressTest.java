package org.perazimchurch.app.ai.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.perazimchurch.app.domain.model.BibleVerse;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Each source finishing first, enrichment failing or answering late, and answers from an older search. The rows must show
 * as soon as the normal search answers, and the count must stay the deduplicated count.
 */
public class SearchProgressTest {

    private static final String SHARED_FAILED = "shared failed";
    private static final String SHARED_TIMED_OUT = "shared timed out";

    private static BibleVerse tab(String bookId, int chapter, int verse, String text) {
        return new BibleVerse("tab-" + bookId + chapter + ":" + verse, "NIV", bookId, chapter, verse, text, false, null);
    }

    private static BibleSearchService.Hit hit(String reference, String text) {
        return new BibleSearchService.Hit(reference, text, 1);
    }

    private static BibleSearchService.Entry entry(String headword) {
        return new BibleSearchService.Entry("DICTIONARY", "source", "label " + headword, headword, headword, "text");
    }

    @Test
    public void theNormalSearchFinishingFirstShowsItsRowsWhileMeaningsAreStillChecked() {
        SearchProgress progress = new SearchProgress();
        int gen = progress.start();
        assertTrue(progress.tabAnswered(gen, Arrays.asList(tab("GEN", 46, 32, "a"), tab("PSA", 1, 1, "b"))));

        assertTrue("the spinner ends as soon as the normal search answers", !progress.isTabPending());
        assertEquals("the normal rows show now", 2, progress.rows().size());
        assertTrue("the checking-meanings state is visible", progress.isSharedPending());
        assertTrue("no meanings yet", progress.entries().isEmpty());

        assertTrue(progress.sharedAnswered(gen, Collections.singletonList(entry("wisdom")), Collections.<BibleSearchService.Hit>emptyList()));
        assertFalse(progress.isSharedPending());
        assertEquals(1, progress.entries().size());
        assertEquals("the rows are unchanged by meanings alone", 2, progress.rows().size());
    }

    @Test
    public void theEnrichmentFinishingFirstWaitsForTheNormalSearchBeforeItsRowsShow() {
        SearchProgress progress = new SearchProgress();
        int gen = progress.start();
        assertTrue(progress.sharedAnswered(gen, Collections.singletonList(entry("wisdom")),
                Collections.singletonList(hit("Genesis 46:33", "kjv only"))));

        assertTrue("the spinner still shows until the normal search answers", progress.isTabPending());
        assertTrue("no rows are shown before the normal search answers", progress.rows().isEmpty());
        assertEquals("the meanings are already available", 1, progress.entries().size());

        assertTrue(progress.tabAnswered(gen, Collections.singletonList(tab("GEN", 46, 32, "tab wording"))));
        assertEquals("the normal rows and the shared hit both show", 2, progress.rows().size());
        assertEquals("the tab's text is kept where it matches", "tab wording", progress.rows().get(1).getText());
    }

    @Test
    public void aFailedEnrichmentKeepsTheUsableKjvRowsAndReportsTheLimitation() {
        SearchProgress progress = new SearchProgress();
        int gen = progress.start();
        progress.tabAnswered(gen, Arrays.asList(tab("GEN", 46, 32, "a"), tab("PSA", 1, 1, "b"), tab("JOB", 28, 28, "c")));
        assertTrue(progress.sharedFailed(gen, SHARED_FAILED));

        assertEquals("the usable rows stay visible", 3, progress.rows().size());
        assertEquals(SHARED_FAILED, progress.sharedNote());
        assertFalse("the checking state ends with the failure", progress.isSharedPending());
        assertTrue("no meanings are shown", progress.entries().isEmpty());
        assertFalse("a failed enrichment is not an empty result", progress.isEmptyResult());
    }

    @Test
    public void aFailedNormalSearchEndsTheSpinnerWithItsNoteAndStillShowsEnrichedRows() {
        SearchProgress progress = new SearchProgress();
        int gen = progress.start();
        assertTrue(progress.tabFailed(gen, "the search did not finish"));
        assertFalse(progress.isTabPending());
        assertEquals("the search did not finish", progress.tabNote());
        assertTrue(progress.sharedAnswered(gen, Collections.<BibleSearchService.Entry>emptyList(),
                Collections.singletonList(hit("Genesis 46:33", "kjv only"))));
        assertEquals("the shared KJV match still shows", 1, progress.rows().size());
    }

    @Test
    public void aLateEnrichmentAfterItsTimeOutIsIgnored() {
        SearchProgress progress = new SearchProgress();
        int gen = progress.start();
        progress.tabAnswered(gen, Collections.singletonList(tab("GEN", 46, 32, "a")));
        assertTrue(progress.sharedFailed(gen, SHARED_TIMED_OUT));

        assertFalse("the late answer changes nothing", progress.sharedAnswered(gen,
                Collections.singletonList(entry("wisdom")), Collections.singletonList(hit("Genesis 46:33", "late"))));
        assertEquals(SHARED_TIMED_OUT, progress.sharedNote());
        assertTrue(progress.entries().isEmpty());
        assertEquals(1, progress.rows().size());
    }

    @Test
    public void aRepeatedNormalAnswerIsIgnored() {
        SearchProgress progress = new SearchProgress();
        int gen = progress.start();
        assertTrue(progress.tabAnswered(gen, Collections.singletonList(tab("GEN", 46, 32, "a"))));
        assertFalse(progress.tabAnswered(gen, Arrays.asList(tab("GEN", 46, 32, "a"), tab("PSA", 1, 1, "b"))));
        assertEquals(1, progress.rows().size());
    }

    @Test
    public void answersFromAnEarlierSearchAreIgnoredOnceANewerSearchStarts() {
        SearchProgress progress = new SearchProgress();
        int first = progress.start();
        int second = progress.start();
        assertFalse(progress.isCurrent(first));
        assertTrue(progress.isCurrent(second));

        assertFalse("the earlier normal answer is dropped", progress.tabAnswered(first, Collections.singletonList(tab("GEN", 46, 32, "old"))));
        assertFalse("the earlier enrichment is dropped", progress.sharedAnswered(first, Collections.singletonList(entry("old")),
                Collections.<BibleSearchService.Hit>emptyList()));
        assertFalse("the earlier failure is dropped", progress.tabFailed(first, "old failure"));
        assertTrue("the spinner still belongs to the newer search", progress.isTabPending());

        assertTrue(progress.tabAnswered(second, Collections.singletonList(tab("PSA", 1, 1, "new"))));
        assertEquals("new", progress.rows().get(0).getText());
        assertNull(progress.tabNote());
    }

    @Test
    public void theCountIsTheDeduplicatedUnionOfBothSources() {
        SearchProgress progress = new SearchProgress();
        int gen = progress.start();
        progress.tabAnswered(gen, Arrays.asList(tab("GEN", 46, 32, "tab genesis"), tab("PSA", 1, 1, "tab psalm")));
        progress.sharedAnswered(gen, Collections.<BibleSearchService.Entry>emptyList(), Arrays.asList(
                hit("Psalms 1:1", "kjv psalm"), hit("Genesis 46:32", "kjv genesis"), hit("Job 28:28", "kjv job")));

        assertEquals("three unique references, each counted once", 3, progress.rows().size());
        assertEquals("tab psalm", progress.rows().get(0).getText());
        assertEquals("tab genesis", progress.rows().get(1).getText());
        assertEquals("kjv job", progress.rows().get(2).getText());
    }

    @Test
    public void anEmptyFinishedSearchIsAnEmptyResultOnlyWhenNothingIsPending() {
        SearchProgress progress = new SearchProgress();
        int gen = progress.start();
        progress.tabAnswered(gen, Collections.<BibleVerse>emptyList());
        assertFalse("enrichment still running: not yet empty", progress.isEmptyResult());
        progress.sharedAnswered(gen, Collections.<BibleSearchService.Entry>emptyList(), Collections.<BibleSearchService.Hit>emptyList());
        assertTrue(progress.isEmptyResult());
    }

    @Test
    public void aRepeatedSameQueryShowsItsRowsEvenIfTheEarlierEnrichmentNeverAnswers() {
        SearchProgress progress = new SearchProgress();
        int first = progress.start();
        progress.tabAnswered(first, Collections.singletonList(tab("GEN", 46, 32, "first run")));
        // The first run's enrichment never answers, and the same words are searched again.
        int second = progress.start();
        assertTrue(progress.tabAnswered(second, Arrays.asList(tab("GEN", 46, 32, "second run"), tab("PSA", 1, 1, "second psalm"))));

        assertFalse("the rows show without waiting for any enrichment", progress.isTabPending());
        assertEquals(2, progress.rows().size());
        assertEquals("second run", progress.rows().get(0).getText());
        assertTrue("the second run's enrichment is still pending", progress.isSharedPending());
        assertFalse("the first run's late enrichment cannot change the second run",
                progress.sharedAnswered(first, Collections.<BibleSearchService.Entry>emptyList(),
                        Collections.singletonList(hit("Genesis 46:33", "late"))));
        assertEquals(2, progress.rows().size());
    }

    @Test
    public void clearEndsEverythingWithoutRows() {
        SearchProgress progress = new SearchProgress();
        int gen = progress.start();
        progress.clear();
        assertFalse(progress.isTabPending());
        assertFalse(progress.isSharedPending());
        assertFalse(progress.isCurrent(gen));
        assertFalse(progress.tabAnswered(gen, Collections.singletonList(tab("GEN", 46, 32, "a"))));
    }
}
