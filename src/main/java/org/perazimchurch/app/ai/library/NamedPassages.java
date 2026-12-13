package org.perazimchurch.app.ai.library;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Explicit Bible references in a question, quoted from the bundled King James Version before a generic approved route
 * answers. A reference resolves only when its book and every verse are in the KJV text. A reference that does not
 * resolve is reported and never quoted. Once the passages are given, a request to name them again is dropped.
 */
public final class NamedPassages {
    static final int MAX_VERSES_PER_REFERENCE = 10;
    private static final Pattern CHAPTER_VERSE = Pattern.compile(
            "(\\d{1,3}):(\\d{1,3})(?:\\s*[-–]\\s*(\\d{1,3}))?(?![\\p{L}\\p{N}])");
    private static final Pattern NAMING_REQUEST = Pattern.compile(
            "(?i)\\b(?:if you name|you name|please name|name (?:the |two |a |your |these |those )?(?:passages?|verses?|references?|texts?|chapters?))\\b");

    private NamedPassages() {}

    /** Canonical KJV book names, in canonical order, for the book-name checks. */
    public static List<String> bookNames(KjvVerseText kjv) {
        List<String> names = new ArrayList<>();
        if (kjv == null) return names;
        for (int book = 1; book <= 66; book++) {
            String name = kjv.bookName(book);
            if (name != null && !name.trim().isEmpty()) names.add(name.trim());
        }
        return names;
    }

    /** How many explicit chapter-and-verse references in the question name a known book (valid or not). */
    public static int referenceCount(KjvVerseText kjv, String question) {
        if (kjv == null || question == null) return 0;
        Matcher m = CHAPTER_VERSE.matcher(question);
        int previousEnd = 0;
        int count = 0;
        while (m.find()) {
            String before = question.substring(previousEnd, m.start());
            previousEnd = m.end();
            if (bookBefore(kjv, before) > 0) count++;
        }
        return count;
    }

    /**
     * Every explicit reference in the question, quoted in the order given (2 Dec, multi-reference rule). A reference that is not in
     * the KJV text is stated plainly and never quoted; a duplicate is quoted once. Returns null when the question names fewer than
     * two references, so a single reference keeps its own route.
     */
    public static String quoteAll(KjvVerseText kjv, String question) {
        if (kjv == null || question == null || referenceCount(kjv, question) < 2) return null;
        List<String> quoted = new ArrayList<>();
        List<String> unresolved = new ArrayList<>();
        collect(kjv, question, quoted, unresolved);
        Set<String> lines = new LinkedHashSet<>(quoted);
        Set<String> missing = new LinkedHashSet<>(unresolved);
        StringBuilder out = new StringBuilder();
        if (!lines.isEmpty()) {
            out.append("From the King James Version (KJV):\n\n");
            for (String line : lines) out.append(line).append("\n\n");
        }
        for (String label : missing) {
            out.append("I could not find ").append(label).append(" in the King James Version text, so I have not quoted it.\n\n");
        }
        if (lines.isEmpty()) out.append("Please check the references, or ask a church leader.");
        return out.toString().trim();
    }

    /**
     * The route text with the explicit references quoted first. Returns null when the question has no reference at all,
     * so the caller keeps the route exactly as it was.
     */
    public static String withNamedPassages(KjvVerseText kjv, String question, String routeText) {
        if (kjv == null || question == null || routeText == null) return null;
        List<String> quoted = new ArrayList<>();
        List<String> unresolved = new ArrayList<>();
        collect(kjv, question, quoted, unresolved);
        if (quoted.isEmpty() && unresolved.isEmpty()) return null;
        StringBuilder out = new StringBuilder();
        if (!quoted.isEmpty()) {
            out.append("From the King James Version (KJV):\n\n");
            for (String line : quoted) out.append(line).append("\n\n");
        }
        for (String missing : unresolved) {
            out.append("I could not find ").append(missing)
                    .append(" in the King James Version text, so I have not quoted it.\n\n");
        }
        out.append(withoutNamingRequests(routeText));
        return out.toString().trim();
    }

    private static void collect(KjvVerseText kjv, String question, List<String> quoted, List<String> unresolved) {
        Matcher m = CHAPTER_VERSE.matcher(question);
        int previousEnd = 0;
        while (m.find()) {
            String before = question.substring(previousEnd, m.start());
            previousEnd = m.end();
            int book = bookBefore(kjv, before);
            if (book <= 0) continue;
            int chapter = Integer.parseInt(m.group(1));
            int first = Integer.parseInt(m.group(2));
            int last = m.group(3) == null ? first : Integer.parseInt(m.group(3));
            String label = kjv.bookName(book) + " " + chapter + ":" + first + (last == first ? "" : "-" + last);
            if (last < first || last - first + 1 > MAX_VERSES_PER_REFERENCE) {
                unresolved.add(label);
                continue;
            }
            StringBuilder text = new StringBuilder();
            boolean complete = true;
            for (int verse = first; verse <= last; verse++) {
                String value = kjv.verse(book, chapter, verse);
                if (value == null || value.trim().isEmpty()) { complete = false; break; }
                if (text.length() > 0) text.append(' ');
                text.append(value.trim());
            }
            if (!complete) {
                unresolved.add(label);
                continue;
            }
            quoted.add(label + " (King James Version): “" + text + "”");
        }
    }

    /** The book number of the book name ending the text before a chapter and verse, or 0 when none is named there. */
    private static int bookBefore(KjvVerseText kjv, String before) {
        String[] words = before.trim().split("\\s+");
        if (words.length == 0 || words[0].isEmpty()) return 0;
        for (int length = Math.min(3, words.length); length >= 1; length--) {
            StringBuilder candidate = new StringBuilder();
            for (int i = words.length - length; i < words.length; i++) {
                if (candidate.length() > 0) candidate.append(' ');
                candidate.append(words[i]);
            }
            int book = kjv.bookNumber(candidate.toString());
            if (book <= 0) book = kjv.bookNumber(candidate + "s");
            if (book <= 0) {
                // Standard abbreviations (Gen, Phil, 1 Cor) resolve to the canonical book name first.
                String canonical = org.perazimchurch.app.ai.local.ScriptureReferenceNormalizer.canonicalBookOf(candidate.toString());
                if (canonical != null) book = kjv.bookNumber(canonical);
            }
            if (book > 0) return book;
        }
        return 0;
    }

    /** Drops sentences that ask the member to name passages, so a route does not ask again for passages they gave. */
    static String withoutNamingRequests(String text) {
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            if (!NAMING_REQUEST.matcher(line).find()) {
                out.append(line).append('\n');
                continue;
            }
            StringBuilder kept = new StringBuilder();
            for (String sentence : line.split("(?<=[.!?])\\s+")) {
                if (NAMING_REQUEST.matcher(sentence).find()) continue;
                if (kept.length() > 0) kept.append(' ');
                kept.append(sentence);
            }
            if (kept.length() > 0) out.append(kept).append('\n');
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").trim();
    }
}
