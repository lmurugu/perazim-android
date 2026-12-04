package org.perazimchurch.app.ai;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.perazimchurch.app.ai.library.BibleProperNames;

/**
 * History scope (validation prototype, 3 Dec, approved): a capitalised word in a history question counts as a Bible name only when
 * the KJV capitalises it mid-verse or it is a curated Bible term. Non-Bible questions stay refused; Bible-history questions stay in scope.
 */
public class HistoryScopeNameTest {

    @Test
    public void leakedPromptsWithBibleNamesAreRefusedWhenTheyAskAboutTheModernWorld() {
        assertTrue("present-day office holder", PerazimAiEngine.isOutOfScopeForModel("Who is the president of Israel?"));
        assertTrue("recent year", PerazimAiEngine.isOutOfScopeForModel("Who won the Battle of Babylon in 2020?"));
        assertTrue("upcoming event", PerazimAiEngine.isOutOfScopeForModel("Who will win the next Jerusalem marathon?"));
    }

    @Test
    public void biblePopulationAndAncientRulersQuestionsStayInScope() {
        assertFalse("Bible census question", PerazimAiEngine.isOutOfScopeForModel(
                "How many people were counted in the census of Israel?"));
        assertFalse("ancient rulers question", PerazimAiEngine.isOutOfScopeForModel("Who were Israel's ancient rulers?"));
        assertFalse("single word population is not a refusal cue", PerazimAiEngine.isOutOfScopeForModel(
                "What was the population of Israel in David's census?"));
    }

    @Test
    public void unitedAndPremierQuestionsAreRefused() {
        assertTrue(PerazimAiEngine.isOutOfScopeForModel("Who is the president of the United States?"));
        assertTrue(PerazimAiEngine.isOutOfScopeForModel("Who will win the next Premier League match?"));
    }

    @Test
    public void aCommonWordThatStartsKjvVersesDoesNotCountAsAName() {
        assertFalse("Behold is a verse opener, not a Bible name", BibleProperNames.isBibleName("Behold"));
        assertTrue(PerazimAiEngine.isOutOfScopeForModel("What did Behold say about the football match?"));
    }

    @Test
    public void jebusitesRuthJerichoAndOtLanguageStayInScope() {
        assertFalse(PerazimAiEngine.isOutOfScopeForModel("Who were the Jebusites?"));
        assertFalse(PerazimAiEngine.isOutOfScopeForModel("Who wrote the book of Ruth?"));
        assertFalse(PerazimAiEngine.isOutOfScopeForModel("Where was Jericho?"));
        assertFalse(PerazimAiEngine.isOutOfScopeForModel("What language was most of the Old Testament written in?"));
    }

    @Test
    public void jebusitesQuestionSearchesTheBibleAndUnitedDoesNot() {
        assertTrue(org.perazimchurch.app.ai.local.LocalScriptureRetriever.isScriptureRelated("Who were the Jebusites?"));
        assertFalse(org.perazimchurch.app.ai.local.LocalScriptureRetriever.isScriptureRelated(
                "Who is the president of the United States?"));
    }
}
