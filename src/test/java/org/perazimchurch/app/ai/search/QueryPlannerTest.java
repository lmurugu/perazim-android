package org.perazimchurch.app.ai.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

/** Generic planner behaviour: intent classes, filler removal, phrase fragments and the term bound. Pure Java, no Android. */
public class QueryPlannerTest {

    @Test
    public void quotedPhraseIsAWordOrPhraseIntentWithItsWords() {
        QueryPlan plan = QueryPlanner.plan("\"lamp and oil\"");
        assertEquals(QueryPlan.Intent.WORD_OR_PHRASE, plan.intent);
        assertEquals(Arrays.asList("lamp", "oil"), plan.terms);
        assertTrue(plan.phrases.contains("lamp and oil"));
    }

    @Test
    public void storyQuestionIsAPassageIntentAndDropsRequestFiller() {
        QueryPlan plan = QueryPlanner.plan("where is the story of the lost sheep?");
        assertEquals(QueryPlan.Intent.PASSAGE_OR_STORY, plan.intent);
        assertEquals(Arrays.asList("lost", "sheep"), plan.terms);
        assertTrue(plan.dropped.contains("where"));
        assertTrue(plan.dropped.contains("story"));
    }

    @Test
    public void teachingQuestionIsATopicIntent() {
        QueryPlan plan = QueryPlanner.plan("what does the bible teach about sowing seed?");
        assertEquals(QueryPlan.Intent.TOPIC_OR_CONCEPT, plan.intent);
        assertEquals(Arrays.asList("sowing", "seed"), plan.terms);
    }

    @Test
    public void shortRememberedPhraseIsAWordOrPhraseIntent() {
        QueryPlan plan = QueryPlanner.plan("lamp oil");
        assertEquals(QueryPlan.Intent.WORD_OR_PHRASE, plan.intent);
        assertEquals(Arrays.asList("lamp", "oil"), plan.terms);
        assertTrue(plan.phrases.contains("lamp oil"));
    }

    @Test
    public void fillerOnlyOrBlankQueryIsEmpty() {
        assertEquals(QueryPlan.Intent.EMPTY, QueryPlanner.plan("what is the").intent);
        assertEquals(QueryPlan.Intent.EMPTY, QueryPlanner.plan("   ").intent);
        assertEquals(QueryPlan.Intent.EMPTY, QueryPlanner.plan(null).intent);
        assertFalse(QueryPlanner.plan("what is the").hasTerms());
    }

    @Test
    public void fillerBreaksAdjacencySoPhrasesNeverSpanIt() {
        QueryPlan plan = QueryPlanner.plan("sowing seed on rocky ground");
        assertTrue(plan.phrases.contains("sowing seed"));
        assertTrue(plan.phrases.contains("rocky ground"));
        assertFalse("a filler word must break a phrase fragment", plan.phrases.contains("seed rocky"));
    }

    @Test
    public void termsKeepQuestionOrderAndAreDistinct() {
        QueryPlan plan = QueryPlanner.plan("where do we see wheat and tares and wheat");
        assertEquals(Arrays.asList("wheat", "tares"), plan.terms);
    }

    @Test
    public void possessiveSuffixIsNotAContentTerm() {
        QueryPlan plan = QueryPlanner.plan("Noah's ark");
        assertEquals(Arrays.asList("noah", "ark"), plan.terms);
    }

    @Test
    public void contentTermsAreBounded() {
        QueryPlan plan = QueryPlanner.plan("alpha bravo charlie delta echo foxtrot golf hotel india juliet");
        assertEquals(QueryPlanner.MAX_TERMS, plan.terms.size());
        assertEquals(Collections.singletonList("alpha"), plan.terms.subList(0, 1));
    }
}
