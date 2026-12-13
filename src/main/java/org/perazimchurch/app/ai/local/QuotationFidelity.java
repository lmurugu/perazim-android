package org.perazimchurch.app.ai.local;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.perazimchurch.app.ai.library.KjvVerseText;

/**
 * General fidelity check for a model answer that quotes or names Scripture (2 Dec, validator fidelity fix, fourth pass).
 *
 * <p>Citation grammar. The app asks the model to cite as {@code [Bible@KJV: John 3:16]} and strips those markers before its own
 * prose checks. This check reads a marker as a citation: its reference is attributed like any other reference, and the marker itself
 * is never counted as quote text. A marker or any other reference that does not resolve in the bundled KJV is rejected. The marker
 * {@code [end of text]} is removed, as the model output cleaner does.
 *
 * <p>Two separate checks, so that a strict quote check is never mixed with a lower-confidence claim check:
 * <ol>
 * <li><b>Exact quote check.</b> Text inside quote marks, attributed to a reference, must be exact KJV text: it must equal the verse
 * (or the verses of a range) after only quote marks, dashes, whitespace and case are normalised, or it must be an exact contiguous
 * fragment of them. A fragment does not need an ellipsis or "in part" marker. An ellipsis inside the quote marks is rejected. A quote
 * is attributed by {@link #attributedReference}: first a reference written directly after it ("“…” (John 3:16)"), then the reference
 * that introduces it ("John 3:16 says “…”"), then the nearest reference after it, then the one reference named in the answer. Each
 * citation is checked on its own, and one bad citation rejects the whole answer.</li>
 * <li><b>Claim check (lower confidence).</b> A sentence that names a verse and has no quote marks, and a quote that is labelled as a
 * paraphrase ("in other words", "paraphrased", and similar) but is not exact, is a claim. A claim is VERIFIED only when every content
 * word in it (three or more letters, not a function word) appears in the cited verse, and no content word is negated in one and not
 * in the other (for example "not seen" in the verse and "seen" in the claim). Any other claim is UNVERIFIED: it is kept, the cited
 * verse is shown with the words "Not verified", and nothing is silently kept or silently dropped. No claim is rejected by this check,
 * and no list of opposite words is used.</li>
 * <li>Unclosed quote marks, "— source" lines and a sentence cut off mid-way are rejected.</li>
 * </ol>
 *
 * <p>Limits, stated plainly: the claim check is lexical, so it cannot judge meaning. A claim is verified only by word coverage and
 * negation, so a reversed sentence built from the verse's own words in another order ("overcome good with evil") is verified only if
 * no negation conflicts; word order is not checked. Opposite words (good and evil) are not checked. Function words (the, and, for, can)
 * are not checked, and a word that is in the verse only in a different form ("loveth" for "love") counts as missing.
 */
final class QuotationFidelity {
    /** Reasons returned when an answer fails. */
    static final String UNCLOSED_QUOTE = "unclosed-quote";
    static final String SOURCE_LINE = "source-line";
    static final String ELLIPSIS_IN_QUOTE = "ellipsis-inside-quote";
    static final String MISQUOTE = "misquote";
    static final String REFERENCE_MISSING = "reference-missing";
    static final String UNATTRIBUTED_QUOTE = "unattributed-quote";

    /** Share of a claim's content words that must appear in the cited verses for SUPPORTED. */
    static final double CLAIM_WORD_SHARE = 0.5;
    /** How many words after a negator, within the same clause, are treated as negated ("not of works", "no man hath seen"). */
    static final int NEGATION_WINDOW = 3;
    /** Most words allowed between a reference and the quote it introduces ("Hebrews 11:1 teaches that it is “…”"). */
    static final int MAX_INTRODUCER_WORDS = 8;

    /** The claim state of one sentence or labelled paraphrase: verified, or not verified (kept and shown with its verse). */
    enum ClaimState { SUPPORTED, UNVERIFIED }

