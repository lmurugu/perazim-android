package org.perazimchurch.app.ai.search;

import java.util.Collections;
import java.util.List;

/**
 * The shared plan for one question or search, used by the Bible tab and the Assistant alike: the intent class, the content
 * terms in question order (lower case, bounded), phrase fragments, and the filler words that were dropped. The index applies
 * its own word-form normalisation to the terms, so the plan keeps the question's words as written.
 */
public final class QueryPlan {

    /** What kind of request the words describe. */
    public enum Intent {
        /** No content words remain after filler is dropped. Nothing to search. */
        EMPTY,
        /** A word, a short remembered phrase, or a quoted phrase. */
        WORD_OR_PHRASE,
        /** A request for a passage, a story or an event ("where is the story of ..."). */
        PASSAGE_OR_STORY,
        /** A request about a theme or a concept ("what does the Bible teach about ...", "explain ..."). */
        TOPIC_OR_CONCEPT
    }

    public final Intent intent;
    public final List<String> terms;
    public final List<String> phrases;
    public final List<String> dropped;

    QueryPlan(Intent intent, List<String> terms, List<String> phrases, List<String> dropped) {
        this.intent = intent;
        this.terms = Collections.unmodifiableList(terms);
        this.phrases = Collections.unmodifiableList(phrases);
        this.dropped = Collections.unmodifiableList(dropped);
    }

    /** True when there is at least one content term to search for. */
    public boolean hasTerms() {
        return !terms.isEmpty();
    }
}
