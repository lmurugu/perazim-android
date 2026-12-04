package org.perazimchurch.app.ai.reference;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Read-only access to the bundled lexicon ({@code assets/reference/lexicon-core.db.gz}, built by
 * {@code scripts/hermeneutics/build_core.py}). Every query is limited to lexicon sources in {@link ReferenceApprovals},
 * so an unapproved source is never returned. The ESV name forms in the names table are never read here.
 */
public final class LexiconIndex {

    private static final String TAG = "LexiconIndex";
    static final String ASSET = "reference/lexicon-core.db.gz";
    /** The build can store the same file already decompressed under this name (as it does for reference.db). */
    static final String ASSET_PLAIN = "reference/lexicon-core.db";
    /** Bump when the bundled database changes, so the unpacked copy is rebuilt. */
    static final String UNPACKED_NAME = "lexicon-core-v2.db";
    static final String BDB = "bdb-openscriptures";
    static final String TBESG = "step-tbesg";
    static final String TBESH = "step-tbesh";
    private static final Pattern DISPLAY_STRONGS = Pattern.compile("^([GH])0*(\\d+)([A-Z]?)$");
    /**
     * The only sources this index may return. Names, verse maps and token tables are not lexicons.
     * TBESH is left out of the release pack until Online Bible permission is confirmed (Q6).
     */
    static final List<String> SOURCES = Arrays.asList(TBESG, BDB);

    private final SQLiteDatabase db;

    private LexiconIndex(SQLiteDatabase db) {
        this.db = db;
    }

