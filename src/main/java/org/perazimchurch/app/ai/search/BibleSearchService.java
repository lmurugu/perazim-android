package org.perazimchurch.app.ai.search;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.perazimchurch.app.ai.library.KjvVerseText;
import org.perazimchurch.app.ai.reference.ReferenceHit;
import org.perazimchurch.app.ai.reference.ReferenceLookup;
import org.perazimchurch.app.data.interlinear.GreekInterlinearStore;
import org.perazimchurch.app.data.interlinear.GlossMatch;
import org.perazimchurch.app.data.interlinear.HebrewInterlinearStore;
import org.perazimchurch.app.data.interlinear.StrongsStore;
import org.perazimchurch.app.domain.model.InterlinearWord;
import org.perazimchurch.app.domain.model.StrongsEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The one on-device search behind the Bible tab and the Assistant. It plans the question with {@link QueryPlanner}, then
 * gathers three kinds of labelled evidence and never generates text:
 * <ul>
 * <li>KJV verses ranked by the bundled index (coverage first, then repeat frequency), bounded to {@link #TOP_K};</li>
 * <li>approved dictionary entries whose headword exists in the bundled reference database, matched by the word or its
 * singular or plural form, with the matched form recorded;</li>
 * <li>Strong's entries for interlinear gloss matches of each word, with the definition copied from the bundled Strong's file.</li>
 * </ul>
 * When none of these supports the question, the result abstains. The Assistant receives the same items through
 * {@link #evidenceFor}, and the model answers only from them.
 */
public final class BibleSearchService {

    /** The most KJV hits one search returns. */
    public static final int TOP_K = 20;
    /** The most KJV hits the Assistant's evidence carries, so the prompt stays within its budget. */
    public static final int ASSISTANT_KJV_HITS = 5;
    private static final int DICTIONARY_PER_FORM = 2;
    private static final int STRONGS_PER_TERM = 2;
    private static final int MAX_ENTRIES = 8;

    /** One ranked verse: its reference, its verbatim KJV text, and how many of the plan's terms it contains. */
    public static final class Hit {
        public final String reference;
        public final String text;
        public final int termsMatched;

        Hit(String reference, String text, int termsMatched) {
            this.reference = reference;
            this.text = text;
            this.termsMatched = termsMatched;
        }
    }

    /**
     * A labelled non-Scripture entry. {@code kind} is {@code DICTIONARY} (an approved dictionary headword) or {@code STRONGS}
     * (a Strong's number). {@code text} is the source's own text, never generated. {@code matchedVia} is the query word or
     * the singular or plural form that matched.
     */
    public static final class Entry {
        public final String kind;
        public final String source;
        public final String label;
        public final String headword;
        public final String matchedVia;
        public final String text;

        Entry(String kind, String source, String label, String headword, String matchedVia, String text) {
            this.kind = kind;
            this.source = source;
            this.label = label;
            this.headword = headword;
            this.matchedVia = matchedVia;
            this.text = text;
        }
    }

    /** The result of one search. {@code abstained} is true when there is no verse and no labelled entry. */
    public static final class Result {
        public final QueryPlan plan;
        public final List<Hit> hits;
        public final List<Entry> entries;
        public final boolean abstained;
        public final String reason;

        Result(QueryPlan plan, List<Hit> hits, List<Entry> entries, boolean abstained, String reason) {
            this.plan = plan;
            this.hits = Collections.unmodifiableList(hits);
            this.entries = Collections.unmodifiableList(entries);
            this.abstained = abstained;
            this.reason = reason;
        }
    }

    private BibleSearchService() {}

    /** Searches the KJV, the approved dictionary and Strong's for one question or search. Safe to call on a worker thread. */
    public static Result search(Context context, String query) {
        return search(context, query, TOP_K);
    }

    /**
     * As {@link #search(Context, String)}, but every KJV verse that meets the coverage rule is returned, not only the top
     * {@link #TOP_K}. The Bible tab uses this so its list can show every match.
     */
    public static Result searchAll(Context context, String query) {
        return search(context, query, Integer.MAX_VALUE);
    }

    private static Result search(Context context, String query, int maxHits) {
        QueryPlan plan = QueryPlanner.plan(query);
        if (!plan.hasTerms()) {
            return new Result(plan, new ArrayList<Hit>(), new ArrayList<Entry>(), true, "no content words to search for");
        }
        List<Hit> hits = kjvHits(KjvVerseText.load(context), plan, maxHits);
        List<Entry> entries = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String term : plan.terms) {
            for (String form : forms(term)) {
                for (ReferenceHit hit : ReferenceLookup.dictionaryHits(context, form, DICTIONARY_PER_FORM)) {
                    String key = hit.sourceId + "|" + hit.headword;
                    if (!seen.add(key) || entries.size() >= MAX_ENTRIES) continue;
                    entries.add(new Entry("DICTIONARY", hit.sourceId,
                            hit.title + ": " + hit.headword + " (matched " + form + ")", hit.headword, form,
                            hit.text));
                }
            }
            for (Entry entry : strongsEntries(context, term)) {
                if (entries.size() >= MAX_ENTRIES) break;
                entries.add(entry);
            }
        }
        boolean abstained = hits.isEmpty() && entries.isEmpty();
        return new Result(plan, hits, entries, abstained,
                abstained ? "no verse or approved entry covers the content words"
                        : "KJV hits plus labelled reference entries");
    }

    /**
     * True when one KJV verse contains every content term of the question. The gate before a scope refusal uses this: a
     * question whose words all occur in one verse is a Scripture question. Partial matches return false.
     */
    public static boolean allTermsInOneVerse(Context context, String query) {
        QueryPlan plan = QueryPlanner.plan(query);
        if (!plan.hasTerms()) return false;
        // A capitalised Bible name in the question (not the first word) keeps the scope refusal in place.
        String[] raw = query.split("[^\\p{L}]+");
        for (int i = 1; i < raw.length; i++) {
            if (!raw[i].isEmpty() && Character.isUpperCase(raw[i].charAt(0))
                    && org.perazimchurch.app.ai.library.BibleProperNames.isBibleName(raw[i])) {
                return false;
            }
        }
        // Several words must appear as one phrase in a verse; separate common words meeting in a verse do not count.
        StringBuilder phrase = new StringBuilder();
        for (String term : plan.terms) {
            if (phrase.length() > 0) phrase.append("\\W+");
            phrase.append("\\b").append(java.util.regex.Pattern.quote(term)).append("\\w*");
        }
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(phrase.toString(),
                java.util.regex.Pattern.CASE_INSENSITIVE);
        List<KjvVerseText.Found> ranked = KjvVerseText.load(context).findAnyWordsRanked(plan.terms, TOP_K * 4);
        for (KjvVerseText.Found found : ranked) {
            if (pattern.matcher(found.text).find()) return true;
        }
        return false;
    }

    /** The KJV-only search over an index that is already loaded (kept for callers that have no Android context). */
    public static Result search(KjvVerseText kv, String query) {
        QueryPlan plan = QueryPlanner.plan(query);
        if (!plan.hasTerms()) {
            return new Result(plan, new ArrayList<Hit>(), new ArrayList<Entry>(), true, "no content words to search for");
        }
        List<Hit> hits = kjvHits(kv, plan, TOP_K);
        boolean abstained = hits.isEmpty();
        return new Result(plan, hits, new ArrayList<Entry>(), abstained,
                abstained ? "no verse covers enough of the content words" : "ranked by coverage and repeat frequency");
    }

    /**
     * The evidence the Assistant passes to the model for this question: the same KJV hits and labelled entries as the Bible
     * tab, as the JSON items the model prompt already reads. Entries are context only, never citable as Scripture.
     */
    public static JSONArray evidenceFor(Context context, String query) {
        Result result = search(context, query);
        JSONArray out = new JSONArray();
        try {
            int kjv = 0;
            for (Hit hit : result.hits) {
                if (kjv++ >= ASSISTANT_KJV_HITS) break;
                out.put(new JSONObject()
                        .put("sourceId", "Bible")
                        .put("title", "King James Version")
                        .put("authorityClass", "SCRIPTURE")
                        .put("version", "KJV")
                        .put("location", hit.reference)
                        .put("text", hit.text)
                        .put("citationEligible", true));
            }
            for (Entry entry : result.entries) {
                out.put(new JSONObject()
                        .put("sourceId", entry.kind.equals("STRONGS") ? "Strongs" : "Reference:" + entry.source)
                        .put("title", entry.label)
                        .put("authorityClass", "REFERENCE")
                        .put("location", entry.headword)
                        .put("text", entry.text)
                        .put("citationEligible", false));
            }
        } catch (JSONException e) {
            return new JSONArray();
        }
        return out;
    }

    private static List<Hit> kjvHits(KjvVerseText kv, QueryPlan plan, int maxHits) {
        int required = plan.terms.size() <= 1 ? 1 : (int) Math.ceil(plan.terms.size() / 2.0);
        int pool = maxHits == Integer.MAX_VALUE ? Integer.MAX_VALUE : maxHits * 4;
        List<KjvVerseText.Found> ranked = kv.findAnyWordsRanked(plan.terms, pool);
        List<Hit> hits = new ArrayList<>();
        for (KjvVerseText.Found found : ranked) {
            int matched = 0;
            for (String term : plan.terms) {
                if (KjvVerseText.verseContainsWord(found.text, term)) matched++;
            }
            if (matched < required) continue;
            hits.add(new Hit(found.label, found.text, matched));
            if (hits.size() >= maxHits) break;
        }
        return hits;
    }

    /** The word itself, then its singular or plural form, so a query and a headword that differ by a suffix still meet. */
    static List<String> forms(String term) {
        List<String> forms = new ArrayList<>();
        forms.add(term);
        if (term.length() > 3 && term.endsWith("s") && !term.endsWith("ss")) {
            forms.add(term.substring(0, term.length() - 1));
        } else if (term.length() > 2) {
            forms.add(term + "s");
        }
        return forms;
    }

    private static List<Entry> strongsEntries(Context context, String term) {
        List<Entry> out = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        // Each form of the word, so a plural query reaches a singular gloss (and the reverse). The matched form is recorded.
        for (String form : forms(term)) {
            addCodes(codes, GreekInterlinearStore.findByGloss(context, form), "G", out, context, form);
            addCodes(codes, HebrewInterlinearStore.findByGloss(context, form), "H", out, context, form);
        }
        return out;
    }

    private static void addCodes(Set<String> codes, List<GlossMatch> matches, String prefix, List<Entry> out,
                                 Context context, String term) {
        if (matches == null) return;
        int taken = 0;
        for (GlossMatch match : matches) {
            if (taken >= STRONGS_PER_TERM) break;
            InterlinearWord word = match.word;
            if (word == null || word.getStrongsNumber() <= 0) continue;
            String code = prefix + word.getStrongsNumber();
            if (!codes.add(code)) continue;
            StrongsEntry entry = StrongsStore.getEntry(context, code);
            if (entry == null || entry.getDefinition() == null || entry.getDefinition().trim().isEmpty()) continue;
            taken++;
            out.add(new Entry("STRONGS", "strongs", "Strong's " + code + " (" + entry.getOriginal() + ", "
                    + entry.getTransliteration() + ")", code, term, entry.getDefinition()));
        }
    }
}
