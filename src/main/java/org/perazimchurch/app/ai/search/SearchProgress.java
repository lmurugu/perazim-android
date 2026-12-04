package org.perazimchurch.app.ai.search;

import org.perazimchurch.app.domain.model.BibleVerse;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The state of one Bible-tab search, kept apart from Android so it can be tested on the PC. Two sources answer a search:
 * the normal search, which supplies the KJV and database rows, and the shared enrichment, which supplies dictionary and
 * Strong's meanings and shared KJV matches. The rows show as soon as the normal search answers. The enrichment merges in
 * when it answers. If the enrichment fails or runs late, the rows stay visible with a note. An answer that carries an
 * older generation, or that arrives after its source has already finished, is ignored.
 */
public final class SearchProgress {

    private int generation;
    private boolean tabPending;
    private boolean sharedPending;
    private List<BibleVerse> tabRows = Collections.emptyList();
    private List<BibleSearchService.Hit> sharedHits = Collections.emptyList();
    private List<BibleSearchService.Entry> sharedEntries = Collections.emptyList();
    private String tabNote;
    private String sharedNote;

    /** Starts a new search and returns its generation. Answers for any earlier generation are ignored. */
    public int start() {
        generation++;
        tabPending = true;
        sharedPending = true;
        tabRows = Collections.emptyList();
        sharedHits = Collections.emptyList();
        sharedEntries = Collections.emptyList();
        tabNote = null;
        sharedNote = null;
        return generation;
    }

    /** Ends any search in progress without starting one, as when a reference opens a passage directly. */
    public void clear() {
        start();
        tabPending = false;
        sharedPending = false;
    }

    /** True when the answer's generation is the current search. */
    public boolean isCurrent(int answerGeneration) {
        return answerGeneration == generation;
    }

    /** The normal search answered. Returns false, and changes nothing, for a stale or repeated answer. */
    public boolean tabAnswered(int answerGeneration, List<BibleVerse> rows) {
        if (!isCurrent(answerGeneration) || !tabPending) return false;
        tabPending = false;
        tabRows = rows == null ? Collections.<BibleVerse>emptyList() : new ArrayList<>(rows);
        return true;
    }

    /** The normal search failed or ran out of time; its spinner ends with the note. */
    public boolean tabFailed(int answerGeneration, String note) {
        if (!isCurrent(answerGeneration) || !tabPending) return false;
        tabPending = false;
        tabNote = note;
        return true;
    }

    /** The enrichment answered. Late or repeated answers after it finished are ignored. */
    public boolean sharedAnswered(int answerGeneration, List<BibleSearchService.Entry> entries,
                                  List<BibleSearchService.Hit> hits) {
        if (!isCurrent(answerGeneration) || !sharedPending) return false;
        sharedPending = false;
        sharedEntries = entries == null ? Collections.<BibleSearchService.Entry>emptyList() : new ArrayList<>(entries);
        sharedHits = hits == null ? Collections.<BibleSearchService.Hit>emptyList() : new ArrayList<>(hits);
        return true;
    }

    /** The enrichment failed or ran out of time. The usable rows stay visible with the note. */
    public boolean sharedFailed(int answerGeneration, String note) {
        if (!isCurrent(answerGeneration) || !sharedPending) return false;
        sharedPending = false;
        sharedNote = note;
        return true;
    }

    /** The rows to show, once the normal search has answered: its rows merged with the shared KJV matches, by reference. */
    public List<BibleVerse> rows() {
        if (tabPending) return Collections.emptyList();
        return SearchHitMerge.merge(tabRows, sharedHits);
    }

    /** True while the normal search is running, so the reader shows its spinner. */
    public boolean isTabPending() {
        return tabPending;
    }

    /** True while the enrichment is still running, so the reader shows "checking meanings". */
    public boolean isSharedPending() {
        return sharedPending;
    }

    /** Why the normal search did not finish, or null. */
    public String tabNote() {
        return tabNote;
    }

    /** Why the enrichment did not finish, or null. The rows are still shown. */
    public String sharedNote() {
        return sharedNote;
    }

    /** Dictionary and Strong's meanings. Empty until the enrichment has answered. */
    public List<BibleSearchService.Entry> entries() {
        return sharedEntries;
    }

    /** True when the search finished with no rows and no enrichment still running, so the reader can say nothing matched. */
    public boolean isEmptyResult() {
        return !tabPending && !sharedPending && rows().isEmpty();
    }
}
