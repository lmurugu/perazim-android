package org.perazimchurch.app.ai.local;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Builds a llama.cpp grammar whose only possible citations are verified passages. */
final class CitationGrammar {
    private CitationGrammar() {}

    static String build(JSONArray evidence) {
        return build(evidence, 120);
    }

    static String build(JSONArray evidence, int maxAnswerChars) {
        return build(evidence, maxAnswerChars, 1);
    }

    static String build(JSONArray evidence, int maxAnswerChars, int minimumCitations) {
        return build(evidence, maxAnswerChars, minimumCitations, false);
    }

    /** Same citation rules as the one-sentence form; the answer is exactly two sentences when twoSentence is true. */
    static String build(JSONArray evidence, int maxAnswerChars, int minimumCitations, boolean twoSentence) {
        if (evidence == null || evidence.length() == 0) {
            throw new IllegalArgumentException("A citation grammar requires verified evidence.");
        }
        List<Citation> citations = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < evidence.length(); i++) {
            JSONObject source = evidence.optJSONObject(i);
            if (source != null && (!source.has("citationEligible") || source.optBoolean("citationEligible", false))) {
                Citation citation = new Citation(source.optString("sourceId"),
                        source.optString("version"), source.optString("location"));
                if (seen.add(key(citation))) citations.add(citation);
            }
        }
        return build(citations, maxAnswerChars, minimumCitations, twoSentence);
    }

    static String build(List<Citation> citations) {
        return build(citations, 120);
    }

    static String build(List<Citation> citations, int maxAnswerChars) {
        return build(citations, maxAnswerChars, 1);
    }

    /** Builds a grammar with one citation for passage-level answers or two for broad biblical teaching. */
    static String build(List<Citation> citations, int maxAnswerChars, int minimumCitations) {
        return build(citations, maxAnswerChars, minimumCitations, false);
    }

    /** Same checks and citation list; the answer is exactly two sentences when twoSentence is true. */
    static String build(List<Citation> citations, int maxAnswerChars, int minimumCitations, boolean twoSentence) {
        if (citations == null || citations.isEmpty()) {
            throw new IllegalArgumentException("A citation grammar requires verified evidence.");
        }
        if (maxAnswerChars < 1 || maxAnswerChars > 1000) {
            throw new IllegalArgumentException("The answer limit is invalid.");
        }
        if (minimumCitations < 1 || minimumCitations > 2) {
            throw new IllegalArgumentException("The citation minimum must be one or two.");
        }
        List<Citation> distinct = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Citation citation : citations) {
            if (citation != null && seen.add(key(citation))) distinct.add(citation);
        }
        if (distinct.size() < minimumCitations) {
            throw new IllegalArgumentException("Not enough distinct evidence for the requested citation minimum.");
        }
        StringBuilder grammar = new StringBuilder("root ::= answer \"\\n\" citations\n");
        if (twoSentence) {
            grammar.append(twoSentenceRule(maxAnswerChars));
        } else {
            int answerPrefixChars = Math.max(0, maxAnswerChars - 1);
            grammar.append("answer ::= [^\\n]{0,").append(answerPrefixChars).append("}[.!?]\n");
        }
        if (minimumCitations == 1) {
            grammar.append("citations ::= citation (\" \" citation)?\n");
        } else {
            grammar.append("citations ::= citation \" \" citation (\" \" citation)?\n");
        }
        grammar.append("citation ::= ");
        for (Citation source : distinct) {
            if (grammar.charAt(grammar.length() - 1) != ' ') grammar.append(" | ");
            grammar.append(literal("[" + source.sourceId + "@" + source.version + ": "
                    + source.location + "]"));
        }
        if (grammar.charAt(grammar.length() - 1) == ' ') {
            throw new IllegalArgumentException("No valid citation source is available.");
        }
        return grammar.toString();
    }

    /**
     * Exactly two sentences. Each sentence body is at most K characters, where K = (budget - 1) / 2 and K includes its
     * terminal punctuation, so two bodies and the space between them total at most 2K + 1, which is within the budget.
     * A body is either plain text of at most K characters, or one balanced quotation with at most P characters of prose
     * before it, at most S after it, and at most Q characters inside its marks, where P + S + Q + 3 = K at most. Quotation
     * marks appear only inside that one span, and no body holds terminal punctuation except its last character, so the
     * validator counts exactly two sentences after it strips quotations.
     */
    private static String twoSentenceRule(int maxAnswerChars) {
        int budget = Math.min(maxAnswerChars, TWO_SENTENCE_MAX_CHARS);
        int k = (budget - 1) / 2;
        if (k < 2) {
            throw new IllegalArgumentException("two-sentence budget too small: " + maxAnswerChars);
        }
        String plain = "[^.!?\\n“”\\\"]";
        StringBuilder rule = new StringBuilder("answer ::= sentence \" \" sentence\n");
        if (k < QUOTED_SENTENCE_MIN_CHARS) {
            rule.append("sentence ::= plain\n");
            rule.append("plain ::= ").append(plain).append("{1,").append(k - 1).append("} [.!?]\n");
        } else {
            int quote = Math.min(QUOTE_MAX_CHARS, (k - 3) / 2);
            int rest = k - 3 - quote;
            int before = rest / 2;
            int after = rest - before;
            rule.append("sentence ::= plain | quoted\n");
            rule.append("plain ::= ").append(plain).append("{1,").append(k - 1).append("} [.!?]\n");
            rule.append("quoted ::= ").append(span(plain, before)).append("quote ")
                    .append(span(plain, after)).append("[.!?]\n");
            rule.append("quote ::= \"“\" ").append(plain).append("{1,").append(quote).append("} \"”\"")
                    .append(" | \"\\\"\" ").append(plain).append("{1,").append(quote).append("} \"\\\"\"\n");
        }
        return rule.toString();
    }

    /** Prose span of at most max characters, or nothing when max is zero. */
    private static String span(String plain, int max) {
        return max == 0 ? "" : plain + "{0," + max + "} ";
    }

    /** Generation budget for two sentence bodies, not a cap on total output. The token limit and the unchanged validator still apply. */
    private static final int TWO_SENTENCE_MAX_CHARS = 300;

    /** One balanced quotation takes at most this many characters inside its marks. */
    private static final int QUOTE_MAX_CHARS = 60;

    /** Below this per-sentence budget there is no room for a quotation with prose around it, so only plain text is allowed. */
    private static final int QUOTED_SENTENCE_MIN_CHARS = 8;

    private static String key(Citation citation) {
        return citation.sourceId + "\u0000" + citation.version + "\u0000" + citation.location;
    }

    static final class Citation {
        final String sourceId;
        final String version;
        final String location;

        Citation(String sourceId, String version, String location) {
            this.sourceId = sourceId;
            this.version = version;
            this.location = location;
        }
    }

    private static String literal(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t") + "\"";
    }
}
