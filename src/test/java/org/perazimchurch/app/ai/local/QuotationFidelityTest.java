package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

import java.io.File;
import org.junit.BeforeClass;
import org.junit.Test;
import org.perazimchurch.app.ai.library.KjvVerseText;

/**
 * Validator fidelity fixtures, written for this change. Each answer is a new string, not an output of any pipeline run.
 * False accepts (a bad answer must fail with its reason) and false rejects (a correct answer must pass) are both covered.
 */
public class QuotationFidelityTest {
    private static KjvVerseText kjv;

    @BeforeClass
    public static void load() throws Exception {
        kjv = KjvVerseText.fromFiles(new File("src/main/assets/bible/text/KJV.tsv.gz"),
                new File("src/main/assets/bible/kjv_manifest.json"));
    }

    // ---- false rejects: correct answers must pass ----

    @Test
    public void aCorrectWholeVerseQuoteWithAnAttributionPasses() {
        assertNull(QuotationFidelity.check(
                "Romans 8:28 says “And we know that all things work together for good to them that love God, to them who are the called according to his purpose.” This verse speaks of God’s purpose for believers.", kjv));
    }

    @Test
    public void straightQuotesAndCurlyApostropheInTheVerseStillMatch() {
        assertNull(QuotationFidelity.check(
                "Isaiah 62:1 says ... “For Zion's sake will I not hold my peace, and for Jerusalem's sake I will not rest” and it goes on about righteousness.", kjv));
    }

    @Test
    public void aCorrectMarkedPartialPasses() {
        assertNull(QuotationFidelity.check(
                "Philippians 4:6 says ... “let your requests be made known unto God”.", kjv));
    }

    @Test
    public void multipleCorrectCitationsPass() {
        assertNull(QuotationFidelity.check(
                "John 3:16 says “For God so loved the world, that he gave his only begotten Son, that whosoever believeth in him should not perish, but have everlasting life.” Romans 8:28 says “And we know that all things work together for good to them that love God, to them who are the called according to his purpose.”", kjv));
    }

    @Test
    public void aLabelledParaphraseWithItsKeyWordsInTheVersePasses() {
        assertNull(QuotationFidelity.check(
                "Hebrews 11:1 describes faith in other words: it is the substance of things hoped for and the evidence of things not seen.", kjv));
    }

    @Test
    public void aSentenceWithNoReferenceAndNoQuoteIsNotChecked() {
        assertNull(QuotationFidelity.check("Faith is a central theme of the Christian life.", kjv));
    }

    @Test
    public void aMixedCorrectAnswerWithAMarkedPartialParaphraseAndAWholeQuotePasses() {
        assertNull(QuotationFidelity.check(
                "Psalms 23:1 says “The LORD is my shepherd; I shall not want.” Philippians 4:6 says ... “let your requests be made known unto God”. Hebrews 11:1 describes faith in other words: it is the substance of things hoped for and the evidence of things not seen.", kjv));
    }

    @Test
    public void aStandardAbbreviationInTheCitationStillResolves() {
        assertNull(QuotationFidelity.check(
                "Psalm 23:1 says “The LORD is my shepherd; I shall not want.” That is a verse about trust.", kjv));
    }

    // ---- false accepts: bad answers must fail ----

