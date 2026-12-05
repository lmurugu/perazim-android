package org.perazimchurch.app.ai.local;

import org.junit.Test;

import java.util.Collections;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class OfflineCitationGrammarTest {
    @Test public void grammarRequiresAnAnswerAndAnExactRetrievedCitation() {
        assertEquals("root ::= answer \"\\n\" citations\n"
                        + "answer ::= [^\\n]{0,119}[.!?]\n"
                        + "citations ::= citation (\" \" citation)?\n"
                        + "citation ::= \"[synthetic-device-source@1: Synthetic location]\"",
                CitationGrammar.build(Collections.singletonList(new CitationGrammar.Citation(
                        "synthetic-device-source", "1", "Synthetic location"))));
    }

    @Test public void grammarRejectsEmptyEvidence() {
        assertThrows(IllegalArgumentException.class,
                () -> CitationGrammar.build(Collections.<CitationGrammar.Citation>emptyList()));
    }

    @Test public void substantiveAnswersReceiveAnExplicitlyBoundedExpandedBudget() {
        String grammar = CitationGrammar.build(Collections.singletonList(new CitationGrammar.Citation(
                "Bible", "KJV", "John 3:16")), 280);
        assertEquals("root ::= answer \"\\n\" citations\n"
                        + "answer ::= [^\\n]{0,279}[.!?]\n"
                        + "citations ::= citation (\" \" citation)?\n"
                        + "citation ::= \"[Bible@KJV: John 3:16]\"",
                grammar);
        assertThrows(IllegalArgumentException.class,
                () -> CitationGrammar.build(Collections.singletonList(new CitationGrammar.Citation(
                        "Bible", "KJV", "John 3:16")), 0));
    }

    @Test public void broadTeachingRequiresTwoDistinctCitations() {
        String grammar = CitationGrammar.build(Arrays.asList(
                new CitationGrammar.Citation("Bible", "KJV", "John 1:1"),
                new CitationGrammar.Citation("Bible", "KJV", "John 1:14"),
                new CitationGrammar.Citation("Bible", "KJV", "Hebrews 1:1")), 280, 2);
        assertTrue(grammar.contains("root ::= answer \"\\n\" citations"));
        assertTrue(grammar.contains("citations ::= citation \" \" citation (\" \" citation)?"));
        assertThrows(IllegalArgumentException.class, () -> CitationGrammar.build(Arrays.asList(
                new CitationGrammar.Citation("Bible", "KJV", "John 1:1"),
                new CitationGrammar.Citation("Bible", "KJV", "John 1:1")), 280, 2));
    }

}
