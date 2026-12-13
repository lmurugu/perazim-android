package org.perazimchurch.app.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Pure JVM tests for the generic bare Strong's-code route; no Android runtime or app assets are needed. */
public class BareStrongsCodeTest {

    @Test
    public void acceptsShortCodeQuestionsForBothLanguagesAndCurlyApostrophe() {
        assertEquals("H6934", BareStrongsCode.parse("What's H6934"));
        assertEquals("H6934", BareStrongsCode.parse("What’s h6934?"));
        assertEquals("G26", BareStrongsCode.parse("What is G26?"));
        assertEquals("G3056", BareStrongsCode.parse("Define g3056."));
        assertEquals("H120", BareStrongsCode.parse("Meaning of H120"));
        assertEquals("G26", BareStrongsCode.parse("What does G26 mean?"));
        assertEquals("H6934", BareStrongsCode.parse("H6934"));
    }

    @Test
    public void rejectsSentencesThatMerelyContainACode() {
        assertNull(BareStrongsCode.parse("Read Psalm G1 aloud"));
        assertNull(BareStrongsCode.parse("I found H6934 in my notes."));
        assertNull(BareStrongsCode.parse("Please explain H6934 in context."));
        assertNull(BareStrongsCode.parse("What's H99999?"));
        assertNull(BareStrongsCode.parse("What's H999999?"));
        assertNull(BareStrongsCode.parse("What's H6934 and G26?"));
        assertNull(BareStrongsCode.parse(null));
    }
}
