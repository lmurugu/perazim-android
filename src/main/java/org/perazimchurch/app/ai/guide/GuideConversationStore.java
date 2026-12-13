package org.perazimchurch.app.ai.guide;

import org.json.JSONArray;
import org.json.JSONObject;
import org.perazimchurch.app.ai.local.ReplyProvenance;
import org.perazimchurch.app.ai.remote.ConversationHistory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Encrypted, bounded assistant transcript plus the separate short context window used by the model. */
public final class GuideConversationStore {
    static final String FILE = "conversation.bin";
    static final int MAX_MESSAGES = 100;
    static final int MAX_MESSAGE_CHARS = 1800;
    private final GuideVault vault;
    private final List<Message> messages = new ArrayList<>();
    private final ConversationHistory modelHistory = new ConversationHistory();
    private boolean omitNextAssistant;
    private String pendingEligibleQuestion;

    public static final class Message {
        public final String role;
        public final String text;
        public final String badge;
        public final ReplyProvenance provenance;
        public final long timestamp;

        Message(String role, String text, ReplyProvenance provenance, long timestamp) {
            this.role = role;
            this.text = text;
            this.provenance = provenance;
            this.badge = "assistant".equals(role) ? ReplyProvenance.badgeText(provenance) : null;
            this.timestamp = timestamp;
        }
    }

    public GuideConversationStore(GuideVault vault) {
        this.vault = vault;
        load();
    }

    public synchronized List<Message> messages() {
        return Collections.unmodifiableList(new ArrayList<>(messages));
    }

    public synchronized void append(String role, String text, String badge, long timestamp) {
        ReplyProvenance provenance = "assistant".equals(role)
                ? ReplyProvenance.fromLegacyBadge(badge) : null;
        appendWithProvenance(role, text, provenance, timestamp);
    }

    public synchronized void appendWithProvenance(String role, String text,
                                                   ReplyProvenance provenance, long timestamp) {
        if (!("user".equals(role) || "assistant".equals(role))) return;
        String cleanText = bounded(text, MAX_MESSAGE_CHARS);
        if (cleanText.isEmpty()) return;
        if ("user".equals(role)) {
            omitNextAssistant = !GuideConversationPrivacy.mayRetain(cleanText);
            pendingEligibleQuestion = omitNextAssistant ? null : cleanText;
            if (omitNextAssistant) return;
        } else if (omitNextAssistant) {
            omitNextAssistant = false;
            pendingEligibleQuestion = null;
            return;
        } else if ("assistant".equals(role)) {
            boolean publicBibleAnswer = provenance != null
                    && provenance.layer == ReplyProvenance.Layer.SCRIPTURE_KJV
                    && GuideConversationPrivacy.mayRetainBibleAnswer(pendingEligibleQuestion, cleanText);
            if (!publicBibleAnswer && !GuideConversationPrivacy.mayRetain(cleanText)) {
                pendingEligibleQuestion = null;
                return;
            }
            pendingEligibleQuestion = null;
        }
        messages.add(new Message(role, cleanText, provenance, timestamp));
        trimMessages();
        persist();
    }

    /** Only eligible model exchanges enter this smaller prompt-context window. */
    public synchronized void addModelExchange(String question, String answer) {
        if (!GuideConversationPrivacy.mayRetainExchange(question, answer)) return;
        modelHistory.addExchange(question, answer);
        persist();
    }

    /** Checked KJV exchanges can support a safe follow-up even when the passage describes grief or death. */
    public synchronized void addBibleLookupExchange(String question, String answer) {
        if (!GuideConversationPrivacy.mayRetainBibleAnswer(question, answer)) return;
        modelHistory.addExchange(question, answer);
        persist();
    }

    public synchronized List<ConversationHistory.Turn> modelTurns() {
        return modelHistory.snapshot();
    }

    public synchronized boolean modelHistoryIsEmpty() {
        return modelHistory.isEmpty();
    }

    /** Removes prompt context after sensitive or private routes while preserving eligible saved history. */
    public synchronized void clearModelHistory() {
        modelHistory.clear();
        persist();
    }

    public synchronized void clearConversation() {
        messages.clear();
        modelHistory.clear();
        if (vault != null) vault.delete(FILE);
    }

