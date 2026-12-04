package org.perazimchurch.app.ai.guide;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Small encrypted cache of already-checked local model replies. Keys are hashes of the complete model input. */
public final class GuideAnswerCache {
    static final String FILE = "answer-cache.bin";
    static final int MAX_ENTRIES = 40;
    static final long MAX_AGE_MILLIS = 30L * 24L * 60L * 60L * 1000L;
    private static final Pattern CONTEXTUAL_FOLLOW_UP = Pattern.compile(
            "^\\s*(?:and\\b|also\\b|but\\b|so\\b|then\\b|what about\\b|how about\\b|"
                    + "what do you mean\\b|tell me more\\b|go on\\b|continue\\b|elaborate\\b|"
                    + "expand on that\\b|why is that\\b|why did he\\b|why did she\\b|why did they\\b|"
                    + "why does that\\b|why does it\\b|what did he\\b|what did she\\b|what did they\\b|"
                    + "what does that\\b|what does it\\b|who is he\\b|who is she\\b|who are they\\b|"
                    + "where is that\\b|what happened next\\b)"
                    + "|(?:what|why|how|where|who|when)\\b.{0,35}\\b(?:that|this|those|these|he|she|they|them|his|her|their)\\b"
                    + "|\\b(?:that|this|those|these) (?:verse|passage|story|answer|point)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern EXPLICIT_VERSE_SEARCH = Pattern.compile(
            "\\bwhere (?:in the bible )?is it written\\b", Pattern.CASE_INSENSITIVE);
    private final GuideVault vault;
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
    private boolean loaded;

    private static final class Entry {
        final String answer;
        final long createdAt;
        Entry(String answer, long createdAt) { this.answer = answer; this.createdAt = createdAt; }
    }

    public GuideAnswerCache(GuideVault vault) {
        this.vault = vault;
    }

    /**
     * Avoid replaying an answer whose meaning depends on earlier turns. Standalone questions may reuse a checked reply;
     * follow-ups are always generated from their current conversational context.
     */
    public static boolean isCacheableQuestion(String question) {
        if (!GuideConversationPrivacy.mayRetain(question)) return false;
        if (EXPLICIT_VERSE_SEARCH.matcher(question).find()) return true;
        return !CONTEXTUAL_FOLLOW_UP.matcher(question).find();
    }

    public synchronized String get(String completeModelInput, String question, long now) {
        if (!isCacheableQuestion(question) || completeModelInput == null) return null;
        ensureLoaded();
        String key = key(completeModelInput);
        Entry entry = entries.get(key);
        if (entry == null) return null;
        if (now < entry.createdAt || now - entry.createdAt > MAX_AGE_MILLIS) {
            entries.remove(key);
            persist();
            return null;
        }
        // Refresh insertion order so active answers survive the bounded-cache eviction.
        entries.remove(key);
        entries.put(key, entry);
        persist();
        return entry.answer;
    }

    public synchronized void put(String completeModelInput, String question, String answer, long now) {
        if (vault == null || !isCacheableQuestion(question) || completeModelInput == null
                || answer == null || answer.trim().isEmpty() || !GuideConversationPrivacy.mayRetain(answer)) return;
        ensureLoaded();
        entries.remove(key(completeModelInput));
        entries.put(key(completeModelInput), new Entry(answer, now));
        purgeExpired(now);
        while (entries.size() > MAX_ENTRIES) entries.remove(entries.keySet().iterator().next());
        persist();
    }

    public synchronized void clear() {
        entries.clear();
        loaded = true;
        if (vault != null) vault.delete(FILE);
    }

    public synchronized void remove(String completeModelInput) {
        if (completeModelInput == null) return;
        ensureLoaded();
        if (entries.remove(key(completeModelInput)) != null) persist();
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        if (vault == null) return;
        String data = vault.read(FILE);
        if (data == null) return;
        try {
            JSONArray array = new JSONObject(data).optJSONArray("entries");
            if (array == null) return;
            int start = Math.max(0, array.length() - MAX_ENTRIES);
            for (int i = start; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                String key = item.optString("key");
                String answer = item.optString("answer");
                if (key.matches("[0-9a-f]{64}") && !answer.isEmpty() && answer.length() <= 5000) {
                    entries.put(key, new Entry(answer, item.optLong("at", 0L)));
                }
            }
        } catch (Exception ignored) {
            entries.clear();
        }
    }

    private void purgeExpired(long now) {
        Iterator<Map.Entry<String, Entry>> iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            long created = iterator.next().getValue().createdAt;
            if (now < created || now - created > MAX_AGE_MILLIS) iterator.remove();
        }
    }

    private void persist() {
        if (vault == null) return;
        try {
            JSONArray array = new JSONArray();
            for (Map.Entry<String, Entry> item : entries.entrySet()) {
                array.put(new JSONObject().put("key", item.getKey()).put("answer", item.getValue().answer)
                        .put("at", item.getValue().createdAt));
            }
            vault.write(FILE, new JSONObject().put("version", 1).put("entries", array).toString());
        } catch (Exception ignored) {
            // A cache write is optional; it never changes whether a verified answer can be shown.
        }
    }

    private static String key(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(64);
            for (byte b : digest) out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return out.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
