package org.perazimchurch.app.ai.local;

import org.perazimchurch.app.data.local.text.BibleVerseReader;
import android.content.Context;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;
import org.perazimchurch.app.data.local.PerazimDatabase;
import org.perazimchurch.app.data.local.dao.BibleDao;
import org.perazimchurch.app.data.local.entity.BibleBookEntity;
import org.perazimchurch.app.data.local.entity.BibleTranslationEntity;
import org.perazimchurch.app.data.local.entity.BibleVerseEntity;
import org.perazimchurch.app.ai.library.KjvVerseText;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Retrieves only locally stored public-domain KJV verses for grounded offline answers. */
public final class LocalScriptureRetriever {
    private static final String TRANSLATION_ID = "KJV";
    private static final int MAX_TERMS = 8;
    private static final int MAX_PASSAGES = 5;
    private static final int MAX_TOTAL_CHARS = 900;
    private static final Pattern REFERENCE_SHAPE = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:[1-3]\\s*)?[\\p{L}]+(?:\\s+[\\p{L}]+){0,3}\\s+[1-9]\\d{0,2}(?::|\\s+)[1-9]\\d{0,2}(?:\\s*[-–]\\s*[1-9]\\d{0,2})?(?!\\d)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Set<String> SCRIPTURE_TERMS = new HashSet<>(Arrays.asList(
            "bible", "scripture", "verse", "verses", "chapter", "kjv", "god", "jesus", "christ",
            "messiah", "spirit", "sin", "sins", "salvation", "saved", "redeem", "forgive",
            "forgiveness", "faith", "prayer", "pray", "grace", "heaven", "hell", "gospel",
            "resurrection", "disciple", "disciples", "worship", "lord", "love", "biblical", "passage",
            "testament", "genesis", "exodus", "leviticus", "numbers", "deuteronomy", "joshua", "judges",
            "ruth", "samuel", "kings", "chronicles", "ezra", "nehemiah", "esther", "job", "psalm",
            "psalms", "proverb", "proverbs", "ecclesiastes", "isaiah", "jeremiah", "lamentations",
            "ezekiel", "daniel", "hosea", "joel", "amos", "obadiah", "jonah", "micah", "nahum",
            "habakkuk", "zephaniah", "haggai", "zechariah", "malachi", "matthew", "mark", "luke", "john",
            "acts", "romans", "corinthians", "galatians", "ephesians", "philippians", "colossians",
            "thessalonians", "timothy", "titus", "philemon", "hebrews", "james", "peter", "jude", "revelation",
            "moses", "abraham", "sarah", "david", "solomon", "elijah", "elisha", "isaac", "jacob", "joseph",
            "pharaoh", "pharoah", "samson", "mary", "martha", "lazarus", "paul", "satan", "devil", "serpent",
            "dragon", "apostle", "prophet", "parable", "covenant", "old", "new"));
    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "a", "about", "after", "again", "all", "also", "am", "an", "and", "any", "are", "as", "at",
            "be", "because", "been", "before", "being", "bible", "but", "by", "can", "could", "did", "do",
            "does", "for", "from", "give", "given", "had", "has", "have", "he", "her", "here", "hers", "him",
            "his", "how", "i", "if", "in", "into", "is", "it", "its", "just", "like", "me", "more", "most",
            "my", "no", "nor", "not", "of", "on", "or", "our", "passage", "passages", "please", "read", "says",
            "scripture", "scriptures", "she", "show", "so", "such", "tell", "than", "that", "the", "their",
            "them", "there", "these", "they", "this", "those", "through", "to", "too", "up", "us", "verse",
            "verses", "was", "we", "were", "what", "when", "where", "which", "while", "who", "whom", "why",
            "will", "with", "word", "words", "would", "you", "your", "parable", "parables", "saying", "said",
            "teach", "teaches", "teaching", "explain", "explains", "according", "means", "mean", "meaning",
            "name", "names", "appear", "appears", "mention", "mentions", "mentioned", "man", "men"));
    private static final Set<String> FOLLOW_UP_FRAME_WORDS = new HashSet<>(Arrays.asList(
            "book", "connect", "connects", "connection", "relate", "relates", "related", "relating",
            "compare", "compares", "comparison", "support", "supports", "show", "shows", "earlier",
            "above", "same", "context", "that", "this", "it", "there", "what", "how"));

    private LocalScriptureRetriever() {}

    @NonNull
    public static JSONArray retrieve(@NonNull Context context, String question) throws Exception {
        BibleDao dao = PerazimDatabase.getInstance(context).bibleDao();
        return retrieve(dao, BibleVerseReader.create(context, dao), question);
    }

    /** Retrieves only from the integrity-checked bundled KJV asset, without opening the encrypted Room database. */
    @NonNull
    public static JSONArray retrieveVerifiedBundledKjv(@NonNull Context context, String question) {
        return OwnKnowledge.scriptureEvidence(context.getApplicationContext(), question);
    }

    static JSONArray retrieve(BibleDao dao, String question) throws Exception {
        return retrieve(dao, BibleVerseReader.mainOnly(dao), question);
    }

    static JSONArray retrieve(BibleDao dao, BibleVerseReader reader, String question) throws Exception {
        org.perazimchurch.app.ai.guide.BibleFollowUpContext.RetrievalQuery followUp =
                org.perazimchurch.app.ai.guide.BibleFollowUpContext.parseRetrievalQuestion(question);
        String currentQuestion = followUp.contextualFollowUp ? followUp.currentQuestion : question;
        String priorQuestion = followUp.contextualFollowUp ? followUp.priorUserQuestion : "";
        String searchQuestion = followUp.contextualFollowUp
                ? currentQuestion + " " + priorQuestion : question;
        if (searchQuestion == null || searchQuestion.trim().isEmpty() || !isScriptureRelated(searchQuestion)) {
            return new JSONArray();
        }
        BibleTranslationEntity translation = dao.getTranslationById(TRANSLATION_ID);
        if (translation == null || !"Public Domain".equalsIgnoreCase(translation.getLicenseInfo())) {
            return new JSONArray();
        }

        List<String> terms = queryTerms(searchQuestion);
        Map<Integer, String> names = new HashMap<>();
        List<BibleBookEntity> books = dao.getBooksByTranslation(TRANSLATION_ID);
        if (books != null) {
            for (BibleBookEntity book : books) {
                if (book.getName() != null) names.put(book.getBookNumber(), book.getName());
            }
        }

        int currentBook = namedBookNumber(currentQuestion, books);
        JSONArray priorCrossBookEvidence = null;
        JSONArray exactReference = retrieveExactReference(reader, books, currentQuestion);
        if (exactReference != null) return exactReference;
        JSONArray chapterReference = retrieveChapterContext(reader, books, currentQuestion);
        if (chapterReference != null) return chapterReference;
        // If the user names a new book, retrieve within that book instead of letting a prior turn's reference
        // become the answer to the current request. Pure referential follow-ups may still reload the prior citation.
        if (currentBook == 0 && !priorQuestion.isEmpty()) {
            JSONArray priorExactReference = retrieveExactReference(reader, books, priorQuestion);
            if (priorExactReference != null) return priorExactReference;
            JSONArray priorChapter = retrieveChapterContext(reader, books, priorQuestion);
            if (priorChapter != null) return priorChapter;
        }
        if (currentBook > 0 && followUp.contextualFollowUp && !priorQuestion.isEmpty()) {
            // Use the prior user's verified KJV citation only as concordance search material. The prior
            // assistant reply is never consulted, and results remain scoped to the current named book.
            priorCrossBookEvidence = retrieveExactReference(reader, books, priorQuestion);
            if (priorCrossBookEvidence == null) {
                priorCrossBookEvidence = retrieveChapterContext(reader, books, priorQuestion);
            }
            terms = queryTerms(currentQuestion);
            Set<String> bookWords = new HashSet<>();
            if (books != null) {
                for (BibleBookEntity book : books) {
                    if (book.getName() == null) continue;
                    for (String word : book.getName().toLowerCase(Locale.ROOT).split("\\s+")) {
                        bookWords.add(stem(word));
                    }
                }
            }
            terms.removeIf(term -> FOLLOW_UP_FRAME_WORDS.contains(term) || bookWords.contains(term));
            if (terms.isEmpty()) {
                StringBuilder verifiedPriorText = new StringBuilder();
                if (priorCrossBookEvidence != null) {
                    for (int i = 0; i < priorCrossBookEvidence.length(); i++) {
                        JSONObject item = priorCrossBookEvidence.optJSONObject(i);
                        if (item != null) verifiedPriorText.append(' ').append(item.optString("text", ""));
                    }
                }
                terms = queryTerms(verifiedPriorText.toString());
            }
        }
        if (terms.isEmpty()) return new JSONArray();

        Map<String, Candidate> candidates = new HashMap<>();
        for (int first = 0; first < terms.size(); first++) {
            for (int second = first + 1; second < terms.size(); second++) {
                addCandidates(candidates, names, reader.searchTerms(TRANSLATION_ID,
                        terms.get(first), terms.get(second)));
            }
        }
        // Pair search is precise but misses questions where a single rare name or place anchors the passage. Add
        // bounded single-term results, then rank by how informative the matched words are across the candidate set.
        for (String term : terms) addCandidates(candidates, names, reader.search(TRANSLATION_ID, term));

        Map<String, Integer> documentFrequency = new HashMap<>();
        for (Candidate candidate : candidates.values()) {
            candidate.tokens = normalizedTokens(candidate.verse.getText());
            for (String term : terms) if (candidate.tokens.contains(term)) {
                Integer count = documentFrequency.get(term);
                documentFrequency.put(term, count == null ? 1 : count + 1);
            }
        }
        for (Candidate candidate : candidates.values()) {
            for (String term : terms) {
                if (!candidate.tokens.contains(term)) continue;
                int frequency = documentFrequency.get(term);
                candidate.score += Math.log(31103.0 / (frequency + 1.0));
                candidate.matches++;
            }
        }

        List<Candidate> ranked = new ArrayList<>(candidates.values());
        if (currentBook > 0) {
            ranked.removeIf(candidate -> candidate.verse.getBookNumber() != currentBook);
        }
        Collections.sort(ranked, Comparator.comparingDouble((Candidate item) -> item.score).reversed()
                .thenComparing(Comparator.comparingInt((Candidate item) -> item.matches).reversed())
                .thenComparingInt(item -> item.verse.getBookNumber())
                .thenComparingInt(item -> item.verse.getChapterNumber())
                .thenComparingInt(item -> item.verse.getVerseNumber()));

        JSONArray evidence = new JSONArray();
        int characters = 0;
        // Keep both sides of a cross-book follow-up visible to the answerer: cap prior context at two
        // nearby KJV verses so the newly named book still contributes the majority of evidence slots.
        if (priorCrossBookEvidence != null) {
            for (int i = 0; i < Math.min(2, priorCrossBookEvidence.length()); i++) {
                JSONObject item = priorCrossBookEvidence.optJSONObject(i);
                if (item == null) continue;
                int entryChars = item.optString("text", "").length() + item.optString("location", "").length();
                if (entryChars > 600 || characters + entryChars > MAX_TOTAL_CHARS) continue;
                evidence.put(item);
                characters += entryChars;
            }
        }
        for (Candidate candidate : ranked) {
            String text = candidate.verse.getText().trim();
            String location = candidate.book + " " + candidate.verse.getChapterNumber()
                    + ":" + candidate.verse.getVerseNumber();
            int entryChars = text.length() + location.length();
            if (entryChars > 600 || characters + entryChars > MAX_TOTAL_CHARS) continue;
            JSONObject item = new JSONObject();
            item.put("sourceId", "Bible");
            item.put("title", "King James Version");
            item.put("authorityClass", "SCRIPTURE");
            item.put("version", TRANSLATION_ID);
            item.put("location", location);
            item.put("text", text);
            evidence.put(item);
            characters += entryChars;
            if (evidence.length() == MAX_PASSAGES) break;
        }
        return evidence;
    }

    /** One canonical book named in the current turn, or 0 when absent or ambiguous. */
    private static int namedBookNumber(String question, List<BibleBookEntity> books) {
        if (question == null || books == null || books.isEmpty()) return 0;
        List<BibleBookEntity> ordered = new ArrayList<>(books);
        ordered.removeIf(book -> book.getName() == null || book.getName().trim().isEmpty());
        ordered.sort(Comparator.comparingInt((BibleBookEntity book) -> book.getName().length()).reversed());
        StringBuilder names = new StringBuilder();
        for (BibleBookEntity book : ordered) {
            if (names.length() > 0) names.append('|');
            names.append(Pattern.quote(book.getName().trim()).replace(" ", "\\E\\\\s+\\Q"));
        }
        if (names.length() == 0) return 0;
        Matcher matcher = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])(?:" + names
                + ")(?![\\p{L}\\p{N}])").matcher(question);
        int found = 0;
        while (matcher.find()) {
            String name = matcher.group();
            for (BibleBookEntity book : ordered) {
                if (book.getName().equalsIgnoreCase(name)) {
                    if (found != 0 && found != book.getBookNumber()) return 0;
                    found = book.getBookNumber();
                    break;
                }
            }
        }
        return found;
    }

    public static boolean isScriptureRelated(String question) {
        if (question == null) return false;
        if (hasExplicitReference(question)) return true;
        String normalized = question.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        if (normalized.isEmpty()) return false;
        for (String term : normalized.split("\\s+")) if (SCRIPTURE_TERMS.contains(term)) return true;
        return hasCapitalisedBibleName(question);
    }

    /**
     * A capitalised word that is a Bible name (the KJV capitalises it mid-verse, or it is a curated Bible term), so
     * "Who were the Jebusites?" searches the Bible (validation prototype, 3 Dec). Word search then matches the name's stem
     * in the verse text, as it does for any other term.
     */
    static boolean hasCapitalisedBibleName(String question) {
        java.util.regex.Matcher word = java.util.regex.Pattern.compile("\\b[A-Z][a-z]{2,}\\b").matcher(question);
        while (word.find()) {
            if (org.perazimchurch.app.ai.library.BibleProperNames.isBibleName(word.group())) return true;
        }
        return false;
    }

    public static boolean hasExplicitReference(String question) {
        return question != null && REFERENCE_SHAPE.matcher(question).find();
    }

    private static JSONArray retrieveExactReference(BibleVerseReader dao, List<BibleBookEntity> books,
                                                    String question) throws Exception {
        if (books == null || books.isEmpty() || !REFERENCE_SHAPE.matcher(question).find()) return null;
        BibleBookEntity matchBook = null;
        int chapter = -1;
        int verseNumber = -1;
        int requestedEnd = -1;
        List<BibleBookEntity> referenceBooks = new ArrayList<>(books);
        Collections.sort(referenceBooks, Comparator.comparingInt(
                (BibleBookEntity book) -> book.getName() == null ? 0 : book.getName().length()).reversed());
        for (BibleBookEntity book : referenceBooks) {
            String name = book.getName();
            if (name == null || name.trim().isEmpty()) continue;
            StringBuilder namePattern = new StringBuilder();
            String[] words = name.trim().split("\\s+");
            for (int i = 0; i < words.length; i++) {
                if (i > 0) namePattern.append("\\s+");
                namePattern.append(Pattern.quote(words[i]));
            }
            Pattern exact = Pattern.compile("(?<![\\p{L}\\p{N}])" + namePattern
                    + "\\s+([1-9]\\d{0,2})(?::|\\s+)([1-9]\\d{0,2})(?:\\s*[-–]\\s*([1-9]\\d{0,2}))?(?!\\d)",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            Matcher matcher = exact.matcher(question);
            if (matcher.find()) {
                matchBook = book;
                chapter = Integer.parseInt(matcher.group(1));
                verseNumber = Integer.parseInt(matcher.group(2));
                String rangeEnd = matcher.group(3);
                if (rangeEnd != null) {
                    requestedEnd = Integer.parseInt(rangeEnd);
                    if (requestedEnd < verseNumber || requestedEnd - verseNumber + 1 > MAX_PASSAGES) {
                        return new JSONArray();
                    }
                }
                break;
            }
        }
        if (matchBook == null) return null;
        List<BibleVerseEntity> chapterVerses = dao.getVerses(TRANSLATION_ID, matchBook.getBookNumber(), chapter);
        if (chapterVerses == null || chapterVerses.isEmpty()) return new JSONArray();
        int targetIndex = -1;
        for (int i = 0; i < chapterVerses.size(); i++) {
            if (chapterVerses.get(i).getVerseNumber() == verseNumber) {
                targetIndex = i;
                break;
            }
        }
        if (targetIndex < 0) return new JSONArray();
        JSONArray evidence = new JSONArray();
        int requestedCount = requestedEnd < 0 ? 1 : requestedEnd - verseNumber + 1;
        int first = requestedCount == 1 ? Math.max(0, targetIndex - 1) : targetIndex;
        int last = requestedCount == 1 ? Math.min(chapterVerses.size() - 1, targetIndex + 1)
                : targetIndex + requestedCount - 1;
        if (last >= chapterVerses.size()) return new JSONArray();
        for (int i = targetIndex; i <= last && requestedCount > 1; i++) {
            if (chapterVerses.get(i).getVerseNumber() != verseNumber + i - targetIndex) return new JSONArray();
        }
        int characters = 0;
        for (int i = first; i <= last && evidence.length() < MAX_PASSAGES; i++) {
            BibleVerseEntity verse = chapterVerses.get(i);
            String text = verse.getText() == null ? "" : verse.getText().trim();
            if (text.isEmpty()) continue;
            String location = matchBook.getName() + " " + chapter + ":" + verse.getVerseNumber();
            int entryChars = text.length() + location.length();
            if (entryChars > 600 || characters + entryChars > MAX_TOTAL_CHARS) continue;
            JSONObject item = new JSONObject();
            item.put("sourceId", "Bible");
            item.put("title", "King James Version");
            item.put("authorityClass", "SCRIPTURE");
            item.put("version", TRANSLATION_ID);
            item.put("location", location);
            item.put("text", text);
            boolean requestedPassage = verse.getVerseNumber() >= verseNumber
                    && verse.getVerseNumber() <= (requestedEnd < 0 ? verseNumber : requestedEnd);
            item.put("citationEligible", requestedPassage);
            evidence.put(item);
            characters += entryChars;
        }
        return evidence;
    }

    /** Uses the named chapter itself as evidence before doing broad word search, especially for interpretive questions. */
    private static JSONArray retrieveChapterContext(BibleVerseReader reader, List<BibleBookEntity> books,
                                                    String question) throws Exception {
        String[] reference = ScriptureReferenceNormalizer.bookAndChapter(question);
        if (reference == null || books == null || books.isEmpty()) return null;
        int chapter;
        try {
            chapter = Integer.parseInt(reference[1]);
        } catch (NumberFormatException invalid) {
            return null;
        }
        BibleBookEntity match = null;
        for (BibleBookEntity book : books) {
            if (book.getName() != null && book.getName().equalsIgnoreCase(reference[0])) {
                match = book;
                break;
            }
        }
        if (match == null) return null;
        List<BibleVerseEntity> verses = reader.getVerses(TRANSLATION_ID, match.getBookNumber(), chapter);
        if (verses == null || verses.isEmpty()) return null;
        JSONArray evidence = new JSONArray();
        int characters = 0;
        for (BibleVerseEntity verse : verses) {
            if (evidence.length() >= MAX_PASSAGES) break;
            String text = verse.getText() == null ? "" : verse.getText().trim();
            if (text.isEmpty()) continue;
            String location = match.getName() + " " + chapter + ":" + verse.getVerseNumber();
            int entryChars = text.length() + location.length();
            if (entryChars > 600 || characters + entryChars > MAX_TOTAL_CHARS) continue;
            JSONObject item = new JSONObject();
            item.put("sourceId", "Bible");
            item.put("title", "King James Version");
            item.put("authorityClass", "SCRIPTURE");
            item.put("version", TRANSLATION_ID);
            item.put("location", location);
            item.put("text", text);
            item.put("citationEligible", true);
            evidence.put(item);
            characters += entryChars;
        }
        return evidence.length() == 0 ? null : evidence;
    }

    private static List<String> queryTerms(String query) {
        String normalized = query.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ");
        String[] tokens = normalized.trim().split("\\s+");
        List<String> terms = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String token : tokens) {
            String term = stem(token);
            if (term.length() < 3 || STOP_WORDS.contains(token) || STOP_WORDS.contains(term) || !seen.add(term)) continue;
            terms.add(term);
            if (terms.size() == MAX_TERMS) break;
        }
        return terms;
    }

    private static String stem(String token) {
        return KjvVerseText.normalizeSearchWord(token);
    }

    private static Set<String> normalizedTokens(String text) {
        Set<String> tokens = new HashSet<>();
        if (text == null) return tokens;
        String normalized = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        if (normalized.isEmpty()) return tokens;
        for (String token : normalized.split("\\s+")) tokens.add(stem(token));
        return tokens;
    }

    private static void addCandidates(Map<String, Candidate> candidates, Map<Integer, String> names,
                                      List<BibleVerseEntity> verses) {
        if (verses == null) return;
        for (BibleVerseEntity verse : verses) {
            if (verse == null || verse.getText() == null || verse.getText().trim().isEmpty()) continue;
            String id = verse.getBookNumber() + ":" + verse.getChapterNumber() + ":" + verse.getVerseNumber();
            if (candidates.containsKey(id)) continue;
            String book = names.get(verse.getBookNumber());
            if (book == null || verse.getChapterNumber() <= 0 || verse.getVerseNumber() <= 0) continue;
            candidates.put(id, new Candidate(book, verse));
        }
    }

    private static final class Candidate {
        final String book;
        final BibleVerseEntity verse;
        Set<String> tokens = Collections.emptySet();
        double score;
        int matches;

        Candidate(String book, BibleVerseEntity verse) {
            this.book = book;
            this.verse = verse;
        }
    }
}