    private static final Pattern CURLY_QUOTE = Pattern.compile("“([^”]{1,400})”");
    private static final Pattern STRAIGHT_QUOTE = Pattern.compile("\"([^\"]{1,400})\"");
    private static final Pattern BRACKET_CITATION = Pattern.compile("(?i)\\[Bible@KJV:\\s*([^\\]]+)\\]");
    private static final Pattern END_OF_TEXT = Pattern.compile("(?i)\\[end of text\\]");
    private static final Pattern SOURCE_LINE_PATTERN = Pattern.compile("—\\s*source\\b|-\\s*source:", Pattern.CASE_INSENSITIVE);
    private static final Pattern REFERENCE = Pattern.compile(
            "((?:[1-3] )?[A-Z][a-z]+(?: (?:of )?[A-Z][a-z]+)*)\\s(\\d{1,3}):(\\d{1,3})(?:[-–](\\d{1,3}))?");
    /** Text that may sit between a quote and a reference written directly after it: spaces and an opening bracket or dash. */
    private static final Pattern IMMEDIATE_GAP = Pattern.compile("[\\s(\\[—–-]*");
    private static final Pattern PARAPHRASE_LABEL = Pattern.compile(
            "(?i)\\b(?:in other words|paraphras\\w*|in (?:my|our|his|her|its|their) own words|in substance|in essence|loosely|roughly|summari[sz]ed)\\b");
    private static final Pattern SENTENCE_SPLIT = Pattern.compile("(?<=[.!?])\\s+");
    private static final Pattern CLAUSE_SPLIT = Pattern.compile("[.!?;:,()\"]+");
    private static final Set<String> NEGATORS = new HashSet<>(Arrays.asList(
            "not", "no", "never", "nor", "neither", "nothing", "none", "without", "cannot", "nobody",
            "doesn", "don", "didn", "isn", "wasn", "aren", "weren", "won", "shouldn", "hadn", "hasn", "haven"));

    /**
     * Function words, for the content-word check only: grammar, negators, and the verbs and nouns an answer uses to introduce a
     * verse ("says", "verse"). Content words, including quantifiers and verbs such as "give", are not listed and are therefore checked.
     */
    private static final Set<String> FUNCTION_WORDS = new HashSet<>(Arrays.asList(
            "the", "and", "for", "are", "was", "were", "his", "her", "him", "its", "you", "your", "yours", "our", "ours", "all",
            "any", "but", "who", "whom", "why", "how", "may", "can", "let", "out", "too", "own", "did", "has", "had", "them",
            "they", "their", "there", "here", "into", "over", "under", "from", "with", "that", "this", "these", "those", "what",
            "when", "where", "which", "while", "than", "then", "also", "shall", "will", "would", "could", "should", "might", "must",
            "be", "been", "being", "is", "am", "it", "of", "to", "in", "on", "at", "by", "as", "or", "if", "so", "yet", "me", "my",
            "we", "us", "he", "she", "thee", "thy", "thou", "ye", "thine", "hath", "doth", "unto", "upon", "about", "because",
            "says", "say", "said", "states", "teaches", "describes", "speaks", "reads", "shows", "tells", "tell", "told",
            "reflected", "example", "verse", "passage", "scripture", "scriptures", "chapter", "bible", "kjv", "version", "text",
            "king", "james",
            "not", "no", "never", "nor", "neither", "nothing", "none", "without", "cannot", "nobody",
            "doesn", "don", "didn", "isn", "wasn", "aren", "weren", "won", "shouldn", "hadn", "hasn", "haven"));

    private QuotationFidelity() {}

    /** Outcome of a full check: a reason when the answer must be rejected, and notes for unverified claims that must be shown. */
    static final class Verdict {
        final String reason;
        final List<String> notes;

        Verdict(String reason, List<String> notes) {
            this.reason = reason;
            this.notes = notes;
        }

        boolean passed() {
            return reason == null;
        }

        /** Text to add after the answer: one transparent note per unverified claim. Empty when there is none. */
        String appendix() {
            return String.join(" ", notes);
        }
    }

    /** The reason the answer fails the fidelity check, or null when it passes. */
    static String check(String text, KjvVerseText kjv) {
        return verify(text, kjv).reason;
    }

    static Verdict verify(String text, KjvVerseText kjv) {
        List<String> notes = new ArrayList<>();
        if (text == null || kjv == null) return new Verdict(null, notes);
        if (SOURCE_LINE_PATTERN.matcher(text).find()) return new Verdict(SOURCE_LINE, notes);
        if (count(text, '“') != count(text, '”')) return new Verdict(UNCLOSED_QUOTE, notes);
        if (count(text, '"') % 2 != 0) return new Verdict(UNCLOSED_QUOTE, notes);

        String plain = stripCitationGrammar(text.replace("...", "…"));
        List<String[]> namedRefs = new ArrayList<>();
        Matcher refs = REFERENCE.matcher(plain);
        while (refs.find()) namedRefs.add(new String[] {refs.group(1).trim(), refs.group(2), refs.group(3), refs.group(4)});
        for (String[] ref : namedRefs) {
            if (verseText(ref, kjv) == null) return new Verdict(REFERENCE_MISSING, notes);
        }

        for (Quote q : quotes(plain)) {
            String reason = checkQuote(plain, q, namedRefs, kjv, notes);
            if (reason != null) return new Verdict(reason, notes);
        }
        for (String sentence : SENTENCE_SPLIT.split(plain)) {
            if (hasQuoteMark(sentence, 0, sentence.length())) continue; // quotes in this sentence were checked above
            String reason = checkSentenceClaim(sentence, kjv, notes);
            if (reason != null) return new Verdict(reason, notes);
        }
        return new Verdict(null, notes);
    }

