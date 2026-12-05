package org.perazimchurch.app.ai.library;

import android.content.Context;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Verbatim King James Version text from the full bundled KJV (assets/bible/text/KJV.tsv.gz, 31,102 verses, the same
 * file the Bible reader and the knowledge library use). A verse that is not in the file is reported as missing,
 * never filled in from memory.
 */
public final class KjvVerseText {
    static final String KJV_TSV = "bible/text/KJV.tsv.gz";
    static final String MANIFEST = "bible/kjv_manifest.json";
    static final String RANGE_INDEX = "ai/library/scripture/kjv-verse-counts.json";
    static final int EXPECTED_BOOK_COUNT = 66;
    static final int EXPECTED_VERSE_COUNT = 31102;

    /** In canonical order, as the file is read. */
    private final Map<String, String> verses = new LinkedHashMap<>();
    private final Map<String, Integer> bookNumbers = new HashMap<>();
    private final Map<Integer, String> bookNames = new HashMap<>();
    /** Number of KJV verses containing each token, computed once while the bundled text is loaded. */
    private final Map<String, Integer> documentFrequency = new HashMap<>();
    private boolean complete;
    private String loadError;

    /** One verse found by a phrase search: its reference label and its verbatim text. */
    public static final class Found {
        public final String label;
        public final String text;

        Found(String label, String text) {
            this.label = label;
            this.text = text;
        }
    }

    private KjvVerseText() {}

    /** Parses a TSV for search fixtures. Production loads use the verified overload below. */
    public static KjvVerseText fromTsv(InputStream tsv, String manifestJson) throws IOException, JSONException {
        return parse(tsv, manifestJson, null);
    }

    /** Parses the bundled TSV and checks its content hash and full verse coverage against the generated range index. */
    public static KjvVerseText fromTsv(InputStream tsv, String manifestJson, String rangeIndexJson)
            throws IOException, JSONException {
        if (rangeIndexJson == null) throw new JSONException("missing KJV range index");
        return parse(tsv, manifestJson, rangeIndexJson);
    }

