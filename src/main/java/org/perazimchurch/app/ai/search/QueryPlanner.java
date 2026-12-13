package org.perazimchurch.app.ai.search;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a typed question or search into a {@link QueryPlan}: classifies the intent, drops question and request filler, and
 * keeps the content words and their adjacent pairs as phrase fragments. It is pure Java with no Android or index access, so
 * the same plan drives the Bible tab and the Assistant. Filler is generic English and request wording only; no topic word is
 * listed here, and nothing is answered from the plan itself.
 */
public final class QueryPlanner {

    /** The most content terms one plan keeps, so a long question cannot widen the search without bound. */
    static final int MAX_TERMS = 8;

    private static final int MIN_TERM_LENGTH = 3;
    private static final int MAX_PHRASE_CHARS = 120;

    private static final Pattern QUOTED = Pattern.compile("\"([^\"]{2,120})\"|“([^”]{2,120})”");
    private static final Pattern STORY_CUE = Pattern.compile(
            "\\b(?:story|stories|account|narrative|event|happened|when did)\\b");
    private static final Pattern TOPIC_CUE = Pattern.compile(
            "\\b(?:teach|teaches|taught|say about|says about|talk about|talks about|mean|means|meaning|concept|doctrine|"
                    + "explain|define|what is|what does)\\b");

    /** Question wording and request words that carry no topic. */
    private static final Set<String> FILLER = new HashSet<>(Arrays.asList(
            "where", "what", "when", "who", "whom", "whose", "which", "why", "how", "do", "does", "did", "done", "is", "are",
            "was", "were", "be", "been", "am", "can", "could", "should", "would", "will", "shall", "may", "might", "must",
            "i", "me", "my", "we", "us", "our", "you", "your", "it", "its", "they", "them", "their", "he", "him", "his",
            "she", "her", "the", "a", "an", "of", "in", "on", "at", "to", "for", "from", "by", "with", "about", "and", "or",
            "but", "if", "so", "than", "then", "that", "this", "these", "those", "there", "here", "any", "some", "all", "not",
            "no", "yes", "please", "find", "see", "show", "tell", "look", "search", "read", "say", "says", "said", "teach",
            "teaches", "taught", "mean", "means", "meaning", "bible", "scripture", "scriptures", "verse", "verses", "passage",
            "passages", "story", "stories", "account", "narrative", "define", "explain", "concept", "doctrine", "topic",
            "sentence", "quote", "quotes", "words", "word", "phrase", "phrases", "remember", "remembered", "somewhere",
            "anywhere", "up", "out", "into", "over", "under", "happened", "event", "talk", "talks", "about"));

    private QueryPlanner() {}

    /** Plans one question or search. A null or blank query gives an {@link QueryPlan.Intent#EMPTY} plan. */
    public static QueryPlan plan(String query) {
        List<String> phrases = new ArrayList<>();
        String rest = query == null ? "" : query.trim();
        Matcher quoted = QUOTED.matcher(rest);
        boolean hasQuote = false;
        while (quoted.find()) {
            hasQuote = true;
            String phrase = quoted.group(1) != null ? quoted.group(1) : quoted.group(2);
            phrases.add(clip(phrase.trim().toLowerCase(Locale.ROOT)));
        }
        // Quotation marks mark the phrase; its words are still content words, so the whole question is tokenised.
        String lower = rest.toLowerCase(Locale.ROOT);

        // Tokens keep their question order. Filler breaks adjacency, so a phrase fragment never spans a filler word.
        List<String> terms = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        List<String> pairs = new ArrayList<>();
        String previous = null;
        for (String token : lower.split("[^\\p{L}]+")) {
            if (token.isEmpty()) continue;
            if (token.length() < MIN_TERM_LENGTH || FILLER.contains(token)) {
                if (!dropped.contains(token) && !token.isEmpty()) dropped.add(token);
                previous = null;
                continue;
            }
            if (!terms.contains(token)) terms.add(token);
            if (previous != null) pairs.add(clip(previous + " " + token));
            previous = token;
        }
        if (terms.size() > MAX_TERMS) terms = new ArrayList<>(terms.subList(0, MAX_TERMS));
        phrases.addAll(pairs);
        if (terms.isEmpty() && phrases.isEmpty()) {
            return new QueryPlan(QueryPlan.Intent.EMPTY, terms, phrases, dropped);
        }

        QueryPlan.Intent intent;
        if (terms.isEmpty()) {
            intent = QueryPlan.Intent.EMPTY;
        } else if (hasQuote) {
            intent = QueryPlan.Intent.WORD_OR_PHRASE;
        } else if (STORY_CUE.matcher(lower).find()) {
            intent = QueryPlan.Intent.PASSAGE_OR_STORY;
        } else if (TOPIC_CUE.matcher(lower).find()) {
            intent = QueryPlan.Intent.TOPIC_OR_CONCEPT;
        } else {
            intent = terms.size() <= 2 ? QueryPlan.Intent.WORD_OR_PHRASE : QueryPlan.Intent.TOPIC_OR_CONCEPT;
        }
        return new QueryPlan(intent, terms, phrases, dropped);
    }

    private static String clip(String text) {
        return text.length() <= MAX_PHRASE_CHARS ? text : text.substring(0, MAX_PHRASE_CHARS);
    }
}