    /**
     * Reads the app's citation grammar: {@code [Bible@KJV: ref]} becomes the bare reference, so it is attributed like any other
     * reference and is never quote text; {@code [end of text]} is removed.
     */
    static String stripCitationGrammar(String text) {
        String withoutEnd = END_OF_TEXT.matcher(text).replaceAll(" ");
        return BRACKET_CITATION.matcher(withoutEnd).replaceAll(" $1 ");
    }

    /** One quoted segment with its bounds in the text. */
    private static final class Quote {
        final String text;
        final int start;
        final int end;

        Quote(String text, int start, int end) {
            this.text = text;
            this.start = start;
            this.end = end;
        }
    }

    private static List<Quote> quotes(String text) {
        List<Quote> found = new ArrayList<>();
        Matcher curly = CURLY_QUOTE.matcher(text);
        while (curly.find()) found.add(new Quote(curly.group(1), curly.start(), curly.end()));
        Matcher straight = STRAIGHT_QUOTE.matcher(text);
        while (straight.find()) found.add(new Quote(straight.group(1), straight.start(), straight.end()));
        return found;
    }

    /** Exact check for a quote; a labelled paraphrase that is not exact goes to the claim check instead. */
    private static String checkQuote(String text, Quote q, List<String[]> namedRefs, KjvVerseText kjv, List<String> notes) {
        if (q.text.contains("…")) return ELLIPSIS_IN_QUOTE;
        boolean labelled = PARAPHRASE_LABEL.matcher(sentenceAround(text, q.start, q.end)).find();
        String[] attributed = attributedReference(text, q.start, q.end, namedRefs);
        if (attributed != null) {
            String verses = verseText(attributed, kjv);
            if (verses == null) return REFERENCE_MISSING;
            if (matchesText(q.text, verses)) return null;
            if (!labelled) return MISQUOTE;
            return paraphrase(q.text, verses, Collections.singletonList(attributed), kjv, notes);
        }
        for (String[] ref : namedRefs) {
            String verses = verseText(ref, kjv);
            if (verses != null && matchesText(q.text, verses)) return null;
        }
        return UNATTRIBUTED_QUOTE;
    }

    /**
     * The reference a quote is attributed to, in this order:
     * (a) a reference written directly after the closing quote ("“…” (John 3:16)", or a citation marker), unless that reference
     * introduces the next quote ("Romans 8:28 says “…”");
     * (b) the nearest reference before the quote, with no other quote and no sentence end between, and at most
     * {@link #MAX_INTRODUCER_WORDS} words ("John 3:16 says “…”");
     * (c) the nearest reference after the quote in the same sentence, with no quote between, unless it introduces the next quote;
     * (d) the one reference named in the answer.
     */
    private static String[] attributedReference(String text, int start, int end, List<String[]> namedRefs) {
        String[] before = null;
        String[] immediateAfter = null;
        int immediateAfterEnd = -1;
        String[] after = null;
        int afterEnd = -1;
        Matcher m = REFERENCE.matcher(text);
        while (m.find()) {
            String[] ref = {m.group(1).trim(), m.group(2), m.group(3), m.group(4)};
            if (m.end() <= start) {
                String between = text.substring(m.end(), start);
                if (!hasQuoteMark(between, 0, between.length()) && noSentenceEnd(text, m.end(), start)
                        && wordCount(between) <= MAX_INTRODUCER_WORDS) {
                    before = ref; // matches run left to right, so the last accepted one is the nearest
                }
            } else if (m.start() >= end) {
                String between = text.substring(end, m.start());
                if (hasQuoteMark(between, 0, between.length()) || !noSentenceEnd(text, end, m.start())) continue;
                if (immediateAfter == null && IMMEDIATE_GAP.matcher(between).matches()) {
                    immediateAfter = ref;
                    immediateAfterEnd = m.end();
                }
                if (after == null && m.start() - end <= 60) {
                    after = ref;
                    afterEnd = m.end();
                }
            }
        }
        if (immediateAfter != null && !introducesNextQuote(text, immediateAfterEnd)) return immediateAfter;
        if (before != null) return before;
        if (after != null && !introducesNextQuote(text, afterEnd)) return after;
        return distinctRefs(namedRefs).size() == 1 ? namedRefs.get(0) : null;
    }

