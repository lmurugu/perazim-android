package org.perazimchurch.app.ai.reference;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Adds approved reference evidence to a question's evidence array. Called once per question, after the governed
 * package and scripture evidence has been selected. With no approved sources, or no bundled database, the input
 * array is returned unchanged.
 */
public final class ReferenceGuide {

    /** Largest excerpt of Henry's text returned in an answer. Excerpts are cut at a sentence end. */
    static final int MAX_HENRY_EXCERPT = 700;

    /**
     * Matthew Henry's commentary for a chapter the member names with his name (Tier 3, public domain). The verse's
     * Scripture comes first, from the bundled KJV, then a short excerpt labelled as Henry's own view. Returns null when
     * the question does not name Henry, names no passage, or Henry is not approved or not in the database.
     */
    public static String namedHenry(Context context, String question, org.perazimchurch.app.ai.library.KjvVerseText kjv) {
        try {
            if (context == null || question == null || kjv == null) return null;
            String q = question.toLowerCase(Locale.ROOT);
            if (!q.contains("matthew henry") && !q.contains("m. henry")) return null;
            int key = ReferenceKeys.parseReference(question);
            if (key <= 0) return null;
            ReferenceApprovals approvals = approvals(context);
            if (approvals.isEmpty() || !approvals.isApproved(ReferenceIndex.HENRY_SOURCE)) return null;
            int book = key / 1_000_000;
            int chapter = (key / 1000) % 1000;
            int verse = Math.max(1, key % 1000);
            String scripture = kjv.verse(book, chapter, verse);
            if (scripture == null || scripture.isEmpty()) return null;
            ReferenceIndex index = ReferenceIndex.open(context);
            if (index == null) return null;
            try {
                String headword = ReferenceKeys.chapterHeadword(key);
                ReferenceHit henry = null;
                for (ReferenceHit hit : index.commentaries(headword, approvals, 60)) {
                    if (ReferenceIndex.HENRY_SOURCE.equals(hit.sourceId)) {
                        henry = hit;
                        break;
                    }
                }
                if (henry == null || henry.text == null || henry.text.trim().isEmpty()) return null;
                return "Matthew Henry on " + headword + ", public domain (CCEL). It is his own view, not the Perazim "
                        + "position, and Scripture is the test.\n\n"
                        + "Scripture:\n" + headword + ":" + verse + ": “" + scripture + "”\n\n"
                        + "Henry on this chapter: " + excerpt(henry.text);
            } finally {
                index.close();
            }
        } catch (Exception e) {
            Log.w(TAG, "Henry excerpt skipped", e);
            return null;
        }
    }

    /**
     * Wesley's Notes on the New Testament for a chapter the member names with his name (Tier 3, public domain). The verse's
     * Scripture comes first, from the bundled KJV, then Wesley's note on that verse (or the chapter's opening note when the
     * verse has none). Returns null when the question does not name Wesley, names no passage, or Wesley is not approved.
     */
    public static String namedWesley(Context context, String question, org.perazimchurch.app.ai.library.KjvVerseText kjv) {
        try {
            if (context == null || question == null || kjv == null) return null;
            if (!question.toLowerCase(Locale.ROOT).contains("wesley")) return null;
            int key = ReferenceKeys.parseReference(question);
            if (key <= 0) return null;
            ReferenceApprovals approvals = approvals(context);
            if (approvals.isEmpty() || !approvals.isApproved(ReferenceIndex.WESLEY_SOURCE)) return null;
            int book = key / 1_000_000;
            int chapter = (key / 1000) % 1000;
            int verse = Math.max(1, key % 1000);
            String scripture = kjv.verse(book, chapter, verse);
            if (scripture == null || scripture.isEmpty()) return null;
            ReferenceIndex index = ReferenceIndex.open(context);
            if (index == null) return null;
            try {
                String headword = ReferenceKeys.chapterHeadword(key);
                ReferenceHit wesley = null;
                for (ReferenceHit hit : index.commentaries(headword, approvals, 60)) {
                    if (ReferenceIndex.WESLEY_SOURCE.equals(hit.sourceId)) {
                        wesley = hit;
                        break;
                    }
                }
                if (wesley == null || wesley.text == null || wesley.text.trim().isEmpty()) return null;
                String note = verseNote(wesley.text, verse);
                return "John Wesley on " + headword + ", public domain (CCEL). It is his own view, an Arminian commentary, "
                        + "not the Perazim position. You may disagree with him, and Scripture is the test.\n\n"
                        + "Scripture:\n" + headword + ":" + verse + ": “" + scripture + "”\n\n"
                        + "Wesley's note: " + excerpt(note);
            } finally {
                index.close();
            }
        } catch (Exception e) {
            Log.w(TAG, "Wesley excerpt skipped", e);
            return null;
        }
    }