    @Test
    public void analteredWordInsideAQuoteIsAMisquote() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "Romans 8:28 says “And we know that all things work together for good to them that love God, to them who are the called according to his plan.”", kjv));
    }

    @Test
    public void anUnmarkedEllipsisInsideQuotesIsRejected() {
        assertEquals(QuotationFidelity.ELLIPSIS_IN_QUOTE, QuotationFidelity.check(
                "Philippians 4:6 says “Be careful for nothing; but in every thing by prayer... let your requests be made known unto God.”", kjv));
    }

    @Test
    public void aMarkedPartialThatIsNotASubstringIsAMisquote() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "Philippians 4:6 says ... “let your prayers be made known unto God”.", kjv));
    }

    @Test
    public void aFabricatedWordInsideAQuoteIsAMisquote() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "John 3:16 says “For God so loved the whole world, that he gave his only begotten Son, that whosoever believeth in him should not perish, but have everlasting life.”", kjv));
    }

    @Test
    public void anUnclosedQuoteIsRejected() {
        assertEquals(QuotationFidelity.UNCLOSED_QUOTE, QuotationFidelity.check(
                "Psalm 23:1 says “The LORD is my shepherd; I shall not want.", kjv));
    }

    @Test
    public void aCitationMarkerIsReadAsACitationAndNotAsQuoteText() {
        assertNull(QuotationFidelity.check(
                "Psalm 23:1 says “The LORD is my shepherd; I shall not want.” [Bible@KJV: Psalms 23:1]", kjv));
    }

    @Test
    public void aCitationMarkerNamingAMissingVerseIsRejected() {
        assertEquals(QuotationFidelity.REFERENCE_MISSING, QuotationFidelity.check(
                "Psalm 23:1 says “The LORD is my shepherd; I shall not want.” [Bible@KJV: Romans 99:1]", kjv));
    }

    @Test
    public void aSourceLineIsRejected() {
        assertEquals(QuotationFidelity.SOURCE_LINE, QuotationFidelity.check(
                "Psalm 23:1 says “The LORD is my shepherd; I shall not want.” — source: King James Version", kjv));
    }

    @Test
    public void aNonexistentReferenceIsRejected() {
        assertEquals(QuotationFidelity.REFERENCE_MISSING, QuotationFidelity.check(
                "Romans 99:1 says “And we know that all things work together.”", kjv));
    }

    @Test
    public void aQuoteFromADifferentVerseIsAMisquote() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "Psalm 23:1 says “For God so loved the world”.", kjv));
    }

    @Test
    public void oneBadCitationRejectsTheWholeAnswer() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "John 3:16 says “For God so loved the world, that he gave his only begotten Son, that whosoever believeth in him should not perish, but have everlasting life.” Romans 8:28 says “And we know that all things work together for good to them that love God, to them who are the called according to his plan.”", kjv));
    }

    @Test
    public void aClaimWithNoSharedWordsIsKeptWithANoteNotSilentlyDropped() {
        QuotationFidelity.Verdict verdict = QuotationFidelity.verify(
                "Hebrews 11:1 teaches that believers should buy expensive houses in the city.", kjv);
        assertNull(verdict.reason);
        assertTrue(verdict.appendix().startsWith("Not verified:"));
        assertTrue(verdict.appendix().contains("Hebrews 11:1 (KJV)"));
    }

    @Test
    public void aNegationInOneVerseClauseDoesNotNegateTheNextClause() {
        assertNull(QuotationFidelity.check("James 2:14 says faith can save him.", kjv));
    }

    @Test
    public void aStandAloneQuoteWithNoReferenceIsUnattributedAndRejectedWhenNoVerseMatches() {
        assertEquals(QuotationFidelity.UNATTRIBUTED_QUOTE, QuotationFidelity.check(
                "The LORD is my shepherd. Someone once said “the sea is wide and deep”.", kjv));
    }

    // ---- final-mark rule (2 Dec, Levi's choice: ignore final punctuation) ----

    @Test
    public void aFinalMarkDifferenceIsAcceptedAsVerified() {
        assertNull(QuotationFidelity.check(
                "Psalm 23:2 says “He maketh me to lie down in green pastures.”", kjv));
    }

    @Test
    public void aChangedWordWithTheSameFinalMarkIsStillRejected() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "Psalm 23:2 says “He maketh me to lie down in green meadows.”", kjv));
    }

    @Test
    public void aPunctuationChangeInsideTheQuotationIsStillRejected() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "Psalm 23:1 says “The LORD is my shepherd, I shall not want.”", kjv));
    }

    @Test
    public void curlyQuotesAtTheEndOfAQuotationAreHandled() {
        assertNull(QuotationFidelity.check(
                "Isaiah 62:1 says “For Zion’s sake will I not hold my peace”.", kjv));
        assertNull(QuotationFidelity.check(
                "Psalm 23:2 says “He maketh me to lie down in green pastures.”", kjv));
    }

    @Test
    public void anExactFragmentOfTheVerseMatchesAndAnyOtherTextDoesNot() {
        assertTrue(QuotationFidelity.matchesText("Hebrews 11:1", "Hebrews 11:1"));
        assertTrue(QuotationFidelity.matchesText("the sea", "the sea is wide"));
        assertFalse(QuotationFidelity.matchesText("the sea is deep", "the sea is wide"));
        assertFalse(QuotationFidelity.matchesText("", "the sea is wide"));
    }

    @Test
    public void aQuoteFollowedByItsOwnCitationIsAttributedToThatCitation() {
        assertNull(QuotationFidelity.check(
                "God so loved the world that He gave His Son (John 3:16). He loves us first, and our response is faith, as Ephesians 2:8 teaches us plainly, and the verse “For God so loved the world” (John 3:16) shows it.", kjv));
    }

    @Test
    public void aQuoteWithNoCitationOfItsOwnIsCheckedAgainstTheReferenceBeforeIt() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "God so loved the world that He gave His Son (John 3:16). He loves us first, and our response is faith, as Ephesians 2:8 teaches us plainly, and the verse “For God so loved the world” shows it.", kjv));
    }

    // ---- added on 2 Dec (second pass): attribution, misquote after the fix, labelled paraphrase, negation, unverified note ----

    @Test
    public void aMisquoteAfterACorrectCitationIsStillRejected() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "Romans 8:28 says “And we know that all things work together for good to them that love God, to them who are the called according to his purpose.” John 3:16 says “For God so loved the whole world, that he gave his only begotten Son, that whosoever believeth in him should not perish, but have everlasting life.”", kjv));
    }

    @Test
    public void aMisquoteBeforeACorrectCitationIsStillRejected() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "John 3:16 says “For God so loved the whole world, that he gave his only begotten Son, that whosoever believeth in him should not perish, but have everlasting life.” Romans 8:28 says “And we know that all things work together for good to them that love God, to them who are the called according to his purpose.”", kjv));
    }

    @Test
    public void anUnlabelledSynonymInQuotesIsStillAMisquote() {
        assertEquals(QuotationFidelity.MISQUOTE, QuotationFidelity.check(
                "Hebrews 11:1 says “faith is being sure of what we hope for”.", kjv));
    }

    @Test
    public void aLabelledSynonymInQuotesIsAParaphraseNotAMisquoteAndIsShownAsNotVerified() {
        QuotationFidelity.Verdict verdict = QuotationFidelity.verify(
                "Hebrews 11:1 says in other words “faith is being sure of what we hope for”.", kjv);
        assertNull(verdict.reason);
        assertTrue(verdict.appendix().contains("Not verified"));
        assertTrue(verdict.appendix().contains("substance of things hoped for"));
    }

    @Test
    public void aClaimThatDropsANegationIsNotVerifiedAndShownWithItsVerse() {
        QuotationFidelity.Verdict verdict = QuotationFidelity.verify(
                "Hebrews 11:1 says faith is the evidence of things seen.", kjv);
        assertNull(verdict.reason);
        assertTrue(verdict.appendix().startsWith("Not verified:"));
    }

    @Test
    public void aClaimThatNegatesAWordTheVerseAffirmsIsNotVerifiedAndShownWithItsVerse() {
        QuotationFidelity.Verdict verdict = QuotationFidelity.verify(
                "Ephesians 2:9 says salvation is of works.", kjv);
        assertNull(verdict.reason);
        assertTrue(verdict.appendix().startsWith("Not verified:"));
    }

    @Test
    public void aCorrectNegatedClaimIsNotRejectedButIsNotVerifiedBecauseSavedIsNotInTheVerse() {
        QuotationFidelity.Verdict verdict = QuotationFidelity.verify(
                "Ephesians 2:9 says we are saved not of works.", kjv);
        assertNull(verdict.reason);
        assertTrue(verdict.appendix().startsWith("Not verified:"));
    }

    @Test
    public void anUnverifiedClaimIsKeptWithAVisibleNoteShowingTheVerse() {
        QuotationFidelity.Verdict verdict = QuotationFidelity.verify(
                "Hebrews 11:1 describes faith as being sure of what we hope for.", kjv);
        assertNull(verdict.reason);
        assertTrue(verdict.appendix().startsWith("Not verified:"));
        assertTrue(verdict.appendix().contains("Hebrews 11:1 (KJV)"));
        assertTrue(verdict.appendix().contains("substance of things hoped for"));
    }
}