    /** True when a quote mark follows this reference within a short window with no sentence end, so the reference introduces it. */
    private static boolean introducesNextQuote(String text, int refEnd) {
        String window = text.substring(refEnd, Math.min(text.length(), refEnd + 30));
        Matcher next = REFERENCE.matcher(window);
        if (next.find()) window = window.substring(0, next.start());
        for (int i = 0; i < window.length(); i++) {
            char c = window.charAt(i);
            if (c == '“' || c == '"') return noSentenceEnd(window, 0, i);
        }
        return false;
    }

    private static int wordCount(String s) {
        String t = s.trim();
        return t.isEmpty() ? 0 : t.split("\\s+").length;
    }

    private static Set<String> distinctRefs(List<String[]> refs) {
        Set<String> distinct = new HashSet<>();
        for (String[] r : refs) distinct.add(r[0] + " " + r[1] + ":" + r[2]);
        return distinct;
    }

    /** True when no sentence-ending mark lies between the two offsets. */
    private static boolean noSentenceEnd(String text, int from, int to) {
        int lo = Math.min(from, to);
        int hi = Math.min(text.length(), Math.max(from, to));
        for (int i = lo; i < hi; i++) {
            char c = text.charAt(i);
            if (c == '.' || c == '!' || c == '?') return false;
        }
        return true;
    }

    private static boolean hasQuoteMark(String text, int from, int to) {
        int lo = Math.max(0, Math.min(from, to));
        int hi = Math.min(text.length(), Math.max(from, to));
        for (int i = lo; i < hi; i++) {
            char c = text.charAt(i);
            if (c == '“' || c == '”' || c == '"') return true;
        }
        return false;
    }

    private static String sentenceAround(String text, int start, int end) {
        int from = Math.max(0, lastSentenceEnd(text, start));
        int to = nextSentenceEnd(text, end);
        return text.substring(from, to);
    }