    private void load() {
        if (vault == null) return;
        String encoded = vault.read(FILE);
        if (encoded == null || encoded.trim().isEmpty()) return;
        boolean sanitized = false;
        try {
            JSONObject root = new JSONObject(encoded);
            JSONArray transcript = root.optJSONArray("messages");
            if (transcript != null) {
                int start = Math.max(0, transcript.length() - MAX_MESSAGES);
                boolean omitAssistant = false;
                String pendingQuestion = null;
                for (int i = start; i < transcript.length(); i++) {
                    JSONObject item = transcript.optJSONObject(i);
                    if (item == null) continue;
                    String role = item.optString("role");
                    if (!("user".equals(role) || "assistant".equals(role))) continue;
                    String text = bounded(item.optString("text"), MAX_MESSAGE_CHARS);
                    ReplyProvenance provenance = "assistant".equals(role)
                            ? ReplyProvenance.fromJson(item.optJSONObject("provenance")) : null;
                    String storedBadge = bounded(item.optString("badge"), 100);
                    if ("assistant".equals(role) && provenance == null) {
                        provenance = ReplyProvenance.fromLegacyBadge(storedBadge);
                        sanitized = true;
                    }
                    String badge = "assistant".equals(role) ? ReplyProvenance.badgeText(provenance) : "";
                    if ("assistant".equals(role) && !badge.equals(storedBadge)) sanitized = true;
                    if ("user".equals(role)) {
                        omitAssistant = !GuideConversationPrivacy.mayRetain(text);
                        if (omitAssistant || text.isEmpty()) {
                            sanitized = true;
                            pendingQuestion = null;
                            continue;
                        }
                        pendingQuestion = text;
                    } else if (omitAssistant) {
                        omitAssistant = false;
                        pendingQuestion = null;
                        sanitized = true;
                        continue;
                    } else {
                        boolean publicBibleAnswer = provenance != null
                                && provenance.layer == ReplyProvenance.Layer.SCRIPTURE_KJV
                                && GuideConversationPrivacy.mayRetainBibleAnswer(pendingQuestion, text);
                        if (!publicBibleAnswer && !GuideConversationPrivacy.mayRetain(text)) {
                            sanitized = true;
                            pendingQuestion = null;
                            continue;
                        }
                        pendingQuestion = null;
                    }
                    if (!text.isEmpty()) messages.add(new Message(role, text, provenance, item.optLong("at", 0L)));
                }
            }
            JSONArray context = root.optJSONArray("modelTurns");
            if (context != null) {
                List<ConversationHistory.Turn> turns = new ArrayList<>();
                String pendingQuestion = null;
                for (int i = 0; i < context.length(); i++) {
                    JSONObject item = context.optJSONObject(i);
                    if (item == null) continue;
                    String role = item.optString("role");
                    if (!("user".equals(role) || "assistant".equals(role))) continue;
                    String text = item.optString("text");
                    if ("user".equals(role)) {
                        pendingQuestion = GuideConversationPrivacy.mayRetain(text) ? text : null;
                        if (pendingQuestion == null) sanitized = true;
                    } else if (pendingQuestion != null) {
                        if (GuideConversationPrivacy.mayRetainExchange(pendingQuestion, text)
                                || GuideConversationPrivacy.mayRetainBibleAnswer(pendingQuestion, text)) {
                            turns.add(new ConversationHistory.Turn("user", pendingQuestion));
                            turns.add(new ConversationHistory.Turn("assistant", text));
                        } else {
                            sanitized = true;
                        }
                        pendingQuestion = null;
                    } else {
                        sanitized = true;
                    }
                }
                modelHistory.restore(turns);
            }
            if (sanitized) persist();
        } catch (Exception ignored) {
            messages.clear();
            modelHistory.clear();
        }
    }

    private void persist() {
        if (vault == null) return;
        try {
            JSONObject root = new JSONObject();
            JSONArray transcript = new JSONArray();
            for (Message message : messages) {
                JSONObject item = new JSONObject().put("role", message.role).put("text", message.text)
                        .put("badge", message.badge == null ? "" : message.badge).put("at", message.timestamp);
                if (message.provenance != null) item.put("provenance", message.provenance.toJson());
                transcript.put(item);
            }
            JSONArray context = new JSONArray();
            for (ConversationHistory.Turn turn : modelHistory.snapshot()) {
                context.put(new JSONObject().put("role", turn.role).put("text", turn.text));
            }
            root.put("version", 2).put("messages", transcript).put("modelTurns", context);
            vault.write(FILE, root.toString());
        } catch (Exception ignored) {
            // Chat remains usable if encrypted local persistence is temporarily unavailable.
        }
    }

    private void trimMessages() {
        while (messages.size() > MAX_MESSAGES) messages.remove(0);
    }

    private static String bounded(String value, int max) {
        String clean = value == null ? "" : value.trim();
        return clean.substring(0, Math.min(clean.length(), max));
    }
}
