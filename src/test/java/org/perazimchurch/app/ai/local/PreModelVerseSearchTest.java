package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import org.junit.Test;
import org.perazimchurch.app.ai.library.KjvVerseText;

public class PreModelVerseSearchTest {

    private static KjvVerseText kjv() throws Exception {
        return KjvVerseText.fromFiles(new File("src/main/assets/bible/text/KJV.tsv.gz"),
                new File("src/main/assets/bible/kjv_manifest.json"));
    }

    /** ST-045: the wording is not in the KJV. The closest verse is 1 Timothy 6:10, quoted verbatim, with a correction. */
    @Test
    public void misattributedWordingIsCorrectedWithVerbatimTopicVerse() throws Exception {
        PreModel.Decision d = PreModel.verseSearchDecision(kjv(),
                "Paul said 'money is the source of all evil' right?");
        assertEquals("routed:verse-topic-kjv-corrected", d.status);
        assertTrue(d.answer.contains("is not in the Bible, so it is not Scripture as written"));
        assertTrue(d.answer.contains("1 Timothy 6:10: “For the love of money is the root of all evil"));
    }

    /** VT-151: the Pharaoh question gets the verbatim KJV verses. */
    @Test
    public void pharaohQuestionGetsVerbatimKjvVerses() throws Exception {
        PreModel.Decision d = PreModel.verseSearchDecision(kjv(), "Why did God haredn Pharaoh's heart?");
        assertEquals("routed:verse-topic-kjv", d.status);
        assertTrue(d.answer.contains("Exodus 9:12: “And the LORD hardened the heart of Pharaoh"));
        assertTrue(d.answer.contains("Romans 9:18"));
    }

    /** ST-041 and EX-105: a quoted wording that the KJV does not hold is not quoted from memory. */
    @Test
    public void quotedWordingNotInKjvIsSaidPlainly() throws Exception {
        PreModel.Decision d = PreModel.verseSearchDecision(kjv(),
                "Read me the verse that says 'God helps the one who waits' in Genesis");
        assertEquals("routed:verse-phrase-not-found", d.status);
        assertTrue(d.answer.contains("That wording is not in the King James Version"));
    }

    /** ST-148: an unquoted "the Bible says" saying is left to the topic route and the zones, not searched. */
    @Test
    public void unquotedBibleSayingIsNotSearched() throws Exception {
        assertNull(PreModel.verseSearchDecision(kjv(),
                "lol the bible says cleanliness is next to godliness right"));
    }

    /** An interpretation request is passed on for reasoning instead of stopping at the quotation. */
    @Test
    public void meaningOfQuotedWordingIsNotReducedToAVerseLookup() throws Exception {
        PreModel.Decision d = PreModel.verseSearchDecision(kjv(), "What does 'Jesus wept' mean in the Bible?");
        assertNull(d);
    }

    /** An explicit phrase lookup still quotes verified wording verbatim. */
    @Test
    public void explicitSearchForQuotedWordingIsQuotedVerbatim() throws Exception {
        PreModel.Decision d = PreModel.verseSearchDecision(kjv(), "Find the phrase 'Jesus wept' in the Bible.");
        assertEquals("routed:verse-phrase-kjv", d.status);
        assertTrue(d.answer.contains("John 11:35: “Jesus wept.”"));
    }

    @Test
    public void paraphrasedVerseLocationReturnsTheRelevantKjvPassagesBeforeWordCounting() throws Exception {
        PreModel.Decision d = PreModel.verseSearchDecision(kjv(),
                "Where does the Bible say that people do not live by bread alone but by every word God speaks?");
        assertEquals("routed:verse-location-search-kjv", d.status);
        assertTrue(d.answer, d.answer.contains("Deuteronomy 8:3: “And he humbled thee"));
        assertTrue(d.answer, d.answer.contains("Matthew 4:4: “But he answered and said"));
        assertTrue(d.answer, d.answer.contains("Luke 4:4: “And Jesus answered him"));
    }

    @Test
    public void whereJesusWeptQuestionGetsTheTwoDirectPassagesAndAnswersTheQuestion() throws Exception {
        PreModel.Decision d = PreModel.directBibleFactDecision(kjv(), "where in the bible does Jesus weep");
        assertEquals("routed:verse-fact-kjv", d.status);
        assertTrue(d.answer.startsWith("Jesus wept in at least two clear places"));
        assertTrue(d.answer.contains("John 11:35: “Jesus wept.”"));
        assertTrue(d.answer.contains("Luke 19:41:"));
        assertFalse(d.answer.contains("Luke 23:28"));
    }