    private static KjvVerseText parse(InputStream tsv, String manifestJson, String rangeIndexJson)
            throws IOException, JSONException {
        KjvVerseText out = new KjvVerseText();
        JSONArray books = new JSONArray(manifestJson);
        JSONObject rangeIndex = rangeIndexJson == null ? null : new JSONObject(rangeIndexJson);
        JSONArray indexedBooks = rangeIndex == null ? null : rangeIndex.getJSONArray("books");
        if (rangeIndex != null && (books.length() != EXPECTED_BOOK_COUNT
                || indexedBooks.length() != EXPECTED_BOOK_COUNT)) {
            throw new IOException("KJV manifest and range index must both contain 66 books");
        }
        for (int i = 0; i < books.length(); i++) {
            JSONObject b = books.getJSONObject(i);
            int number = b.getInt("bookNumber");
            String name = b.getString("name");
            if (number != i + 1 || name.trim().isEmpty()) {
                throw new IOException("KJV manifest is not in canonical book order at row " + (i + 1));
            }
            if (indexedBooks != null) {
                JSONObject indexed = indexedBooks.getJSONObject(i);
                if (indexed.getInt("book") != number || !name.equals(indexed.getString("name"))) {
                    throw new IOException("KJV manifest and verse index disagree for book " + number);
                }
                if (b.getInt("chapterCount") != indexed.getJSONArray("chapterVerseCounts").length()) {
                    throw new IOException("KJV manifest and verse index disagree on chapter count for " + name);
                }
            }
            out.bookNumbers.put(name.toLowerCase(Locale.ROOT), number);
            out.bookNames.put(number, name);
        }
        MessageDigest digest = sha256Digest();
        if (rangeIndex != null && digest == null) throw new IOException("SHA-256 is unavailable");
        InputStream counted = digest == null ? tsv : new DigestInputStream(tsv, digest);
        long rows = 0;
        int expectedBook = 1;
        int expectedChapter = 1;
        int expectedVerse = 1;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(counted, StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                String[] f = line.split("\t", 4);
                if (f.length < 4 || f[3].trim().isEmpty()) {
                    throw new IOException("Malformed KJV TSV row " + (rows + 1));
                }
                int book;
                int chapter;
                int verse;
                try {
                    book = Integer.parseInt(f[0]);
                    chapter = Integer.parseInt(f[1]);
                    verse = Integer.parseInt(f[2]);
                } catch (NumberFormatException invalid) {
                    throw new IOException("Invalid reference in KJV TSV row " + (rows + 1), invalid);
                }
                if (indexedBooks != null) {
                    if (expectedBook > EXPECTED_BOOK_COUNT) {
                        throw new IOException("KJV TSV contains verses beyond the canonical 66 books");
                    }
                    JSONArray expectedCounts = indexedBooks.getJSONObject(expectedBook - 1)
                            .getJSONArray("chapterVerseCounts");
                    if (book != expectedBook || chapter != expectedChapter || verse != expectedVerse) {
                        throw new IOException("KJV TSV gap, duplicate or out-of-order row " + (rows + 1)
                                + ": found " + book + ":" + chapter + ":" + verse + ", expected "
                                + expectedBook + ":" + expectedChapter + ":" + expectedVerse);
                    }
                    if (expectedVerse == expectedCounts.getInt(expectedChapter - 1)) {
                        expectedVerse = 1;
                        expectedChapter++;
                        if (expectedChapter > expectedCounts.length()) {
                            expectedBook++;
                            expectedChapter = 1;
                        }
                    } else {
                        expectedVerse++;
                    }
                }
                String id = key(book, chapter, verse);
                if (out.verses.put(id, f[3]) != null) throw new IOException("Duplicate KJV verse " + id);
                rows++;
                java.util.Set<String> tokens = new java.util.HashSet<>();
                for (String token : normalise(f[3]).trim().split(" ")) {
                    tokens.add(normalizeSearchWord(token));
                }
                tokens.remove("");
                for (String token : tokens) {
                    Integer frequency = out.documentFrequency.get(token);
                    out.documentFrequency.put(token, frequency == null ? 1 : frequency + 1);
                }
            }
        }
        if (rangeIndex != null) {
            int expectedRows = rangeIndex.getInt("totalVerses");
            if (expectedRows != EXPECTED_VERSE_COUNT || rows != expectedRows || expectedBook != EXPECTED_BOOK_COUNT + 1) {
                throw new IOException("KJV TSV is incomplete: loaded " + rows + " of " + expectedRows
                        + " indexed verses across 66 books");
            }
            String expectedHash = rangeIndex.optString("sourceTextSha256", "");
            if (expectedHash.isEmpty() || !expectedHash.equalsIgnoreCase(hex(digest.digest()))) {
                throw new IOException("KJV TSV text SHA-256 does not match the generated index");
            }
            out.complete = true;
        } else {
            out.complete = rows == EXPECTED_VERSE_COUNT && books.length() == EXPECTED_BOOK_COUNT;
        }
        return out;
    }

    private static KjvVerseText cached;

    /** Loads and verifies the bundled full KJV once. A failed check returns an explicitly incomplete table. */
    public static synchronized KjvVerseText load(Context context) {
        if (cached != null) return cached;
        try (InputStream tsv = org.perazimchurch.app.data.local.seeder.BibleAssets.openText(context, KJV_TSV)) {
            cached = fromTsv(tsv, read(context, MANIFEST), read(context, RANGE_INDEX));
        } catch (Exception e) {
            cached = empty();
            cached.loadError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return cached;
    }

    /** Parses the same files from the source tree, for the JVM tests and the evaluation harness. */
    public static KjvVerseText fromFiles(java.io.File tsvGz, java.io.File manifest) throws IOException, JSONException {
        try (InputStream in = new java.util.zip.GZIPInputStream(new java.io.FileInputStream(tsvGz))) {
            byte[] manifestBytes;
            try (InputStream m = new java.io.FileInputStream(manifest)) {
                manifestBytes = org.perazimchurch.app.ai.IoCompat.readAll(m);
            }
            java.io.File rangeIndex = new java.io.File(manifest.getParentFile().getParentFile(),
                    "ai/library/scripture/kjv-verse-counts.json");
            byte[] rangeBytes;
            try (InputStream ranges = new java.io.FileInputStream(rangeIndex)) {
                rangeBytes = org.perazimchurch.app.ai.IoCompat.readAll(ranges);
            }
            return fromTsv(in, new String(manifestBytes, StandardCharsets.UTF_8),
                    new String(rangeBytes, StandardCharsets.UTF_8));
        }
    }

    private static KjvVerseText empty() {
        return new KjvVerseText();
    }

    public boolean isComplete() { return complete; }

    public String loadError() { return loadError == null ? "" : loadError; }

    private static MessageDigest sha256Digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { return null; }
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) out.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return out.toString();
    }

    /** The book number for a canonical name, or -1 when the name is not in the manifest. */
    public int bookNumber(String name) {
        if (name == null) return -1;
        Integer n = bookNumbers.get(name.toLowerCase(Locale.ROOT));
        return n == null ? -1 : n;
    }

    /**
     * Verses whose text contains the phrase, in canonical order, with their verbatim KJV text. Words are compared
     * ignoring case and punctuation. Returns an empty list when the phrase is blank or not in the file.
     */
    public List<Found> findPhrase(String phrase, int limit) {
        List<Found> out = new ArrayList<>();
        String needle = normalise(phrase);
        if (needle.trim().isEmpty() || limit <= 0) return out;
        for (Map.Entry<String, String> e : verses.entrySet()) {
            if (!normalise(e.getValue()).contains(needle)) continue;
            String[] k = e.getKey().split(":");
            String book = bookNames.get(Integer.parseInt(k[0]));
            out.add(new Found((book == null ? k[0] : book) + " " + k[1] + ":" + k[2], e.getValue()));
            if (out.size() >= limit) break;
        }
        return out;
    }

    /** Verses that contain every one of the words as whole words (ignoring case), in canonical order, up to limit. */
    public List<Found> findAllWords(List<String> words, int limit) {
        List<Found> out = new ArrayList<>();
        if (words == null || words.isEmpty() || limit <= 0) return out;
        for (Map.Entry<String, String> e : verses.entrySet()) {
            java.util.Set<String> tokens = new java.util.HashSet<>(java.util.Arrays.asList(normalise(e.getValue()).trim().split(" ")));
            boolean all = true;
            for (String w : words) if (!tokens.contains(w.toLowerCase(Locale.ROOT))) { all = false; break; }
            if (!all) continue;
            out.add(labelled(e));
            if (out.size() >= limit) break;
        }
        return out;
    }

    /**
     * Verses that contain every one of the words, shortest first, so a short verse that names the subject ranks above a long
     * one that happens to contain the same words. Returns at most limit verses, with verbatim KJV text.
     */
    public List<Found> findAllWordsRanked(List<String> words, int limit) {
        List<Map.Entry<String, String>> matches = new ArrayList<>();
        if (words == null || words.isEmpty() || limit <= 0) return new ArrayList<>();
        for (Map.Entry<String, String> e : verses.entrySet()) {
            java.util.Set<String> tokens = new java.util.HashSet<>(java.util.Arrays.asList(normalise(e.getValue()).trim().split(" ")));
            boolean all = true;
            for (String w : words) if (!tokens.contains(w.toLowerCase(Locale.ROOT))) { all = false; break; }
            if (all) matches.add(e);
        }
        matches.sort((a, b) -> Integer.compare(a.getValue().length(), b.getValue().length()));
        List<Found> out = new ArrayList<>();
        for (Map.Entry<String, String> e : matches) {
            if (out.size() >= limit) break;
            out.add(labelled(e));
        }
        return out;
    }

    /**
     * Ranks KJV verses by their overlap with the supplied topic words. Unlike {@link #findAllWordsRanked}, this does not
     * require every question word to occur in the same verse. Rarer matching words carry more weight, and a verse matching
     * several topic words ranks above one matching only a common word. This is retrieval evidence, not an interpretation.
     */
    public List<Found> findAnyWordsRanked(List<String> words, int limit) {
        return findAnyWordsRanked(words, limit, -1);
    }

    /** As {@link #findAnyWordsRanked(List, int)}, but limits matches to one canonical book. */
    public List<Found> findAnyWordsRankedInBook(List<String> words, int limit, int bookNumber) {
        if (bookNumber < 1 || bookNumber > EXPECTED_BOOK_COUNT) return new ArrayList<>();
        return findAnyWordsRanked(words, limit, bookNumber);
    }

    private List<Found> findAnyWordsRanked(List<String> words, int limit, int bookNumber) {
        if (words == null || words.isEmpty() || limit <= 0 || verses.isEmpty()) return new ArrayList<>();
        List<String> terms = new ArrayList<>();
        for (String word : words) {
            if (word == null) continue;
            String term = normalizeSearchWord(word);
            if (term.length() < 2 || terms.contains(term)) continue;
            terms.add(term);
        }
        if (terms.isEmpty()) return new ArrayList<>();

        final class Scored {
            final Map.Entry<String, String> verse;
            final double score;
            final int matches;
            Scored(Map.Entry<String, String> verse, double score, int matches) {
                this.verse = verse;
                this.score = score;
                this.matches = matches;
            }
        }
        List<Scored> matches = new ArrayList<>();
        final double corpusSize = Math.max(1, verses.size());
        for (Map.Entry<String, String> entry : verses.entrySet()) {
            if (bookNumber > 0) {
                int entryBook = Integer.parseInt(entry.getKey().substring(0, entry.getKey().indexOf(':')));
                if (entryBook != bookNumber) continue;
            }
            java.util.Set<String> tokens = new java.util.HashSet<>();
            for (String token : normalise(entry.getValue()).trim().split(" ")) {
                tokens.add(normalizeSearchWord(token));
            }
            double score = 0.0;
            int count = 0;
            for (String term : terms) {
                if (!tokens.contains(term)) continue;
                int frequency = documentFrequency.containsKey(term) ? documentFrequency.get(term) : 0;
                score += Math.log((corpusSize + 1.0) / (frequency + 1.0));
                count++;
            }
            if (count == 0) continue;
            // Reward coverage so two relevant terms beat one rare but incidental hit.
            score += 1.5 * count / terms.size();
            matches.add(new Scored(entry, score, count));
        }
        matches.sort((a, b) -> {
            int byScore = Double.compare(b.score, a.score);
            if (byScore != 0) return byScore;
            int byCoverage = Integer.compare(b.matches, a.matches);
            if (byCoverage != 0) return byCoverage;
            return Integer.compare(a.verse.getValue().length(), b.verse.getValue().length());
        });
        List<Found> out = new ArrayList<>();
        for (Scored item : matches) {
            if (out.size() >= limit) break;
            out.add(labelled(item.verse));
        }
        return out;
    }

    /** The canonical book name for a book number, or an empty string. */
    public String bookName(int bookNumber) {
        String name = bookNames.get(bookNumber);
        return name == null ? "" : name;
    }

    /** Exact-word occurrences (ignoring case and punctuation) in the whole Bible, or in one book when bookNumber >= 0. */
    public WordHits wordHits(String word, int bookNumber, int listLimit) {
        String target = word == null ? "" : word.toLowerCase(Locale.ROOT);
        int occurrences = 0;
        int verseCount = 0;
        List<Found> listed = new ArrayList<>();
        if (target.isEmpty()) return new WordHits(0, 0, listed);
        for (Map.Entry<String, String> e : verses.entrySet()) {
            String[] k = e.getKey().split(":");
            if (bookNumber >= 0 && Integer.parseInt(k[0]) != bookNumber) continue;
            int n = 0;
            for (String token : normalise(e.getValue()).trim().split(" ")) if (token.equals(target)) n++;
            if (n == 0) continue;
            occurrences += n;
            verseCount++;
            if (listed.size() < listLimit) listed.add(labelled(e));
        }
        return new WordHits(occurrences, verseCount, listed);
    }

    /** The occurrence count, the number of verses, and the first verses in canonical order. */
    public static final class WordHits {
        public final int occurrences;
        public final int verseCount;
        public final List<Found> verses;

        WordHits(int occurrences, int verseCount, List<Found> verses) {
            this.occurrences = occurrences;
            this.verseCount = verseCount;
            this.verses = verses;
        }
    }

    private Found labelled(Map.Entry<String, String> e) {
        String[] k = e.getKey().split(":");
        String book = bookNames.get(Integer.parseInt(k[0]));
        return new Found((book == null ? k[0] : book) + " " + k[1] + ":" + k[2], e.getValue());
    }

    /** Lowercase words separated by single spaces, with a space at each end, so phrases match whole words only. */

    public static boolean verseContainsWord(String text, String word) {
        String target = normalizeSearchWord(word);
        if (target.isEmpty()) return false;
        String stem = target.length() >= 6 ? target.substring(0, 5) : null;
        for (String token : normalise(text).trim().split(" ")) {
            String normalized = normalizeSearchWord(token);
            if (normalized.equals(target)) return true;
            if (stem != null && normalized.length() >= 5 && normalized.startsWith(stem)) return true;
        }
        return false;
    }

    static String normalise(String text) {
        if (text == null) return " ";
        return " " + text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim() + " ";
    }

    /**
     * Conservative English inflection normalization shared by query terms and KJV index tokens.
     * It handles common plurals and -ing/-ed forms (for example, tithing/tithes/tithe) without
     * changing the verbatim verse text. Exact-word lookup APIs deliberately do not use this.
     */
    public static String normalizeSearchWord(String word) {
        if (word == null) return "";
        String token = word.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (token.length() > 6 && token.endsWith("ies")) {
            token = token.substring(0, token.length() - 3) + "y";
        } else if (token.length() > 6 && token.endsWith("ing")) {
            token = token.substring(0, token.length() - 3);
            if (token.length() > 3 && token.charAt(token.length() - 1) == token.charAt(token.length() - 2)) {
                token = token.substring(0, token.length() - 1);
            }
        } else if (token.length() > 5 && token.endsWith("ed")) {
            token = token.substring(0, token.length() - 2);
            if (token.length() > 3 && token.charAt(token.length() - 1) == token.charAt(token.length() - 2)) {
                token = token.substring(0, token.length() - 1);
            }
            if (token.endsWith("i")) token = token.substring(0, token.length() - 1) + "y";
        } else if (token.length() > 5 && token.endsWith("es")) {
            token = token.substring(0, token.length() - 2);
        } else if (token.length() > 4 && token.endsWith("s")
                && !token.endsWith("ss") && !token.endsWith("us") && !token.endsWith("is")) {
            token = token.substring(0, token.length() - 1);
        }
        // Normalize silent-e pairs such as hope/hoping and tithe/tithing to the same search key.
        if (token.length() > 3 && token.endsWith("e")) token = token.substring(0, token.length() - 1);
        return token;
    }

    /** The verse text as written in the file, or null when the verse is not in the file. */
    public String verse(int book, int chapter, int verse) {
        return verses.get(key(book, chapter, verse));
    }

    private static String key(int book, int chapter, int verse) {
        return book + ":" + chapter + ":" + verse;
    }

    private static String read(Context context, String path) throws IOException {
        try (InputStream in = context.getAssets().open(path)) {
            return new String(org.perazimchurch.app.ai.IoCompat.readAll(in), StandardCharsets.UTF_8);
        }
    }
}