    /** Returns the index, or null when the bundled database is missing or cannot be opened. */
    public static LexiconIndex open(Context context) {
        if (context == null) return null;
        try {
            File file = unpack(context);
            if (file == null) return null;
            return new LexiconIndex(SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READONLY));
        } catch (Exception e) {
            Log.w(TAG, "Lexicon index unavailable", e);
            return null;
        }
    }

    private static File unpack(Context context) throws Exception {
        File dir = new File(context.getFilesDir(), "lexicon");
        File target = new File(dir, UNPACKED_NAME);
        if (target.isFile() && target.length() > 0) return target;
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        try (InputStream in = openAsset(context)) {
            File temp = new File(dir, UNPACKED_NAME + ".tmp");
            try (OutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            }
            if (!temp.renameTo(target)) throw new IllegalStateException("Could not place the lexicon database");
        } catch (FileNotFoundException missingAsset) {
            return null;
        }
        return target;
    }

    /**
     * Opens the bundled database, gunzipping it when the gzipped asset is present. Otherwise reads the
     * same file stored without the .gz suffix. A missing asset throws FileNotFoundException.
     */
    private static InputStream openAsset(Context context) throws java.io.IOException {
        try {
            return new GZIPInputStream(new BufferedInputStream(context.getAssets().open(ASSET)));
        } catch (FileNotFoundException gzippedMissing) {
            return new BufferedInputStream(context.getAssets().open(ASSET_PLAIN));
        }
    }

    /** Lexicon sources that are both lexicons and approved. */
    static List<String> approvedSources(ReferenceApprovals approvals) {
        List<String> ids = new ArrayList<>();
        if (approvals == null) return ids;
        for (String id : SOURCES) if (approvals.isApproved(id)) ids.add(id);
        return ids;
    }

    /** Entries for one key (a Strong's code or an exact original-script lemma) from approved lexicons only. */
    public List<ReferenceHit> lookup(LexiconKeys.Key key, ReferenceApprovals approvals, int limit) {
        List<ReferenceHit> out = new ArrayList<>();
        if (db == null || key == null || approvals == null || limit <= 0) return out;
        List<String> ids = approvedSources(approvals);
        if ("greek".equals(key.language)) ids.removeIf(id -> !TBESG.equals(id));
        if ("hebrew".equals(key.language)) ids.removeIf(id -> !TBESH.equals(id));
        if (ids.isEmpty()) return out;
        StringBuilder in = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) in.append(i == 0 ? "?" : ",?");
        List<String> args = new ArrayList<>();
        String match;
        int queryLimit = limit;
        if (key.strongs) {
            match = "(e.entry_id = ? OR e.entry_id LIKE ?)";
            args.add(key.value);
            args.add(key.value + "%");
        } else if (key.transliteration) {
            String prefix = key.value.substring(0, Math.min(4, key.value.length()));
            match = "e.translit IS NOT NULL AND lower(e.translit) LIKE ?";
            args.add(prefix + "%");
            // Diacritic and inflection matching happen in Java, so fetch a bounded candidate set first.
            queryLimit = Math.max(80, limit * 40);
        } else if (key.gloss) {
            match = "e.gloss IS NOT NULL AND lower(e.gloss) LIKE ?";
            args.add("%" + key.value.toLowerCase(java.util.Locale.ROOT) + "%");
            queryLimit = Math.max(250, limit * 100);
        } else {
            match = "e.lemma = ?";
            args.add(key.value);
        }
        args.addAll(ids);
        args.add(String.valueOf(queryLimit));
        String sql = "SELECT e.source_id, e.entry_id, e.lemma, e.translit, e.gloss, e.definition, s.licence "
                + "FROM lexicon_entries e JOIN sources s ON s.source_id = e.source_id "
                + "WHERE " + match + " AND e.source_id IN (" + in + ") "
                + "ORDER BY e.source_id, e.entry_id LIMIT ?";
        List<RankedHit> candidates = new ArrayList<>();
        try (Cursor c = db.rawQuery(sql, args.toArray(new String[0]))) {
            while (c.moveToNext()) {
                String sourceId = c.getString(0);
                String entryId = c.getString(1);
                String lemma = c.getString(2);
                String translit = c.getString(3);
                String gloss = c.getString(4);
                String definition = c.getString(5);
                int rank = 0;
                if (key.transliteration) {
                    int distance = editDistance(key.value, LexiconKeys.normalizeTransliteration(translit));
                    int allowed = key.value.length() >= 10 ? 2 : (key.value.length() >= 5 ? 1 : 0);
                    if (distance > allowed) continue;
                    rank = distance;
                } else if (key.gloss) {
                    rank = glossRank(key.value, gloss);
                    if (rank < 0) continue;
                }
                // Show the public Strong's number (G4102), not source-internal padding/suffixes (G04102G).
                String shownId = displayStrongsCode(entryId);
                String headword = shownId + (lemma == null || lemma.isEmpty() ? "" : " " + lemma)
                        + (translit == null || translit.isEmpty() ? "" : " (" + translit + ")");
                String text = "Meaning: " + (gloss == null ? "" : gloss) + ". "
                        + (definition == null ? "" : definition);
                ReferenceHit hit = new ReferenceHit(ReferenceHit.KIND_LEXICON, sourceId, title(sourceId), author(sourceId),
                        c.getString(6), "", headword, text, 0);
                candidates.add(new RankedHit(rank, hit));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Lexicon lookup failed", e);
        }
        candidates.sort((a, b) -> {
            int byRank = Integer.compare(a.rank, b.rank);
            if (byRank != 0) return byRank;
            return a.hit.headword.compareToIgnoreCase(b.hit.headword);
        });
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (RankedHit candidate : candidates) {
            String keyText = candidate.hit.sourceId + ":" + candidate.hit.headword.replaceFirst("\\s+\\([^)]*\\)$", "");
            if (!seen.add(keyText)) continue;
            out.add(candidate.hit);
            if (out.size() >= limit) break;
        }
        return out;
    }

    static String displayStrongsCode(String entryId) {
        if (entryId == null) return "";
        Matcher matcher = DISPLAY_STRONGS.matcher(entryId.trim());
        if (!matcher.matches()) return entryId;
        String prefix = matcher.group(1);
        String suffix = matcher.group(3);
        // STEP may add the language letter again to distinguish an internal row identifier from Strong's itself.
        if (!suffix.isEmpty() && !suffix.equals(prefix)) return entryId;
        try {
            return prefix + Integer.parseInt(matcher.group(2));
        } catch (NumberFormatException ignored) {
            return entryId;
        }
    }

    private static final class RankedHit {
        final int rank;
        final ReferenceHit hit;
        RankedHit(int rank, ReferenceHit hit) { this.rank = rank; this.hit = hit; }
    }

    /** A gloss must match whole words, so "faith" does not silently resolve to "faithfulness". */
    private static int glossRank(String query, String gloss) {
        String q = normalizeEnglish(query);
        String g = normalizeEnglish(gloss);
        if (q.isEmpty() || g.isEmpty()) return -1;
        if (g.equals(q)) return 0;
        if (g.startsWith(q + " ") || g.endsWith(" " + q) || g.contains(" " + q + " ")) return 1;
        for (String term : q.split(" ")) {
            if (term.length() < 2 || !java.util.Arrays.asList(g.split(" ")).contains(term)) return -1;
        }
        return 2;
    }

    private static String normalizeEnglish(String value) {
        return value == null ? "" : value.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ").replaceAll("\\s+", " ").trim();
    }

    private static int editDistance(String a, String b) {
        if (a == null || b == null) return Integer.MAX_VALUE;
        int[] previous = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] current = new int[b.length() + 1];
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            previous = current;
        }
        return previous[b.length()];
    }

    static String title(String sourceId) {
        if (TBESG.equals(sourceId)) return "Translators Brief Lexicon, Greek (STEP Bible)";
        if (TBESH.equals(sourceId)) return "Translators Brief Lexicon, Hebrew (STEP Bible)";
        if (BDB.equals(sourceId)) return "Brown-Driver-Briggs Hebrew Lexicon (OpenScriptures)";
        return "Lexicon";
    }

    static String author(String sourceId) {
        if (TBESG.equals(sourceId) || TBESH.equals(sourceId)) return "STEPBible.org, Tyndale House Cambridge";
        if (BDB.equals(sourceId)) return "OpenScriptures Hebrew Lexicon project";
        return "";
    }

    public void close() {
        if (db != null && db.isOpen()) db.close();
    }
}
