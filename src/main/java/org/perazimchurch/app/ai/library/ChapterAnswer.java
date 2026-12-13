package org.perazimchurch.app.ai.library;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chapter and location answers built only from verified KJV verse locations. The chapter is taken from the cited verses, so the
 * answer adds no topic rule and no theological claim. A question that is not a chapter or location question keeps its existing path.
 */
public final class ChapterAnswer {
    static final int MAX_CITATIONS = 5;
    private static final Pattern CHAPTER_QUESTION = Pattern.compile(
            "(?i)\\b(?:which|what)\\s+chapters?\\b|\\bin\\s+what\\s+chapters?\\b"
            + "|\\bwhere\\s+(?:in\\s+(?:the\\s+bible|scripture)\\s+)?(?:does|do|did|is|are|was|were|can)\\b[^?.!]*\\b(?:appears?|found|mentioned|written|recorded|stated|occurs?)\\b");
    private static final Pattern LOCATION = Pattern.compile("^(.+?)\\s+(\\d{1,3}):(\\d{1,3})$");
    private static final Pattern STATED = Pattern.compile("^The cited passages are in (.+?) chapter (\\d{1,3}): (.+)\\.$");

    private ChapterAnswer() {}

    /** True when the question asks which chapter a passage is in, or where a passage appears. */
    public static boolean isChapterQuestion(String question) {
        return question != null && CHAPTER_QUESTION.matcher(question).find();
    }

    /**
     * The one-sentence chapter answer, or null when the question is not a chapter question, a location is blank or not in the
     * KJV text, the locations span more than one chapter, or the validator rejects the sentence. Null means the caller keeps its existing path.
     */
    public static String compose(String question, List<String> locations, KjvVerseText kjv) {
        if (!isChapterQuestion(question) || locations == null || locations.isEmpty() || kjv == null) return null;
        String book = null;
        int chapter = -1;
        Set<String> citations = new LinkedHashSet<>();
        for (String raw : locations) {
            Parsed parsed = parse(raw, kjv);
            if (parsed == null) return null;
            if (book == null) {
                book = parsed.book;
                chapter = parsed.chapter;
            } else if (!book.equals(parsed.book) || chapter != parsed.chapter) {
                return null;
            }
            citations.add(parsed.location());
        }
        List<String> shown = new ArrayList<>();
        for (String citation : citations) {
            if (shown.size() >= MAX_CITATIONS) break;
            shown.add(citation);
        }
        String answer = "The cited passages are in " + book + " chapter " + chapter + ": " + String.join(", ", shown) + ".";
        return validate(answer, locations, kjv) ? answer : null;
    }

    /**
     * True when the sentence names one chapter, every citation in it is one of the verified locations, and each citation is in the
     * stated chapter. A disagreement or a chapter not in the cited verses fails.
     */
    public static boolean validate(String answer, List<String> locations, KjvVerseText kjv) {
        if (answer == null || locations == null || kjv == null) return false;
        Matcher stated = STATED.matcher(answer.trim());
        if (!stated.matches()) return false;
        String book = stated.group(1);
        int chapter = Integer.parseInt(stated.group(2));
        Set<String> allowed = new LinkedHashSet<>();
        for (String raw : locations) {
            Parsed parsed = parse(raw, kjv);
            if (parsed == null) return false;
            allowed.add(parsed.location());
        }
        String[] citations = stated.group(3).split(",\\s*");
        if (citations.length == 0) return false;
        for (String citation : citations) {
            String trimmed = citation.trim();
            if (!allowed.contains(trimmed)) return false;
            Parsed parsed = parse(trimmed, kjv);
            if (parsed == null || !book.equals(parsed.book) || chapter != parsed.chapter) return false;
        }
        return true;
    }

    /** A location that resolves to a verse in the KJV text, with its canonical book name. */
    private static Parsed parse(String raw, KjvVerseText kjv) {
        if (raw == null) return null;
        Matcher m = LOCATION.matcher(raw.trim());
        if (!m.matches()) return null;
        int bookNumber = kjv.bookNumber(m.group(1).trim());
        if (bookNumber <= 0) return null;
        int chapter = Integer.parseInt(m.group(2));
        int verse = Integer.parseInt(m.group(3));
        if (kjv.verse(bookNumber, chapter, verse) == null) return null;
        return new Parsed(kjv.bookName(bookNumber), chapter, verse);
    }

    private static final class Parsed {
        final String book;
        final int chapter;
        final int verse;

        Parsed(String book, int chapter, int verse) {
            this.book = book;
            this.chapter = chapter;
            this.verse = verse;
        }

        String location() {
            return book + " " + chapter + ":" + verse;
        }
    }
}
