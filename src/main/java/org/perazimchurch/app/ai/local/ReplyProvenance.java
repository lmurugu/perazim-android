package org.perazimchurch.app.ai.local;

import androidx.annotation.Nullable;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Structured, non-sensitive record of the route and checks behind one assistant reply. */
public final class ReplyProvenance {
    public enum Layer {
        SAFETY("safety"), CRISIS("crisis"), SOFT_CHECK("soft-check"), APP_GUIDE("app-guide"),
        SCRIPTURE_KJV("scripture-kjv"), LEXICON("lexicon"), APPROVED_ANSWER("approved-answer"),
        MODEL_COMPOSED("model-composed"), BOUNDARY("boundary"), NONE("none");

        public final String id;
        Layer(String id) { this.id = id; }

        static Layer parse(String value) {
            if (value == null) return NONE;
            for (Layer layer : values()) if (layer.id.equals(value)) return layer;
            return NONE;
        }
    }

    private static final Pattern CITATION = Pattern.compile(
            "\\b(?:(?:[1-3]|I{1,3})\\s+)?[A-Z][A-Za-z]+(?:\\s+[A-Z][A-Za-z]+)?\\s+"
                    + "\\d{1,3}:\\d{1,3}(?:\\s*[-–]\\s*\\d{1,3})?\\b");
    private static final Pattern STRONGS = Pattern.compile("\\b[GH]\\d{1,4}\\b", Pattern.CASE_INSENSITIVE);
    private static final int MAX_VALUES = 12;
    private static final int MAX_VALUE_CHARS = 120;

    public final Layer layer;
    public final String routeId;
    /** Verse references and source entry ids only; never a question or passage body. */
    public final List<String> sources;
    public final boolean modelRan;
    /** Short technical id such as qwen2.5-0.5b-instruct-q4_k_m; null when the model did not run. */
    @Nullable public final String modelId;
    public final List<String> checksPassed;

    private ReplyProvenance(Layer layer, String routeId, List<String> sources,
                            boolean modelRan, String modelId, List<String> checksPassed) {
        this.layer = layer == null ? Layer.NONE : layer;
        this.routeId = clean(routeId);
        this.sources = immutableClean(sources);
        this.modelRan = modelRan;
        this.modelId = modelRan ? clean(modelId) : null;
        this.checksPassed = immutableClean(checksPassed);
    }

    public static ReplyProvenance of(Layer layer, String routeId, List<String> sources,
                                     boolean modelRan, String modelId, List<String> checksPassed) {
        return new ReplyProvenance(layer, routeId, sources, modelRan, modelId, checksPassed);
    }

    /** Creates an auditable record from a deterministic route status and its displayed answer. */
    public static ReplyProvenance fromRoute(String status, String answer, String question) {
        String value = status == null ? "" : status.toLowerCase(Locale.ROOT);
        Layer layer;
        if (value.startsWith("safety") || value.contains("safeguarding") || value.contains("privacy-refusal")) {
            layer = Layer.SAFETY;
        } else if (value.contains("crisis")) {
            layer = Layer.CRISIS;
        } else if (value.contains("soft-check") || value.contains("soft-safety-check")) {
            layer = Layer.SOFT_CHECK;
        } else if (value.contains("strongs") || value.contains("lexicon") || value.contains("dictionary-easton")) {
            layer = Layer.LEXICON;
        } else if (value.contains("verse") || value.contains("word-search") || value.contains("scripture")) {
            layer = Layer.SCRIPTURE_KJV;
        } else if (value.startsWith("composed:")) {
            layer = Layer.MODEL_COMPOSED;
        } else if (value.contains("scope-refusal") || value.contains("no-go")
                || value.contains("role-") || value.contains("out-of-scope")) {
            layer = Layer.BOUNDARY;
        } else if (value.contains("approved") || value.contains("doctrine") || value.contains("commentary")) {
            layer = Layer.APPROVED_ANSWER;
        } else {
            layer = Layer.APP_GUIDE;
        }

        List<String> checks = new ArrayList<>();
        checks.add("route-selected");
        switch (layer) {
            case SAFETY: checks.add("safety-policy"); break;
            case CRISIS: checks.add("crisis-policy"); break;
            case SOFT_CHECK: checks.add("soft-safety-check"); break;
            case SCRIPTURE_KJV: checks.add("kjv-lookup"); break;
            case LEXICON: checks.add("approved-lexicon-lookup"); break;
            case APPROVED_ANSWER: checks.add("approved-library-route"); break;
            case BOUNDARY: checks.add("scope-boundary"); break;
            case APP_GUIDE: checks.add("locked-app-guide"); break;
            case MODEL_COMPOSED: checks.add("approved-grounding"); break;
            case NONE: break;
        }
        List<String> sources = extractSources(question, answer);
        return of(layer, routeId(status), sources, false, null, checks);
    }

    public static ReplyProvenance modelAnswer(String routeId, List<String> sources, boolean modelRan,
                                               boolean cacheHit, List<String> checksPassed) {
        List<String> checks = new ArrayList<>();
        if (checksPassed != null) checks.addAll(checksPassed);
        if (cacheHit) checks.add("checked-answer-cache-hit");
        return of(Layer.MODEL_COMPOSED, routeId, sources, modelRan,
                modelRan ? "qwen2.5-0.5b-instruct-q4_k_m" : null, checks);
    }

    public static List<String> sourceRefsFromText(String question, String answer) {
        return Collections.unmodifiableList(extractSources(question, answer));
    }

    public boolean isBibleFollowUp() {
        return "bible-follow-up".equals(routeId);
    }

