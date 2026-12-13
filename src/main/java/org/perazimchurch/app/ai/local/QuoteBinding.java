package org.perazimchurch.app.ai.local;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Binds each quotation to the verses cited in its own sentence (citation-binding fix, 2026-12-01).
 *
 * <p>Pure Java with no Android dependencies, so it can be unit-tested without Robolectric. A quotation is checked only
 * against the verse texts whose references sit in the same sentence, not against every verse cited in the answer.
 * Quoted spans are masked when sentence boundaries are found, so punctuation inside quoted Scripture does not split a
 * sentence. A citation block written directly after the sentence's end punctuation belongs to that sentence.
 *
 * <p>An empty result means the quotation's sentence cites no verse. The caller must treat that as a failed check.
 */
final class QuoteBinding {
    /** A bracketed citation block, as the answer format writes it. */
    private static final String BRACKET_REF = "\\[Bible@KJV: [^\\]]+\\]";
    /** A parenthesised reference such as (John 3:16). */
    private static final String PAREN_REF = "\\((?:[1-3] )?[A-Z][a-z]+(?: (?:of )?[A-Z][a-z]+)*\\s\\d{1,3}:\\d{1,3}(?:[-–]\\d{1,3})?\\)";
    /** Citation directly after a sentence-final quotation: an optional joining word or comma, then a reference. */
    private static final Pattern CITATION_ITEM = Pattern.compile(
            "[ \\t]*(?:(?:and|or|[,;])[ \\t]+)?(?:" + BRACKET_REF + "|" + PAREN_REF + ")");
    /** Citation block written after sentence punctuation that is outside the quotation. */
    private static final Pattern CITATION_BLOCK = Pattern.compile("\\s*" + BRACKET_REF);

    private QuoteBinding() {}

    /**
     * Returns the verse texts cited in the sentence that contains one quotation, in citation order.
     *
     * <p>Two kinds of quotation are distinguished. A quotation whose last character before the closing mark is sentence
     * punctuation (for example "...water.") ends its sentence at the closing mark. Only citations written directly after
     * it belong to that quotation. A quotation without final punctuation is part of a longer sentence, so the sentence
     * runs on to the next boundary outside every quotation.
     *
     * @param text         the complete answer text
     * @param quotePattern the pattern that finds quotations in {@code text}
     * @param quoteStart   start index of the quotation match in {@code text}
     * @param quoteEnd     end index (exclusive) of the quotation match in {@code text}
     * @param refStarts    for each cited verse, the index in {@code text} where its reference begins
     * @param verseTexts   for each cited verse, its text; parallel to {@code refStarts}
     */
    static List<String> attachedVerseTexts(String text, Pattern quotePattern, int quoteStart, int quoteEnd,
                                           List<Integer> refStarts, List<String> verseTexts) {
        List<String> attached = new ArrayList<>();
        if (text == null || quotePattern == null || refStarts.isEmpty()) return attached;
        boolean[] quoted = new boolean[text.length()];
        Matcher spans = quotePattern.matcher(text);
        while (spans.find()) {
            for (int i = spans.start(); i < spans.end(); i++) quoted[i] = true;
        }
        int start = 0;
        for (int i = quoteStart - 1; i >= 0; i--) {
            if (!quoted[i] && isBoundary(text, i)) {
                start = i + 1;
                break;
            }
        }
        int end;
        if (endsWithSentencePunctuation(text, quoteStart, quoteEnd)) {
            end = absorbCitationItems(text, quoteEnd);
        } else {
            end = text.length();
            for (int i = quoteEnd; i < text.length(); i++) {
                if (!quoted[i] && isBoundary(text, i)) {
                    end = i + 1;
                    break;
                }
            }
            end = absorbCitationBlocks(text, end);
        }
        for (int k = 0; k < refStarts.size(); k++) {
            int at = refStarts.get(k);
            if (at >= start && at < end) attached.add(verseTexts.get(k));
        }
        return attached;
    }

    /** True when the quotation's last character before its closing mark is . ! or ?. */
    private static boolean endsWithSentencePunctuation(String text, int quoteStart, int quoteEnd) {
        for (int i = quoteEnd - 2; i > quoteStart; i--) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) continue;
            return c == '.' || c == '!' || c == '?';
        }
        return false;
    }

    /** A line break, or sentence punctuation followed by whitespace or the end of the text. */
    private static boolean isBoundary(String text, int i) {
        char c = text.charAt(i);
        if (c == '\n') return true;
        if (c != '.' && c != '!' && c != '?') return false;
        return i + 1 == text.length() || Character.isWhitespace(text.charAt(i + 1));
    }

    /** Moves the end past citations that follow a sentence-final quotation on the same line. */
    private static int absorbCitationItems(String text, int from) {
        Matcher item = CITATION_ITEM.matcher(text);
        int at = from;
        while (at < text.length()) {
            item.region(at, text.length());
            if (!item.lookingAt()) break;
            at = item.end();
        }
        return at;
    }

    /**
     * Returns the verse texts cited in the sentence that contains an unquoted span of prose, such as a speaker claim.
     *
     * <p>The sentence runs from the previous boundary outside every quotation to the next one. A citation block written
     * directly after that boundary belongs to the sentence. Used where a claim must be supported by a verse cited in its
     * own sentence, not by any verse cited elsewhere in the answer.
     */
    static List<String> sentenceVerseTexts(String text, Pattern quotePattern, int spanStart, int spanEnd,
                                           List<Integer> refStarts, List<String> verseTexts) {
        List<String> attached = new ArrayList<>();
        if (text == null || quotePattern == null || refStarts.isEmpty()) return attached;
        boolean[] quoted = new boolean[text.length()];
        Matcher spans = quotePattern.matcher(text);
        while (spans.find()) {
            for (int i = spans.start(); i < spans.end(); i++) quoted[i] = true;
        }
        int start = 0;
        for (int i = spanStart - 1; i >= 0; i--) {
            if (!quoted[i] && isBoundary(text, i)) {
                start = i + 1;
                break;
            }
        }
        int end = text.length();
        for (int i = spanEnd; i < text.length(); i++) {
            if (!quoted[i] && isBoundary(text, i)) {
                end = i + 1;
                break;
            }
        }
        end = absorbCitationBlocks(text, end);
        for (int k = 0; k < refStarts.size(); k++) {
            int at = refStarts.get(k);
            if (at >= start && at < end) attached.add(verseTexts.get(k));
        }
        return attached;
    }

    /** Moves the end past any citation blocks written immediately after sentence punctuation. */
    private static int absorbCitationBlocks(String text, int from) {
        Matcher block = CITATION_BLOCK.matcher(text);
        int at = from;
        while (at < text.length()) {
            block.region(at, text.length());
            if (!block.lookingAt()) break;
            at = block.end();
        }
        return at;
    }
}
