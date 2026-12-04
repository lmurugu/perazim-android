package org.perazimchurch.app.ai.local;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure parser for a standalone Strong's-code question; deliberately has no Android or asset dependency. */
public final class BareStrongsCode {
    private static final Pattern QUESTION = Pattern.compile(
            "^\\s*(?:(?:what(?:'s|’s| is)|define|meaning\\s+of|what\\s+does)\\s+)?"
                    + "([GH]\\d{1,4})(?:\\s+(?:mean|means))?\\s*[?.!,;:]*\\s*$",
            Pattern.CASE_INSENSITIVE);

    private BareStrongsCode() {}

    /** Returns a normalized G/H code only when the entire input is a short code question. */
    public static String parse(String question) {
        if (question == null) return null;
        String normalized = question.replace('\u2019', '\'').trim();
        Matcher matcher = QUESTION.matcher(normalized);
        return matcher.matches() ? matcher.group(1).toUpperCase(Locale.ROOT) : null;
    }
}