    /** Easton's Bible Dictionary for a name the member asks about with "Easton" (public domain). Null when not asked, not found or not approved. */
    public static String namedEaston(Context context, String question) {
        try {
            if (context == null || question == null || !question.toLowerCase(Locale.ROOT).contains("easton")) return null;
            java.util.regex.Matcher m = EASTON_NAME.matcher(question);
            if (!m.find()) return null;
            String name = m.group(1);
            ReferenceApprovals approvals = approvals(context);
            if (approvals.isEmpty() || !approvals.isApproved(EASTON_SOURCE)) return null;
            ReferenceIndex index = ReferenceIndex.open(context);
            if (index == null) return null;
            try {
                for (ReferenceHit hit : index.dictionary(name, approvals, 10)) {
                    if (EASTON_SOURCE.equals(hit.sourceId) && hit.text != null && !hit.text.trim().isEmpty()) {
                        return "Easton's Bible Dictionary, public domain (CCEL). " + hit.headword + ": " + excerpt(hit.text);
                    }
                }
                return null;
            } finally {
                index.close();
            }
        } catch (Exception e) {
            Log.w(TAG, "Easton entry skipped", e);
            return null;
        }
    }

    /** Easton's source id in the reference database. */
    static final String EASTON_SOURCE = "easton-bible-dictionary";
    /** The name a question gives after "about", "on", "of", "for" or "is", capitalised as a name. */
    private static final java.util.regex.Pattern EASTON_NAME = java.util.regex.Pattern.compile(
            "\\b(?:about|on|of|for|is)\\s+([A-Z][\\p{L}'-]+)");

