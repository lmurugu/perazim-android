package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Pure JVM coverage for the fail-closed knowledge header wording across build types. */
public class KnowledgeStatusTextTest {
    @Test
    public void validationKeepsItsExistingMissingKeyStatus() {
        assertEquals("Approved library + KJV (no signed package)",
                KnowledgeStatusText.missingTrustedKey("validation"));
    }

    @Test
    public void debugAndReleaseNameTheMissingKeyWithoutPretendingKnowledgeIsSigned() {
        String expected = "approved library and KJV only · no signed knowledge key in this build";
        assertEquals(expected, KnowledgeStatusText.missingTrustedKey("debug"));
        assertEquals(expected, KnowledgeStatusText.missingTrustedKey("release"));
    }
}
