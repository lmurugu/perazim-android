package org.perazimchurch.app.ai.guide;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;
import org.perazimchurch.app.ai.local.ReplyStatus;
import org.perazimchurch.app.ai.remote.ConversationHistory;

/** Narrow context bridge for short referential Bible follow-ups in the current saved conversation. */
public final class BibleFollowUpContext {
    private static final String RETRIEVAL_CONTEXT_PREFIX = "PERAZIM_BIBLE_FOLLOW_UP_RETRIEVAL_V1\n";
    private static final Pattern REFERENTIAL_FOLLOW_UP = Pattern.compile(
            "^(?:(?:and|so|but)\\s+)?(?:what|why|how|who|where|when|can|could|does|did|is|are|tell me|explain)\\b"
                    + ".{0,120}\\b(?:this|that|it|they|them|he|she|him|her|his|those|these|same|mean|show|earlier|above)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BIBLE_REFERENCE = Pattern.compile(
            "\\b(?:[1-3]\\s+)?[A-Z][a-z]+(?:\\s+[A-Z][a-z]+){0,2}\\s+\\d{1,3}:\\d{1,3}(?:[-–]\\d{1,3})?\\b");
    private static final Pattern SOURCE_CITATION = Pattern.compile("\\[[^\\]]{1,180}@[A-Za-z0-9._-]{1,60}:[^\\]]{1,180}\\]");
    private static final Pattern QUOTED_TEXT = Pattern.compile("[\"“][^\"”]{1,360}[\"”]");
    private static final Pattern SOURCE_SECTION = Pattern.compile("(?i)\\b(?:scripture|sources):");
    private static final Pattern REFUSAL_REPLY = Pattern.compile(
            "^(?:i am designed specifically|i don.t have a fully checked explanation|"
                    + "i can.t answer this one well yet|i cannot verify|the local model )",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BIBLE_TOPIC = Pattern.compile(
            "\\b(?:bible|scripture|scriptures|king james|kjv|gospel|psalm|genesis|exodus|leviticus|numbers|deuteronomy|"
                    + "joshua|judges|ruth|samuel|kings|chronicles|ezra|nehemiah|esther|job|proverbs|ecclesiastes|isaiah|"
                    + "jeremiah|lamentations|ezekiel|daniel|hosea|joel|amos|obadiah|jonah|micah|nahum|habakkuk|zephaniah|"
                    + "haggai|zechariah|malachi|matthew|mark|luke|john|acts|romans|corinthians|galatians|ephesians|"
                    + "philippians|colossians|thessalonians|timothy|titus|philemon|hebrews|james|peter|jude|revelation)\\b",
            Pattern.CASE_INSENSITIVE);

    private BibleFollowUpContext() {}

    /** True only when the short follow-up is safe and the latest saved exchange is clearly Bible-grounded. */
    public static boolean isEligible(String question, List<ConversationHistory.Turn> history) {
        if (question == null || question.trim().isEmpty() || history == null || history.size() < 2
                || !REFERENTIAL_FOLLOW_UP.matcher(question.trim()).find()
                || !GuideConversationPrivacy.mayRetain(question)) return false;
        Exchange exchange = latestExchange(history);
        if (exchange == null || !GuideConversationPrivacy.mayRetain(exchange.question)
                || !GuideConversationPrivacy.mayRetainBibleAnswer(exchange.question, exchange.answer)) return false;
        // A prior assistant refusal must not erase the user's Bible question from follow-up context.
        // The question supplies the referent; any answer remains untrusted context and is never evidence.
        return BIBLE_REFERENCE.matcher(exchange.answer).find() || BIBLE_TOPIC.matcher(exchange.question).find();
    }

    /** Small, explicit retrieval and model context. Prior assistant wording is context, never source evidence. */
    public static String modelQuestion(String question, List<ConversationHistory.Turn> history) {
        if (!isEligible(question, history)) return question == null ? "" : question.trim();
        Exchange exchange = latestExchange(history);
        // Keep the preceding answer's meaning so words such as "that" have a referent. Strip its quotes and
        // references, label it unverified, and retrieve fresh evidence for the current answer. This prevents
        // dropping conversational meaning while also preventing a previous citation from becoming evidence.
        String priorReply = contextOnlyAnswer(exchange.answer);
        String prior = "PRIOR USER QUESTION (context only; not evidence): \""
                + bounded(exchange.question, 180) + "\".";
        if (!priorReply.isEmpty()) {
            prior += " PRIOR ASSISTANT REPLY (unverified context only): \""
                    + bounded(priorReply, 180) + "\".";
        }
        // The locked guide already tells the model that conversation is context, never evidence. Keep this envelope
        // compact so the current question and fresh retrieved passages remain visible within the small model budget.
        return prior + " CURRENT USER QUESTION: \"" + bounded(question, 140) + "\".";
    }

    /** Search context includes the previous user question, never the previous assistant's unverified answer. */
    public static String retrievalQuestion(String question, List<ConversationHistory.Turn> history) {
        if (question == null) return "";
        if (!isEligible(question, history)) return question.trim();
        Exchange exchange = latestExchange(history);
        if (exchange == null) return question.trim();
        try {
            JSONObject payload = new JSONObject();
            payload.put("priorUserQuestion", bounded(exchange.question, 180));
            payload.put("currentUserQuestion", bounded(question, 140));
            return RETRIEVAL_CONTEXT_PREFIX + payload;
        } catch (JSONException impossible) {
            // Android's JSONObject only rejects unsupported value types; both values above are strings.
            return question.trim();
        }
    }

    /** Parse the retrieval-only envelope. It intentionally contains no previous assistant text. */
    public static RetrievalQuery parseRetrievalQuestion(String question) {
        if (question == null || !question.startsWith(RETRIEVAL_CONTEXT_PREFIX)) {
            return new RetrievalQuery("", question == null ? "" : question, false);
        }
        try {
            JSONObject payload = new JSONObject(question.substring(RETRIEVAL_CONTEXT_PREFIX.length()));
            String prior = payload.optString("priorUserQuestion", "").trim();
            String current = payload.optString("currentUserQuestion", "").trim();
            if (current.isEmpty()) return new RetrievalQuery("", question, false);
            return new RetrievalQuery(prior, current, true);
        } catch (JSONException invalid) {
            return new RetrievalQuery("", question, false);
        }
    }

    public static final class RetrievalQuery {
        public final String priorUserQuestion;
        public final String currentQuestion;
        public final boolean contextualFollowUp;

        private RetrievalQuery(String priorUserQuestion, String currentQuestion, boolean contextualFollowUp) {
            this.priorUserQuestion = priorUserQuestion;
            this.currentQuestion = currentQuestion;
            this.contextualFollowUp = contextualFollowUp;
        }
    }

    /** The prior user question is summarized in modelQuestion; do not feed an unverified prior answer as evidence. */
    public static List<ConversationHistory.Turn> modelHistory(String question,
                                                               List<ConversationHistory.Turn> history) {
        return isEligible(question, history) ? Collections.emptyList()
                : history == null ? Collections.emptyList() : new ArrayList<>(history);
    }

    private static Exchange latestExchange(List<ConversationHistory.Turn> history) {
        String answer = null;
        for (int i = history.size() - 1; i >= 0; i--) {
            ConversationHistory.Turn turn = history.get(i);
            if (turn == null) continue;
            if (answer == null && "assistant".equals(turn.role)) {
                answer = turn.text;
            } else if (answer != null && "user".equals(turn.role)) {
                return new Exchange(turn.text, answer);
            }
        }
        return null;
    }

    private static String bounded(String text, int length) {
        String clean = text == null ? "" : text.trim();
        return clean.substring(0, Math.min(clean.length(), length));
    }

    private static String contextOnlyAnswer(String answer) {
        String clean = answer == null ? "" : answer.trim();
        if (ReplyStatus.of(clean) != null || REFUSAL_REPLY.matcher(clean).find()) return "";
        java.util.regex.Matcher sourceSection = SOURCE_SECTION.matcher(clean);
        if (sourceSection.find()) clean = clean.substring(0, sourceSection.start());
        clean = SOURCE_CITATION.matcher(clean).replaceAll(" ");
        clean = QUOTED_TEXT.matcher(clean).replaceAll(" ");
        clean = BIBLE_REFERENCE.matcher(clean).replaceAll(" ");
        clean = clean.replaceAll("(?i)\\b(?:king james version|source: king james version|bible@kjv)\\b", " ")
                .replaceAll("\\s+", " ").trim();
        return clean.isEmpty() ? "The previous reply did not provide a checked explanation." : clean;
    }

    private static final class Exchange {
        final String question;
        final String answer;
        Exchange(String question, String answer) {
            this.question = question;
            this.answer = answer;
        }
    }
}