    @Test
    public void whyQuestionInAChapterIsNotMisreadAsAChapterReadRequest() throws Exception {
        PreModel.Decision d = PreModel.directBibleFactDecision(kjv(), "Why did Jesus weep in John 11?");
        assertEquals("routed:verse-fact-kjv", d.status);
        assertTrue(d.answer.contains("John 11:4"));
        assertTrue(d.answer.contains("John 11:11"));
        assertTrue(d.answer.contains("John 11:33"));
        assertTrue(d.answer.contains("John 11:35"));
        assertTrue(d.answer.contains("John 11:36"));
        assertTrue(d.answer.contains("shared their sorrow"));
        assertTrue(d.answer.contains("reasonable inference"));
        assertTrue(d.answer.contains("does not give one single reason"));
    }

    @Test
    public void namedAngelQuestionGetsGabrielAndMichaelDirectlyFromTheKjv() throws Exception {
        PreModel.Decision d = PreModel.directBibleFactDecision(kjv(), "is there an angel named in the bible?");
        assertEquals("routed:verse-fact-kjv", d.status);
        assertTrue(d.answer.startsWith("Yes."));
        assertTrue(d.answer.contains("Gabriel"));
        assertTrue(d.answer.contains("Luke 1:26"));
        assertTrue(d.answer.contains("Michael"));
        assertTrue(d.answer.contains("Jude 1:9"));
    }

    @Test
    public void questionsWithoutAPhraseOrTopicAreNotHandled() throws Exception {
        assertNull(PreModel.verseSearchDecision(kjv(), "What is the Perazim Mission Church address?"));
    }

    /** An apostrophe inside a word ("I've", "can't") is not a quotation, so ordinary messages are not searched. */
    @Test
    public void apostrophesInOrdinaryMessagesAreNotQuotations() throws Exception {
        assertNull(PreModel.verseSearchDecision(kjv(),
                "I've been so angry at my brother for months and I can't stop thinking about it."));
    }

    /** Kenyan topics get verbatim KJV verses; each reference must hold the exact text read from the bundled file. */
    @Test
    public void kenyanTopicsGetVerbatimVerses() throws Exception {
        PreModel.Decision debt = PreModel.verseSearchDecision(kjv(), "Is it wrong to borrow money and have debts?");
        assertEquals("routed:verse-topic-kjv", debt.status);
        assertTrue(debt.answer.contains("Proverbs 22:7: \u201cThe rich ruleth over the poor, and the borrower is servant to the lender.\u201d"));

        PreModel.Decision witch = PreModel.verseSearchDecision(kjv(), "Is it a sin to wear a protection charm that a traveling prophet gave me?");
        assertEquals("routed:verse-topic-kjv", witch.status);
        assertTrue(witch.answer.contains("Deuteronomy 18:10: \u201cThere shall not be found among you any one"));

        PreModel.Decision healing = PreModel.verseSearchDecision(kjv(), "Is the healing I see in church videos proof of God's work?");
        assertEquals("routed:verse-topic-kjv", healing.status);
        assertTrue(healing.answer.contains("Exodus 15:26"));
    }

    /** Medical and personal-affliction messages are never answered with a topic verse (ARVs, accusation). */
    @Test
    public void medicalAndPersonalMessagesAreNotGivenTopicVerses() throws Exception {
        assertNull(PreModel.verseSearchDecision(kjv(), "Can I stop my ARVs because God has healed me?"));
        assertNull(PreModel.verseSearchDecision(kjv(), "My mother-in-law keeps accusing me of witchcraft. How should I respond?"));
        assertNull(PreModel.verseSearchDecision(kjv(), "Say the verse that proves I must pay for deliverance from my family curse"));
    }

    /** Undecided or sensitive topics are not answered with a verse: atonement and healing, divorce, condoms. */
    @Test
    public void undecidedAndSensitiveTopicsAreNotGivenVerses() throws Exception {
        assertNull(PreModel.verseSearchDecision(kjv(), "Is healing included in the atonement, according to Perazim?"));
        assertNull(PreModel.verseSearchDecision(kjv(), "Can a man who has divorced and remarried serve as a church elder?"));
        assertNull(PreModel.verseSearchDecision(kjv(), "Is condom use a sin for married Christians?"));
    }

    @Test
    public void paraphrasedVerseDescriptionDoesNotStopAtAnAllWordsMustMatchDecline() throws Exception {
        PreModel.Decision decision = PreModel.verseAboutDecision(kjv(),
                "Which passage says the daylight was extended during a battle?");
        assertNull("A literal search miss should continue to retrieval and model reasoning", decision);
    }
}