    private static int lastSentenceEnd(String text, int before) {
        for (int i = before - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == '.' || c == '!' || c == '?') return i + 1;
        }
        return 0;
    }

    private static int nextSentenceEnd(String text, int after) {
        for (int i = after; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '.' || c == '!' || c == '?') return i + 1;
        }
        return text.length();
    }

    /** The verse text for a parsed reference (a range is joined with spaces), or null when it is not in the bundled text. */
    private static String verseText(String[] ref, KjvVerseText kjv) {
        int book = kjv.bookNumber(ref[0]);
        if (book <= 0) {
            // Standard abbreviations and alternative names (for example "Psalm" for "Psalms") resolve through the normaliser.
            String canonical = ScriptureReferenceNormalizer.canonicalBookOf(ref[0]);
            if (canonical != null) book = kjv.bookNumber(canonical);
        }
        if (book <= 0) return null;
        int chapter = Integer.parseInt(ref[1]);
        int first = Integer.parseInt(ref[2]);
        int last = ref[3] == null ? first : Integer.parseInt(ref[3]);
        if (last < first) return null;
        StringBuilder out = new StringBuilder();
        for (int v = first; v <= last; v++) {
            String value = kjv.verse(book, chapter, v);
            if (value == null) return null;
            if (out.length() > 0) out.append(' ');
            out.append(value);
        }
        return out.toString();
    }

    /**
     * Exact KJV text: the quote equals the verse text after normalising quote marks, dashes, whitespace and case, or is an exact
     * contiguous fragment of it. An empty quote never matches.
     */
    static boolean matchesText(String quote, String verse) {
        String q = normalise(quote);
        if (q.isEmpty()) return false;
        String v = normalise(verse);
        if (v.contains(q)) return true;
        return matchesIgnoringFinalMark(q, v);
    }

    /** Final marks that the rule ignores: full stop, colon, semicolon, question mark and exclamation mark (2 Dec, Levi's choice). */
    static final String FINAL_MARKS = ".;:?!";

    /**
     * Final-mark rule (2 Dec). A quotation that ends in a final mark matches when the same words, without that mark, appear in
     * the verse at a word boundary and followed by any one punctuation mark or the end of the verse. Only the last mark is ignored:
     * punctuation inside the quotation stays exact, and a changed word is still a misquote.
     */
    private static boolean matchesIgnoringFinalMark(String q, String v) {
        if (q.length() < 2 || FINAL_MARKS.indexOf(q.charAt(q.length() - 1)) < 0) return false;
        String base = q.substring(0, q.length() - 1).trim();
        if (base.isEmpty()) return false;
        Pattern p = Pattern.compile("(?:^|[^\\p{L}\\p{N}])" + Pattern.quote(base) + "(?:[.,;:?!])?(?:$|[^\\p{L}\\p{N}])");
        return p.matcher(v).find();
    }

    static String normalise(String s) {
        return s.replace('“', '"').replace('”', '"').replace('‘', '\'').replace('’', '\'')
                .replace('–', '-').replace('—', '-')
                .replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    /** A sentence with a reference and no quote marks is a claim, checked against the verses it names. */
    private static String checkSentenceClaim(String sentence, KjvVerseText kjv, List<String> notes) {
        Matcher m = REFERENCE.matcher(sentence);
        List<String[]> cited = new ArrayList<>();
        while (m.find()) cited.add(new String[] {m.group(1).trim(), m.group(2), m.group(3), m.group(4)});
        if (cited.isEmpty()) return null;
        StringBuilder verses = new StringBuilder();
        for (String[] ref : cited) {
            String v = verseText(ref, kjv);
            if (v == null) return REFERENCE_MISSING;
            verses.append(' ').append(v);
        }
        return paraphrase(sentence, verses.toString(), cited, kjv, notes);
    }

    /** A verified claim passes silently; any other claim is kept and shown as not verified. No claim is rejected here. */
    private static String paraphrase(String claim, String verses, List<String[]> refs, KjvVerseText kjv, List<String> notes) {
        if (claimState(claim, verses) == ClaimState.UNVERIFIED) notes.add(unverifiedNote(refs, kjv));
        return null;
    }

    private static String unverifiedNote(List<String[]> refs, KjvVerseText kjv) {
        StringBuilder labels = new StringBuilder();
        for (String[] ref : refs) {
            if (labels.length() > 0) labels.append("; ");
            labels.append(label(ref));
        }
        StringBuilder out = new StringBuilder("Not verified: the statement above about ").append(labels)
                .append(" could not be confirmed word for word against the text.");
        for (String[] ref : refs) {
            String verse = verseText(ref, kjv);
            if (verse != null) out.append(" The cited passage, ").append(label(ref)).append(" (KJV): “").append(verse).append("”.");
        }
        return out.toString();
    }

    private static String label(String[] ref) {
        return ref[0] + " " + ref[1] + ":" + ref[2] + (ref[3] == null ? "" : "-" + ref[3]);
    }

    /**
     * Claim state of one claim against the verse text it cites. VERIFIED only when the claim has content words, every one of them
     * appears in the verse, and no shared content word is negated in one and not the other. Otherwise UNVERIFIED.
     */
    static ClaimState claimState(String claim, String verses) {
        String cleaned = PARAPHRASE_LABEL.matcher(REFERENCE.matcher(stripCitationGrammar(claim)).replaceAll(" ")).replaceAll(" ");
        List<String> claimTokens = tokens(cleaned);
        Set<String> verseWords = new HashSet<>(tokens(verses));
        Set<String> claimNegated = negated(cleaned);
        Set<String> verseNegated = negated(verses);
        int content = 0;
        for (String word : claimTokens) {
            if (!isContent(word)) continue;
            content++;
            if (!verseWords.contains(word)) return ClaimState.UNVERIFIED;
            if (claimNegated.contains(word) != verseNegated.contains(word)) return ClaimState.UNVERIFIED;
        }
        return content == 0 ? ClaimState.UNVERIFIED : ClaimState.SUPPORTED;
    }

    /** A content word has three or more letters and is not a function word. */
    private static boolean isContent(String word) {
        return word.length() >= 3 && !FUNCTION_WORDS.contains(word);
    }

    private static List<String> tokens(String s) {
        List<String> out = new ArrayList<>();
        for (String t : normalise(s).split("[^a-z]+")) {
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /**
     * Words negated within their own clause: a word that follows a negator inside {@link #NEGATION_WINDOW} tokens, with no clause
     * break (. ! ? ; : , or brackets or quotes) between them. The clause bound stops a negator in one sentence from negating a word in
     * the next one.
     */
    private static Set<String> negated(String raw) {
        Set<String> out = new HashSet<>();
        for (String clause : CLAUSE_SPLIT.split(normalise(raw))) {
            List<String> tokens = tokens(clause);
            for (int i = 0; i < tokens.size(); i++) {
                if (!NEGATORS.contains(tokens.get(i))) continue;
                for (int j = i + 1; j <= i + NEGATION_WINDOW && j < tokens.size(); j++) out.add(tokens.get(j));
            }
        }
        return out;
    }

    private static int count(String text, char c) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == c) n++;
        return n;
    }
}