    /** The single presentation mapping used by new replies and restored transcript entries. */
    public static String badgeText(@Nullable ReplyProvenance provenance) {
        if (provenance == null) return "Reply source unavailable";
        switch (provenance.layer) {
            case SAFETY:
            case CRISIS:
            case SOFT_CHECK:
                return "Safety guidance · rules";
            case APP_GUIDE:
                return "App guide · rules";
            case SCRIPTURE_KJV:
                return "Scripture · KJV";
            case LEXICON:
                return "Lexicon · Strong's table";
            case APPROVED_ANSWER:
                return "Approved answer · library";
            case MODEL_COMPOSED:
                if (!provenance.modelRan && provenance.checksPassed.contains("checked-answer-cache-hit")) {
                    return "Checked answer · local cache";
                }
                if (provenance.modelRan && provenance.modelId != null && provenance.modelId.startsWith("qwen")) {
                    return "Model · Qwen, from approved sources";
                }
                return "Model answer · from approved sources";
            case BOUNDARY:
                return "Boundary · rules";
            case NONE:
            default:
                return "Reply source unavailable";
        }
    }

    /** Compatibility reader for older encrypted conversations; legacy labels never reappear in the UI. */
    public static ReplyProvenance fromLegacyBadge(@Nullable String badge) {
        String old = badge == null ? "" : badge.trim().toLowerCase(Locale.ROOT);
        Layer layer;
        boolean generated = false;
        String model = null;
        if (old.contains("qwen")) {
            layer = Layer.MODEL_COMPOSED;
            generated = true;
            model = "qwen2.5-0.5b-instruct-q4_k_m";
        } else if (old.contains("gemini")) {
            layer = Layer.MODEL_COMPOSED;
            generated = true;
            model = "gemini";
        } else if (old.contains("bible") || old.contains("scripture")) {
            layer = Layer.SCRIPTURE_KJV;
        } else if (old.contains("strong") || old.contains("lexicon") || old.contains("dictionary")) {
            layer = Layer.LEXICON;
        } else if (old.contains("approved") || old.contains("commentary") || old.contains("knowledge update")) {
            layer = Layer.APPROVED_ANSWER;
        } else if (old.contains("safety") || old.contains("crisis") || old.contains("privacy")) {
            layer = old.contains("crisis") ? Layer.CRISIS : Layer.SAFETY;
        } else if (old.contains("boundary") || old.contains("scope") || old.contains("unavailable")) {
            layer = Layer.BOUNDARY;
        } else if (old.isEmpty() || old.contains("notice") || old.contains("error")) {
            layer = Layer.NONE;
        } else {
            layer = Layer.APP_GUIDE;
        }
        List<String> checks = new ArrayList<>();
        checks.add("legacy-source-label");
        return of(layer, "legacy-transcript", Collections.<String>emptyList(), generated, model, checks);
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("layer", layer.id);
            json.put("routeId", routeId);
            JSONArray sourceArray = new JSONArray();
            for (String source : sources) sourceArray.put(source);
            json.put("sources", sourceArray);
            json.put("modelRan", modelRan);
            json.put("modelId", modelId == null ? "" : modelId);
            JSONArray checkArray = new JSONArray();
            for (String check : checksPassed) checkArray.put(check);
            json.put("checksPassed", checkArray);
        } catch (Exception ignored) {
            // All values above are bounded strings and arrays; JSONObject insertion should not fail.
        }
        return json;
    }

    @Nullable public static ReplyProvenance fromJson(@Nullable JSONObject json) {
        if (json == null) return null;
        Layer layer = Layer.parse(json.optString("layer"));
        List<String> sources = readStrings(json.optJSONArray("sources"));
        List<String> checks = readStrings(json.optJSONArray("checksPassed"));
        boolean modelRan = json.optBoolean("modelRan", false);
        return of(layer, json.optString("routeId"), sources, modelRan,
                modelRan ? json.optString("modelId") : null, checks);
    }

    private static List<String> extractSources(String question, String answer) {
        Set<String> sources = new LinkedHashSet<>();
        addMatches(sources, STRONGS, question);
        addMatches(sources, STRONGS, answer);
        addMatches(sources, CITATION, answer);
        return new ArrayList<>(sources);
    }

    private static void addMatches(Set<String> target, Pattern pattern, String text) {
        if (text == null) return;
        Matcher matcher = pattern.matcher(text);
        while (matcher.find() && target.size() < MAX_VALUES) target.add(clean(matcher.group()));
    }

    private static List<String> readStrings(JSONArray array) {
        List<String> values = new ArrayList<>();
        if (array == null) return values;
        for (int i = 0; i < array.length() && values.size() < MAX_VALUES; i++) {
            String value = array.optString(i, "");
            if (!value.isEmpty()) values.add(value);
        }
        return values;
    }

    private static List<String> immutableClean(List<String> values) {
        if (values == null || values.isEmpty()) return Collections.emptyList();
        List<String> result = new ArrayList<>();
        for (String value : values) {
            String clean = clean(value);
            if (!clean.isEmpty() && !result.contains(clean)) result.add(clean);
            if (result.size() >= MAX_VALUES) break;
        }
        return Collections.unmodifiableList(result);
    }

    private static String routeId(String status) {
        if (status == null || status.trim().isEmpty()) return "unknown-route";
        String value = status.trim();
        if (value.startsWith("routed:")) value = value.substring("routed:".length());
        if (value.startsWith("composed:")) value = value.substring("composed:".length());
        return clean(value);
    }

    private static String clean(String value) {
        if (value == null) return "";
        String clean = value.replaceAll("[^A-Za-z0-9._:@/+ -]", "").trim();
        return clean.length() > MAX_VALUE_CHARS ? clean.substring(0, MAX_VALUE_CHARS) : clean;
    }
}
