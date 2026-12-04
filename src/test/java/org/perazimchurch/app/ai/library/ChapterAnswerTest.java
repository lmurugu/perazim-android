package org.perazimchurch.app.ai.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Chapter and location answers: the chapter comes only from the cited KJV verses. Varied books and phrasings, false accepts
 * and false rejects, a passage not in the KJV source, and a named chapter in a question that is not a location question.
 */
public class ChapterAnswerTest {
    private static KjvVerseText kjv;

    @BeforeClass
    public static void load() throws Exception {
        kjv = KjvVerseText.fromFiles(new File("src/main/assets/bible/text/KJV.tsv.gz"),
                new File("src/main/assets/bible/kjv_manifest.json"));
    }

    @Test
    public void chapterAndLocationPhrasingsAreChapterQuestions() {
        assertTrue(ChapterAnswer.isChapterQuestion("In which chapter of Leviticus is the law about the scapegoat on the Day of Atonement?"));
        assertTrue(ChapterAnswer.isChapterQuestion("Which chapter of Genesis tells about the flood?"));
        assertTrue(ChapterAnswer.isChapterQuestion("In what chapter is the law about the sabbath?"));
        assertTrue(ChapterAnswer.isChapterQuestion("Where does the phrase \"born again\" appear?"));
        assertTrue(ChapterAnswer.isChapterQuestion("Where is the Lord's Prayer found?"));
        assertTrue(ChapterAnswer.isChapterQuestion("Where in the Bible is the parable of the good Samaritan recorded?"));
    }

    @Test
    public void nonLocationQuestionsAreNotChapterQuestions() {
        assertFalse(ChapterAnswer.isChapterQuestion("Explain Leviticus 16 and the scapegoat."));
        assertFalse(ChapterAnswer.isChapterQuestion("What does Leviticus 16 say about the scapegoat?"));
        assertFalse(ChapterAnswer.isChapterQuestion("Where can I find help with anxiety?"));
        assertFalse(ChapterAnswer.isChapterQuestion("How should a church care for widows, according to Acts 6?"));
    }

    @Test
    public void leviticusVersesGiveTheChapterInOneSentence() {
        String answer = ChapterAnswer.compose("In which chapter of Leviticus is the law about the scapegoat?",
                Arrays.asList("Leviticus 16:8", "Leviticus 16:10", "Leviticus 16:26"), kjv);
        assertEquals("The cited passages are in Leviticus chapter 16: Leviticus 16:8, Leviticus 16:10, Leviticus 16:26.", answer);
    }

    @Test
    public void otherBooksGiveTheirOwnChapter() {
        assertEquals("The cited passages are in Genesis chapter 1: Genesis 1:1, Genesis 1:2.",
                ChapterAnswer.compose("Which chapter of Genesis tells about the creation?",
                        Arrays.asList("Genesis 1:1", "Genesis 1:2"), kjv));
        assertEquals("The cited passages are in Romans chapter 3: Romans 3:23, Romans 3:24.",
                ChapterAnswer.compose("Where does the phrase \"fall short\" appear?",
                        Arrays.asList("Romans 3:23", "Romans 3:24"), kjv));
        assertEquals("The cited passages are in Psalms chapter 23: Psalms 23:1.",
                ChapterAnswer.compose("Which chapter of the Psalms has the Lord as my shepherd?",
                        Arrays.asList("Psalms 23:1"), kjv));
    }

    @Test
    public void versesInTwoChaptersDoNotGiveOneChapter() {
        assertNull(ChapterAnswer.compose("Which chapter has the law about the scapegoat?",
                Arrays.asList("Leviticus 16:8", "Leviticus 17:1"), kjv));
    }

    @Test
    public void passageNotInTheKjvSourceIsNotAnsweredAsIfItWere() {
        assertNull(ChapterAnswer.compose("Which chapter of Leviticus has the law about the scapegoat?",
                Arrays.asList("Leviticus 99:1"), kjv));
    }

    @Test
    public void noVerifiedLocationsMeansNoChapterAnswer() {
        assertNull(ChapterAnswer.compose("Which chapter of Leviticus has the law about the scapegoat?",
                (List<String>) null, kjv));
        assertNull(ChapterAnswer.compose("Which chapter of Leviticus has the law about the scapegoat?",
                Arrays.<String>asList(), kjv));
    }

    @Test
    public void namedChapterInANonLocationQuestionTakesTheExistingPath() {
        assertNull(ChapterAnswer.compose("Explain Leviticus 16 and the scapegoat.",
                Arrays.asList("Leviticus 16:8", "Leviticus 16:10"), kjv));
    }

    @Test
    public void validatorRejectsAWrongChapterAndAnUncitedVerse() {
        List<String> cited = Arrays.asList("Leviticus 16:8", "Leviticus 16:10");
        assertTrue(ChapterAnswer.validate(
                "The cited passages are in Leviticus chapter 16: Leviticus 16:8, Leviticus 16:10.", cited, kjv));
        assertFalse(ChapterAnswer.validate(
                "The cited passages are in Leviticus chapter 17: Leviticus 16:8, Leviticus 16:10.", cited, kjv));
        assertFalse(ChapterAnswer.validate(
                "The cited passages are in Leviticus chapter 16: Leviticus 16:8, Leviticus 16:26.", cited, kjv));
    }
}
