package org.perazimchurch.app.ai.guide;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import org.junit.Test;

/**
 * SelfCheck checks short quotations too, so the guide path matches the scripture path (2026-12-01).
 */
public class SelfCheckShortQuoteTest {

    private static final String EVIDENCE = "Be still, and know that I am God.";

    // Rule: a short quotation that is verbatim in the shown evidence is kept.
    @Test
    public void verbatimShortQuotationIsKept() {
        SelfCheck.Result r = SelfCheck.check("Psalm 46:10 says “be still” [kjv@v1: Psalm 46:10].",
                Collections.singletonList(EVIDENCE), false);
        assertTrue(r.answer.contains("be still"));
        assertFalse(r.issues.contains(SelfCheck.ISSUE_QUOTE));
    }

    // Rule: a two-word quotation not in the evidence is replaced, not waved through.
    @Test
    public void unverifiedTwoWordQuotationIsReplaced() {
        SelfCheck.Result r = SelfCheck.check("The text says “grace alone” in Ephesians 2:8.",
                Collections.singletonList(EVIDENCE), false);
        assertTrue(r.answer.contains(SelfCheck.UNVERIFIED_QUOTE));
        assertTrue(r.issues.contains(SelfCheck.ISSUE_QUOTE));
    }

    // Rule: a three-word quotation not in the evidence is replaced.
    @Test
    public void unverifiedThreeWordQuotationIsReplaced() {
        SelfCheck.Result r = SelfCheck.check("The text says “love of God” here.",
                Collections.singletonList(EVIDENCE), false);
        assertTrue(r.answer.contains(SelfCheck.UNVERIFIED_QUOTE));
        assertTrue(r.issues.contains(SelfCheck.ISSUE_QUOTE));
    }

    // Rule: a straight apostrophe matches curly evidence (the guide already normalises apostrophes).
    @Test
    public void straightApostropheQuotationMatchesCurlyEvidence() {
        SelfCheck.Result r = SelfCheck.check("Malachi 3:6 says “God doesn't change at all” [kjv@v1: Malachi 3:6].",
                Collections.singletonList("God doesn’t change at all."), false);
        assertFalse(r.issues.contains(SelfCheck.ISSUE_QUOTE));
        assertTrue(r.answer.contains("God doesn't change at all"));
    }
}
