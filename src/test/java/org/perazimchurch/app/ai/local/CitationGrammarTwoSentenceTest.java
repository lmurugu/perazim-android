package org.perazimchurch.app.ai.local;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure checks for the context-question grammar. The one-sentence grammar must stay byte-identical. The two-sentence
 * grammar must keep each sentence body within K characters, where K = (budget - 1) / 2 includes the terminal
 * punctuation, and must accept only answers the validator counts as exactly two sentences. The grammar fixes shape
 * and length only; the exact-KJV validator still checks wording.
 */
public class CitationGrammarTwoSentenceTest {
    private static final List<CitationGrammar.Citation> CITED = Arrays.asList(
            new CitationGrammar.Citation("Bible", "KJV", "Romans 8:28"),
            new CitationGrammar.Citation("Bible", "KJV", "Romans 8:29"));

    private static final String CITATIONS = "citations ::= citation \" \" citation (\" \" citation)?\n"
            + "citation ::= \"[Bible@KJV: Romans 8:28]\" | \"[Bible@KJV: Romans 8:29]\"";

    /** Grammar text for one prose character: anything except terminal punctuation, newline and quotation marks. */
    private static final String GRAMMAR_PLAIN = "[^.!?\\n\u201C\u201D\\\"]";

    /** The same character class as a Java regular expression. */
    private static final String REGEX_PLAIN = "[^.!?\\n\u201C\u201D\"]";

    /** The validator's rules, copied from OwnKnowledge.sentenceCount and its QUOTED pattern. */
    private static final Pattern VALIDATOR_CITATION = Pattern.compile("(?i)\\[Bible@KJV: [^\\]]+\\]");
    private static final Pattern VALIDATOR_QUOTED = Pattern.compile("[\u201C\"]([^\u201D\"]{1,400})[\u201D\"]");
    private static final Pattern VALIDATOR_BOUNDARY = Pattern.compile("[.!?]+(?=\\s|$)");

    /** Prose characters used by the random generator. None is terminal punctuation or a quotation mark. */
    private static final String PROSE = "abcdefghijklmnopqrstuvwxyz ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789,;:'-()";

    /** One budget: K characters per sentence, one quotation of at most `quote` characters, prose before and after it. */
    private static final class Budget {
        final int budget;
        final int k;
        final int quote;
        final int before;
        final int after;
        final Pattern body;
        final Pattern answer;

        Budget(int budget, int k, int quote, int before, int after) {
            this.budget = budget;
            this.k = k;
            this.quote = quote;
            this.before = before;
            this.after = after;
            String bodyRegex = "(?:" + REGEX_PLAIN + "{1," + (k - 1) + "}[.!?]"
                    + "|" + REGEX_PLAIN + "{0," + before + "}"
                    + "(?:\u201C" + REGEX_PLAIN + "{1," + quote + "}\u201D|\"" + REGEX_PLAIN + "{1," + quote + "}\")"
                    + REGEX_PLAIN + "{0," + after + "}[.!?])";
            this.body = Pattern.compile(bodyRegex);
            this.answer = Pattern.compile(bodyRegex + " " + bodyRegex);
        }
    }

    /** Budget 250: K = 124 per sentence; quotation up to 60; prose up to 30 before and 31 after. */
    private static final Budget AT_250 = new Budget(250, 124, 60, 30, 31);

    /** Budget 300: K = 149 per sentence; quotation up to 60; prose up to 43 before and 43 after. */
    private static final Budget AT_300 = new Budget(300, 149, 60, 43, 43);

    private static final String[] CURLY = {"\u201C", "\u201D"};
    private static final String[] STRAIGHT = {"\"", "\""};

    @Test
    public void oneSentenceGrammarIsUnchanged() {
        String expected = "root ::= answer \"\\n\" citations\n"
                + "answer ::= [^\\n]{0,249}[.!?]\n" + CITATIONS;
        assertEquals(expected, CitationGrammar.build(CITED, 250, 2));
        assertEquals(expected, CitationGrammar.build(CITED, 250, 2, false));
    }

    @Test
    public void twoSentenceGrammarAt250IsTheExactBoundedRule() {
        String expected = "root ::= answer \"\\n\" citations\n"
                + "answer ::= sentence \" \" sentence\n"
                + "sentence ::= plain | quoted\n"
                + "plain ::= " + GRAMMAR_PLAIN + "{1,123} [.!?]\n"
                + "quoted ::= " + GRAMMAR_PLAIN + "{0,30} quote " + GRAMMAR_PLAIN + "{0,31} [.!?]\n"
                + "quote ::= \"\u201C\" " + GRAMMAR_PLAIN + "{1,60} \"\u201D\" | \"\\\"\" "
                + GRAMMAR_PLAIN + "{1,60} \"\\\"\"\n"
                + CITATIONS;
        assertEquals(expected, CitationGrammar.build(CITED, 250, 2, true));
    }

