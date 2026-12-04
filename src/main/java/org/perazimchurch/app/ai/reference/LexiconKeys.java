package org.perazimchurch.app.ai.reference;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The lexical keys named by a question: a Strong's number, original-script lemma, explicitly named transliteration, or
 * an English gloss whose target language is explicit. Pure string work with no Android dependency.
 */
public final class LexiconKeys {

    static final int MAX_KEYS = 2;
    static final int MAX_GREEK_STRONGS = 5624;
    static final int MAX_HEBREW_STRONGS = 8674;
    private static final Pattern STRONGS = Pattern.compile(
            "(?<![\\p{L}\\p{N}])([GgHh])\\s?(\\d{1,4})(?![\\p{L}\\p{N}])");
    private static final Pattern ORIGINAL_WORD = Pattern.compile(
            "[\\p{IsGreek}\\p{IsHebrew}][\\p{IsGreek}\\p{IsHebrew}\\p{M}]*");
    private static final Pattern TRANSLITERATED_WORD = Pattern.compile(
            "\\b(?:greek|hebrew)\\s+(?:word|term|lemma|form)\\s+([a-z][a-zāēīōū'-]{1,28})\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern GLOSS_MEANING = Pattern.compile(
            "(?:what\\s+does\\s+)?([a-z][a-z '-]{1,50}?)\\s+(?:mean|means|meaning)\\s+(?:in|as)\\s+(greek|hebrew)\\b"
                    + "|\\bmeaning\\s+of\\s+([a-z][a-z '-]{1,50}?)\\s+in\\s+(greek|hebrew)\\b"
                    + "|\\b(greek|hebrew)\\s+(?:word|term|translation)\\s+for\\s+([a-z][a-z '-]{1,50}?)\\b"
                    + "|\\b(greek|hebrew)\\s+(?:meaning|definition)\\s+of\\s+([a-z][a-z '-]{1,50}?)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern IN_LANGUAGE_TRANSLITERATION = Pattern.compile(
            "\\bin\\s+(greek|hebrew)\\b.{0,40}\\b(?:word|term|lemma|form)\\s+([a-z][a-zāēīōū'-]{1,28})\\b",
            Pattern.CASE_INSENSITIVE);

    private LexiconKeys() {}

    /** One lookup key: a Strong's code such as G0026, or a word in the original script. */
    public static final class Key {
        public final boolean strongs;
        public final boolean transliteration;
        public final boolean gloss;
        public final String language;
        public final String value;

        Key(boolean strongs, boolean transliteration, boolean gloss, String language, String value) {
            this.strongs = strongs;
            this.transliteration = transliteration;
            this.gloss = gloss;
            this.language = language;
            this.value = value;
        }
    }

    /** Keys named by the question, Strong's numbers first, at most {@link #MAX_KEYS}. */
    public static List<Key> parse(String question) {
        List<Key> keys = new ArrayList<>();
        if (question == null || question.trim().isEmpty()) return keys;
        Set<String> seen = new LinkedHashSet<>();
        Matcher numbers = STRONGS.matcher(question);
        while (numbers.find() && keys.size() < MAX_KEYS) {
            char testament = Character.toUpperCase(numbers.group(1).charAt(0));
            int number = Integer.parseInt(numbers.group(2));
            int limit = testament == 'G' ? MAX_GREEK_STRONGS : MAX_HEBREW_STRONGS;
            if (number < 1 || number > limit) continue;
            String code = testament + String.format(Locale.ROOT, "%04d", number);
            if (seen.add(code)) keys.add(new Key(true, false, false, "", code));
        }
        Matcher words = ORIGINAL_WORD.matcher(Normalizer.normalize(question, Normalizer.Form.NFC));
        while (words.find() && keys.size() < MAX_KEYS) {
            String word = words.group();
            if (seen.add(word)) keys.add(new Key(false, false, false, "", word));
        }
        Matcher glosses = GLOSS_MEANING.matcher(question);
        while (glosses.find() && keys.size() < MAX_KEYS) {
            String language;
            String raw;
            if (glosses.group(1) != null) {
                raw = glosses.group(1);
                language = glosses.group(2);
            } else if (glosses.group(3) != null) {
                raw = glosses.group(3);
                language = glosses.group(4);
            } else if (glosses.group(5) != null) {
                language = glosses.group(5);
                raw = glosses.group(6);
            } else {
                language = glosses.group(7);
                raw = glosses.group(8);
            }
            String gloss = normalizeGloss(raw);
            if (!gloss.isEmpty() && seen.add("gloss:" + language + ":" + gloss)) {
                keys.add(new Key(false, false, true, language.toLowerCase(Locale.ROOT), gloss));
            }
        }
        Matcher transliterations = TRANSLITERATED_WORD.matcher(question);
        while (transliterations.find() && keys.size() < MAX_KEYS) {
            String word = normalizeTransliteration(transliterations.group(1));
            String lower = question.toLowerCase(Locale.ROOT);
            String language = lower.contains("hebrew form") || lower.contains("hebrew word")
                    || lower.contains("hebrew term") || lower.contains("hebrew lemma") ? "hebrew" : "greek";
            if (word.length() >= 2 && seen.add("translit:" + word)) {
                keys.add(new Key(false, true, false, language, word));
            }
        }
        Matcher contextualForms = IN_LANGUAGE_TRANSLITERATION.matcher(question);
        while (contextualForms.find() && keys.size() < MAX_KEYS) {
            String language = contextualForms.group(1).toLowerCase(Locale.ROOT);
            String word = normalizeTransliteration(contextualForms.group(2));
            if (word.length() >= 2 && seen.add("translit:" + word)) {
                keys.add(new Key(false, true, false, language, word));
            }
        }
        return keys;
    }

    /** Fold macrons and punctuation so typed forms such as "logos" match "logōs" in the approved index. */
    static String normalizeTransliteration(String value) {
        if (value == null) return "";
        String folded = Normalizer.normalize(value.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return folded.replaceAll("[^a-z0-9]+", "");
    }

    private static String normalizeGloss(String value) {
        if (value == null) return "";
        String cleaned = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z' -]", " ")
                .replaceAll("\\b(?:the|a|an|word|term|means?|meaning|does|what|in|as|greek|hebrew)\\b", " ")
                .replaceAll("\\s+", " ").trim();
        if (cleaned.length() > 48) return "";
        return cleaned;
    }
}