    /** Wesley's note on one verse, found by its verse number at the start of a note. The chapter's opening note otherwise. */
    static String verseNote(String chapterText, int verse) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:^|\\s)" + verse + "\\. ").matcher(chapterText);
        return m.find() ? chapterText.substring(m.start()).trim() : chapterText;
    }

    /** The start of a commentary body, cut at a sentence end where one is near the limit. */
    static String excerpt(String body) {
        String t = body.replaceAll("\\s+", " ").trim();
        if (t.length() <= MAX_HENRY_EXCERPT) return t;
        String cut = t.substring(0, MAX_HENRY_EXCERPT);
        int stop = cut.lastIndexOf(". ");
        if (stop > MAX_HENRY_EXCERPT / 2) cut = cut.substring(0, stop + 1);
        return cut.trim() + " …";
    }

    private static final String TAG = "ReferenceGuide";
    static final int MAX_REFERENCE_ITEMS = 2;
    /** One commentary excerpt at most. It is added last, after the governed position and the factual references. */
    static final int MAX_COMMENTARY_ITEMS = 1;
    private static final int MAX_WORDS = 4;
    /** Canonical book titles are citation syntax, never personal names for dictionary lookup. */
    private static final Set<String> BIBLE_BOOK_NAMES = new HashSet<>(Arrays.asList(
            "genesis", "exodus", "leviticus", "numbers", "deuteronomy", "joshua", "judges", "ruth",
            "samuel", "kings", "chronicles", "ezra", "nehemiah", "esther", "job", "psalm", "psalms",
            "proverbs", "ecclesiastes", "song", "solomon", "isaiah", "jeremiah", "lamentations", "ezekiel",
            "daniel", "hosea", "joel", "amos", "obadiah", "jonah", "micah", "nahum", "habakkuk",
            "zephaniah", "haggai", "zechariah", "malachi", "matthew", "mark", "luke", "john", "acts",
            "romans", "corinthians", "galatians", "ephesians", "philippians", "colossians", "thessalonians",
            "timothy", "titus", "philemon", "hebrews", "james", "peter", "jude", "revelation"));
    /** Headword under which the approved Nicene-Constantinopolitan Creed is stored, in chunks. */
    static final String CREED_HEADWORD = "Nicene";
    /** All chunks of the creed are returned when it is asked for. The creed is three chunks of at most 560 characters. */
    static final int MAX_CREED_PARTS = 4;

    private static final Set<String> STOP = new HashSet<>(Arrays.asList(
            "about", "after", "again", "against", "also", "because", "before", "being", "between", "could",
            "does", "doing", "found", "from", "have", "into", "just", "like", "meaning", "mean", "more", "much",
            "must", "only", "other", "over", "please", "said", "same", "should", "show", "some", "such",
            "tell", "than", "that", "their", "them", "then", "there", "these", "they", "this", "those",
            "through", "under", "until", "very", "were", "what", "when", "where", "which", "while", "with",
            "would", "your", "bible", "verse", "verses", "scripture", "passage", "explain", "define", "word",
            "words", "chapter", "read", "give", "help", "know", "does", "want"));

    private ReferenceGuide() {}

    public static JSONArray augment(Context context, JSONArray evidence, String question) {
        try {
            ReferenceApprovals approvals = approvals(context);
            if (approvals.isEmpty() || question == null || question.trim().isEmpty()) return evidence;
            ReferenceIndex index = ReferenceIndex.open(context);
            if (index == null) return evidence;
            try {
                List<ReferenceHit> hits = new ArrayList<>();
                int verse = ReferenceKeys.parseReference(question);
                if (verse > 0) hits.addAll(index.crossReferences(verse, approvals, 2));
                // A question that names a passage is interpreted from Scripture and nearby cross-references. Names inside
                // that question (Jesus, John, Mary, etc.) must not divert it into a dictionary entry.
                if (!org.perazimchurch.app.ai.local.LocalScriptureRetriever.hasExplicitReference(question)) {
                    for (String word : properNames(question)) {
                        if (hits.size() >= MAX_REFERENCE_ITEMS) break;
                        if (CREED_HEADWORD.equals(word)) continue;
                        hits.addAll(index.dictionary(word, approvals, 1));
                    }
                }
                JSONArray withReferences = ReferenceEvidence.append(evidence, hits, MAX_REFERENCE_ITEMS);
                if (asksForCreed(question)) {
                    withReferences = ReferenceEvidence.append(withReferences,
                            index.parts(CREED_HEADWORD, approvals, MAX_CREED_PARTS), MAX_CREED_PARTS);
                }
                if (verse <= 0) return withReferences;
                List<ReferenceHit> commentary = index.commentaries(ReferenceKeys.chapterHeadword(verse), approvals,
                        MAX_COMMENTARY_ITEMS);
                return ReferenceEvidence.append(withReferences, commentary, MAX_COMMENTARY_ITEMS);
            } finally {
                index.close();
            }
        } catch (Exception e) {
            Log.w(TAG, "Reference evidence skipped", e);
            return evidence;
        }
    }

    /** True when the question names the Nicene Creed. Its chunks are then returned in full, in order. */
    static boolean asksForCreed(String question) {
        return words(question).contains(CREED_HEADWORD);
    }

    static List<String> words(String question) {
        List<String> out = new ArrayList<>();
        for (String raw : question.split("[^\\p{L}]+")) {
            String word = raw.toLowerCase(Locale.ROOT);
            if (word.length() < 4 || STOP.contains(word)) continue;
            if (!out.contains(word)) out.add(capitalise(word));
            if (out.size() >= MAX_WORDS) break;
        }
        return out;
    }

    /**
     * Capitalised names in the question, for dictionary lookup. Only a word the user capitalised counts, so "so",
     * "on" and "no" in ordinary sentences never match a dictionary name. Question words and short words are skipped.
     */
    static List<String> properNames(String question) {
        List<String> out = new ArrayList<>();
        for (String raw : question.split("[^\\p{L}]+")) {
            if (raw.length() < 4 || !Character.isUpperCase(raw.charAt(0))) continue;
            String word = capitalise(raw.toLowerCase(Locale.ROOT));
            String lower = word.toLowerCase(Locale.ROOT);
            if (STOP.contains(lower) || BIBLE_BOOK_NAMES.contains(lower) || out.contains(word)) continue;
            out.add(word);
            if (out.size() >= MAX_WORDS) break;
        }
        return out;
    }

    private static String capitalise(String word) {
        return word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1);
    }

    static ReferenceApprovals approvals(Context context) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open(ReferenceApprovals.ASSET), StandardCharsets.UTF_8))) {
            StringBuilder json = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) json.append(line).append('\n');
            return ReferenceApprovals.parse(json.toString());
        } catch (Exception missing) {
            return ReferenceApprovals.none();
        }
    }
}