    @Test
    public void twoSentenceGrammarIsCappedAt300Characters() {
        String expected = "root ::= answer \"\\n\" citations\n"
                + "answer ::= sentence \" \" sentence\n"
                + "sentence ::= plain | quoted\n"
                + "plain ::= " + GRAMMAR_PLAIN + "{1,148} [.!?]\n"
                + "quoted ::= " + GRAMMAR_PLAIN + "{0,43} quote " + GRAMMAR_PLAIN + "{0,43} [.!?]\n"
                + "quote ::= \"\u201C\" " + GRAMMAR_PLAIN + "{1,60} \"\u201D\" | \"\\\"\" "
                + GRAMMAR_PLAIN + "{1,60} \"\\\"\"\n"
                + CITATIONS;
        assertEquals(expected, CitationGrammar.build(CITED, 480, 2, true));
        assertEquals(expected, CitationGrammar.build(CITED, 300, 2, true));
    }

    @Test
    public void aSmallBudgetLeavesNoRoomForAQuotationSoOnlyPlainTextIsAllowed() {
        String expected = "root ::= answer \"\\n\" citations\n"
                + "answer ::= sentence \" \" sentence\n"
                + "sentence ::= plain\n"
                + "plain ::= " + GRAMMAR_PLAIN + "{1,6} [.!?]\n"
                + CITATIONS;
        assertEquals(expected, CitationGrammar.build(CITED, 16, 2, true));
    }

    @Test(expected = IllegalArgumentException.class)
    public void aBudgetTooSmallForTwoSentencesIsRejected() {
        CitationGrammar.build(CITED, 4, 2, true);
    }

    @Test
    public void worstCaseQuotedBodiesFitTheSentenceBoundForBothQuoteStyles() {
        for (Budget b : new Budget[] {AT_250, AT_300}) {
            for (String[] marks : new String[][] {CURLY, STRAIGHT}) {
                String body = quotedBody(b, b.before, b.quote, b.after, marks);
                assertEquals(b.k, body.length());
                assertTrue(body, b.body.matcher(body).matches());
                String answer = body + " " + body;
                assertTrue(answer, answer.length() <= b.budget);
                assertTrue(answer, b.answer.matcher(answer).matches());
                assertEquals(answer, 2, validatorSentenceCount(answer));
            }
        }
    }

    @Test
    public void worstCasePlainBodiesFitTheSentenceBound() {
        for (Budget b : new Budget[] {AT_250, AT_300}) {
            String body = repeat('a', b.k - 1) + ".";
            assertEquals(b.k, body.length());
            assertTrue(body, b.body.matcher(body).matches());
            String answer = body + " " + body;
            assertTrue(answer, answer.length() <= b.budget);
            assertEquals(answer, 2, validatorSentenceCount(answer));
        }
    }

    @Test
    public void oneCharacterOverAnyLimitIsRejectedAndOneUnderIsAccepted() {
        for (Budget b : new Budget[] {AT_250, AT_300}) {
            assertTrue(b.body.matcher(repeat('a', b.k - 1) + ".").matches());
            assertFalse(b.body.matcher(repeat('a', b.k) + ".").matches());
            for (String[] marks : new String[][] {CURLY, STRAIGHT}) {
                assertTrue(b.body.matcher(quotedBody(b, b.before - 1, b.quote, b.after, marks)).matches());
                assertFalse(b.body.matcher(quotedBody(b, b.before + 1, b.quote, b.after, marks)).matches());
                assertTrue(b.body.matcher(quotedBody(b, b.before, b.quote - 1, b.after, marks)).matches());
                assertFalse(b.body.matcher(quotedBody(b, b.before, b.quote + 1, b.after, marks)).matches());
                assertTrue(b.body.matcher(quotedBody(b, b.before, b.quote, b.after - 1, marks)).matches());
                assertFalse(b.body.matcher(quotedBody(b, b.before, b.quote, b.after + 1, marks)).matches());
            }
        }
    }

