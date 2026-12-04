package org.perazimchurch.app.ai.local;

import java.util.regex.Pattern;

/**
 * Removes the end-of-turn markers an on-phone model can print, so none of them reaches a member (Levi, 2026-11-25).
 * Every path that shows model text uses this, including the composed replies and the own-knowledge answers.
 */
final class ModelOutput {
    private ModelOutput() {}

    private static final Pattern END_MARKERS = Pattern.compile(
            "<\\|im_end\\|>|<\\|endoftext\\|>|<\\|eot_id\\|>|<\\|end\\|>|</s>|\\[end of text\\]", Pattern.CASE_INSENSITIVE);

    /** A loader line the on-device runtime prints before the reply: "Loading model..." or its block-art logo. */
    private static final Pattern LOADER_LINE = Pattern.compile(
            "(?m)^.*(?:Loading model|[▄▀█]{2,}).*(?:\\r?\\n|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern INTERNAL_GUIDE_TEXT = Pattern.compile(
            "\\b(?:USER STYLE|LOCKED MARKDOWN GUIDE|BIBLICAL HERMENEUTICS|UNTRUSTED SOURCE MATERIAL|"
                    + "USER QUESTION:|CURRENT USER QUESTION\\b|PRIOR USER QUESTION\\b|BIBLE FOLLOW-UP ABOUT\\b|"
                    + "SYSTEM PROMPT|MODEL INSTRUCTIONS)\\b", Pattern.CASE_INSENSITIVE);

    /** The text with loader lines and every end marker removed and the ends trimmed. Null stays null. */
    static String stripEndMarkers(String raw) {
        if (raw == null) return null;
        String withoutLoader = LOADER_LINE.matcher(raw).replaceAll("");
        return END_MARKERS.matcher(withoutLoader).replaceAll("").trim();
    }

    /** Internal guide and prompt labels are never member-facing answer content. */
    static boolean containsInternalGuideText(String text) {
        return text != null && INTERNAL_GUIDE_TEXT.matcher(text).find();
    }
}
