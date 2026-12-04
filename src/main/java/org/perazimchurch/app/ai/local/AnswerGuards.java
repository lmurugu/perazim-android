package org.perazimchurch.app.ai.local;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Generic wording checks for an own-knowledge answer. {@link OwnKnowledge#acceptDetailed} runs them after the
 * citation and evidence checks.
 *
 * <p>Each check targets a failure class found in the 2026-12-01 development replay: unsupported claims about the
 * library, answers on topics the doctrine registry marks UNDECIDED, answers that repeat the question, and broken
 * final punctuation. The checks read wording and registry status only. They never decide whether a claim is true,
 * and they never treat word overlap between an answer and a verse as proof that a claim is supported.
 */
final class AnswerGuards {
    private AnswerGuards() {}

    static final String MALFORMED_FINAL_TEXT = "malformed-final-text";
    static final String LIBRARY_CLAIM = "library-claim-unsupported";
    static final String UNDECIDED_TOPIC = "undecided-doctrine-topic";
    static final String PROMPT_ECHO = "prompt-echo";
    static final String DOCTRINE_STATUS_CLAIM = "doctrine-status-claim";

    /** Consecutive words an answer must share with the question before it counts as repeating the question. */
    static final int ECHO_RUN_WORDS = 7;

    /**
     * Broken punctuation: a stop followed by a comma or colon, doubled marks, empty brackets, and a dangling ending where a
     * connector is followed by a comma or colon and then a stop. A connector followed by a comma mid-sentence is a valid clause
     * ("... know of, so the passage continues") and is not flagged.
     */
    private static final Pattern BROKEN_PUNCTUATION = Pattern.compile(
            "[.!?]\\s*[,;:]|[,;:]{2,}|\\(\\s*\\)|\\[\\s*\\]|\\s[;:]\\s*$|\\b(?:and|or|of|the|to)\\s*[,;:]\\s*[.!?]",
            Pattern.CASE_INSENSITIVE);

    /** Any mention of a library or knowledge base. Own-knowledge turns show Scripture only, so no library text backs such a claim. */
    private static final Pattern LIBRARY_MENTION = Pattern.compile(
            "\\blibrar(?:y|ies)\\b(?!\\s+of\\s+(?:\\d+\\s+|sixty-six\\s+)?books)|\\bknowledge[- ]base\\b|\\bregistry\\b",
            Pattern.CASE_INSENSITIVE);

    /**
     * Doctrine status belongs to the registry, which the app reads itself. An own-knowledge answer must not describe a topic as
     * under review, unsettled, pending or draft.
     */
    private static final Pattern DOCTRINE_STATUS_WORDING = Pattern.compile(
            "\\bunder review\\b|\\bnot (?:yet )?(?:a )?settled\\b|\\bsettled (?:perazim )?(?:doctrine|position|teaching)\\b"
                    + "|\\b(?:draft|pending) (?:wording|review|approval)\\b|\\bpending (?:levi|review)\\b",
            Pattern.CASE_INSENSITIVE);

    /** Quoted spans and citation markers, which are removed before comparing an answer with its question. */
    private static final Pattern QUOTED_OR_CITED = Pattern.compile(
            "[“\"][^”\"]{1,400}[”\"]|\\[Bible@KJV: [^\\]]+\\]", Pattern.CASE_INSENSITIVE);

    /**
     * Registry topics whose status is UNDECIDED in src/main/assets/ai/library/doctrine/positions.json, keyed by registry
     * id. A unit test checks that every UNDECIDED id has an entry here. An answer that names one of these topics is
     * blocked; the guard does not pick a position on the topic.
     */
    static final Map<String, Pattern> UNDECIDED_TOPICS;

    static {
        Map<String, Pattern> m = new LinkedHashMap<>();
        m.put("women-in-ministry", topic(
                "women in (?:ministry|leadership)|women (?:pastor|preach|elder|deacon|lead)\\w*|women teaching (?:men|the men|over men)"
                        + "|female (?:pastor|preacher|elder)s?|ordain\\w* women|women'?s ordination"));
        m.put("divorce-remarriage", topic("divorc\\w*|remarr\\w*"));
        m.put("tithing", topic("tithe\\w*|tithing"));
        m.put("alcohol", topic("alcohol\\w*|drunk\\w*|drunkenness|intoxicat\\w*|strong drink|wine"));
        m.put("healing-in-atonement", topic(
                "heal\\w*\\W+(?:\\w+\\W+){0,6}atonement|atonement\\W+(?:\\w+\\W+){0,6}heal\\w*|physical healing"));
        m.put("evolution-age-of-earth", topic(
                "evolution\\w*|evolv\\w*|age of (?:the )?(?:earth|universe)|young earth|old earth|(?:millions|billions) of years|big bang"));
        m.put("sexuality", topic(
                "sexualit\\w*|homosexu\\w*|same[- ]sex|gay|lgbt\\w*|transgender|gender identity"));
        // "infallible" is left out on purpose: Acts 1:3 (KJV) says "infallible proofs", and that is not an inerrancy claim.
        m.put("inerrancy-formulation", topic("inerran\\w*|inerrancy"));
        m.put("final-punishment", topic(
                "final punishment|eternal punishment|everlasting punishment|annihilat\\w*|conditional immortality"
                        + "|eternal conscious\\w*|conscious torment|hell"));
        UNDECIDED_TOPICS = Collections.unmodifiableMap(m);
    }

    private static Pattern topic(String alternatives) {
        return Pattern.compile("\\b(?:" + alternatives + ")\\b", Pattern.CASE_INSENSITIVE);
    }

    /** Returns the reason an answer fails a wording check, or null when no check applies. */
    static String check(String text, String question, String prose) {
        if (text == null) return null;
        if (brokenPunctuation(prose == null ? text : prose)) return MALFORMED_FINAL_TEXT;
        // A question that asks what the library says cannot be answered from own knowledge, so it is refused in the same way.
        if (LIBRARY_MENTION.matcher(text).find() || (question != null && LIBRARY_MENTION.matcher(question).find())) {
            return LIBRARY_CLAIM;
        }
        if (DOCTRINE_STATUS_WORDING.matcher(text).find()) return DOCTRINE_STATUS_CLAIM;
        // A question on an UNDECIDED topic is refused here even when the answer avoids the topic words: the model must not
        // take a position on it, so the reply falls back to the no-position path.
        if (undecidedTopicIn(question) != null || undecidedTopicIn(text) != null) return UNDECIDED_TOPIC;
        if (repeatsQuestion(text, question)) return PROMPT_ECHO;
        return null;
    }

    static boolean brokenPunctuation(String prose) {
        return prose != null && BROKEN_PUNCTUATION.matcher(prose).find();
    }

    /** Returns the registry id of the first UNDECIDED topic that the text names, or null. */
    static String undecidedTopicIn(String text) {
        if (text == null) return null;
        // Quoted spans must be exact KJV wording (OwnKnowledge checks that), so a topic word inside a quotation is
        // Scripture being cited, not the model's own position. Only the model's own wording is checked here.
        String ownWording = QUOTED_OR_CITED.matcher(text).replaceAll(" ");
        for (Map.Entry<String, Pattern> entry : UNDECIDED_TOPICS.entrySet()) {
            if (entry.getValue().matcher(ownWording).find()) return entry.getKey();
        }
        return null;
    }

    /** True when the answer repeats {@link #ECHO_RUN_WORDS} words of the question in the same order. Quotes and citations are ignored. */
    static boolean repeatsQuestion(String text, String question) {
        if (text == null || question == null) return false;
        List<String> questionWords = wordsOutsideQuotes(question);
        List<String> answerWords = wordsOutsideQuotes(text);
        if (questionWords.size() < ECHO_RUN_WORDS || answerWords.size() < ECHO_RUN_WORDS) return false;
        Set<String> runs = new HashSet<>();
        for (int i = 0; i + ECHO_RUN_WORDS <= questionWords.size(); i++) {
            runs.add(String.join(" ", questionWords.subList(i, i + ECHO_RUN_WORDS)));
        }
        for (int i = 0; i + ECHO_RUN_WORDS <= answerWords.size(); i++) {
            if (runs.contains(String.join(" ", answerWords.subList(i, i + ECHO_RUN_WORDS)))) return true;
        }
        return false;
    }

    private static List<String> wordsOutsideQuotes(String value) {
        String stripped = QUOTED_OR_CITED.matcher(value).replaceAll(" ");
        List<String> words = new ArrayList<>();
        for (String word : stripped.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}']+")) {
            if (!word.isEmpty()) words.add(word);
        }
        return words;
    }
}