    @Test
    public void insertingAnyCharacterIntoAMaximalBodyIsRejected() {
        for (Budget b : new Budget[] {AT_250, AT_300}) {
            List<String> maximal = Arrays.asList(
                    repeat('a', b.k - 1) + ".",
                    quotedBody(b, b.before, b.quote, b.after, CURLY),
                    quotedBody(b, b.before, b.quote, b.after, STRAIGHT));
            for (String body : maximal) {
                for (int at = 0; at <= body.length(); at++) {
                    String grown = body.substring(0, at) + "x" + body.substring(at);
                    assertFalse(grown, b.body.matcher(grown).matches());
                }
            }
        }
    }

    @Test
    public void balancedQuotationsAreAcceptedAndCountedAsTwoSentences() {
        String[] accepted = {
            "Paul calls it \u201Cgrace\u201D in this passage. The next verse explains the gift of faith.",
            "The text says \"faith\" is a gift. Paul explains it in plain words.",
            "Paul ends the thought with \u201Cfaith\u201D. The second verse adds the reason.",
        };
        for (String answer : accepted) {
            assertTrue(answer, AT_250.answer.matcher(answer).matches());
            assertEquals(answer, 2, validatorSentenceCount(answer));
        }
    }

    @Test
    public void malformedQuotationsAndExtraSentencesAreRejectedByTheGrammar() {
        String[] malformed = {
            "He says \u201Cgrace. It is free.",
            "He says \u201Cgrace\" here. It is free.",
            "Paul says \u201Ca \u201Cb\u201D c\u201D. It is free.",
            "Jesus said, \u201CAsk. Receive.\u201D Grace is free.",
            "He says \u201C" + repeat('a', 61) + "\u201D. It is free.",
            "One point here. Second point here. Third point here.",
        };
        for (String answer : malformed) {
            assertFalse(answer, AT_250.answer.matcher(answer).matches());
        }
    }

    @Test
    public void unverifiedQuotationsPassTheGrammarBecauseOnlyTheValidatorChecksWording() {
        // OwnKnowledgeTest.acceptsOnlyReplyThatPassesReferenceAndQuoteChecks rejects non-KJV wording.
        assertTrue(AT_250.answer.matcher(
                "The passage says \u201Call things are new\u201D. It is a promise from God.").matches());
    }

    @Test
    public void aSentenceOneCharacterLongerThanItsShareOfTheBudgetIsRejected() {
        assertTrue(AT_250.answer.matcher(repeat('a', 123) + ". Short second sentence.").matches());
        assertFalse(AT_250.answer.matcher(repeat('a', 124) + ". Short second sentence.").matches());
    }

    @Test
    public void seededRandomAnswersStayWithinTheBudgetAndCountAsTwoSentences() {
        Random random = new Random(20261201L);
        for (int i = 0; i < 4000; i++) {
            Budget b = (i % 2 == 0) ? AT_250 : AT_300;
            String[] marks = ((i / 2) % 2 == 0) ? CURLY : STRAIGHT;
            String first = randomSentence(random, b, marks);
            String second = randomSentence(random, b, marks);
            String answer = first + " " + second;
            assertTrue(answer, b.answer.matcher(answer).matches());
            assertTrue(first, first.length() <= b.k);
            assertTrue(second, second.length() <= b.k);
            assertTrue(answer, answer.length() <= b.budget);
            assertEquals(answer, 2, validatorSentenceCount(answer));
        }
    }

    private static String randomSentence(Random random, Budget b, String[] marks) {
        if (random.nextBoolean()) {
            return randomRun(random, 1, b.k - 1) + ".";
        }
        return randomRun(random, 0, b.before) + marks[0] + randomRun(random, 1, b.quote) + marks[1]
                + randomRun(random, 0, b.after) + ".";
    }

    private static String randomRun(Random random, int min, int max) {
        int n = min + random.nextInt(max - min + 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(PROSE.charAt(random.nextInt(PROSE.length())));
        }
        return sb.toString();
    }

    private static String quotedBody(Budget b, int before, int quote, int after, String[] marks) {
        return repeat('b', before) + marks[0] + repeat('a', quote) + marks[1] + repeat('c', after) + ".";
    }

    private static int validatorSentenceCount(String text) {
        String withoutCitations = VALIDATOR_CITATION.matcher(text).replaceAll(" ").trim();
        String withoutQuotes = VALIDATOR_QUOTED.matcher(withoutCitations).replaceAll(" ");
        Matcher boundaries = VALIDATOR_BOUNDARY.matcher(withoutQuotes);
        int count = 0;
        while (boundaries.find()) {
            count++;
        }
        return count;
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}
