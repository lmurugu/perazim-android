package org.perazimchurch.app.ai.guide;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The app's entry point to the guide. Bundled Markdown rules remain available even when encrypted personal memory
 * cannot be opened; the model must never silently lose its operating guidance because the optional vault failed.
 */
public final class GuideRuntime {
    private static final Object LOCK = new Object();
    private static GuideDocs docs;
    private static GuideMemory memory;
    private static GuideVault vault;
    private static GuideConversationStore conversations;
    private static GuideAnswerCache answerCache;
    private static boolean vaultFailed;
    private static boolean failed;

    private GuideRuntime() {}

    /** The prompt block for this question. Empty only when the bundled guide files cannot be loaded. */
    public static GuideBlock contextFor(Context context, String question) {
        GuideDocs loaded = loadDocs(context);
        if (loaded == null) return GuideBlock.empty();
        GuideMemory m = memory(context);
        if (m == null) return withoutPersonalMemory(loaded, question);
        try {
            return m.contextFor(question, System.currentTimeMillis());
        } catch (RuntimeException e) {
            return withoutPersonalMemory(loaded, question);
        }
    }

    /** Records the self-check outcome and the topics of the question. Sensitive questions are not kept. */
    public static void afterAnswer(Context context, String question, List<String> issues, boolean sensitive) {
        GuideMemory m = memory(context);
        if (m == null) return;
        try {
            m.afterAnswer(question, issues, sensitive, System.currentTimeMillis());
        } catch (RuntimeException ignored) {
            // Learning is best effort; an answer is never blocked by it.
        }
    }

    public static void feedback(Context context, boolean helpful, String question, String answer) {
        GuideMemory m = memory(context);
        if (m == null) return;
        m.feedback(helpful, question, answer, System.currentTimeMillis());
    }

    public static GuideMemory.Outcome correction(Context context, String question, String text) {
        GuideMemory m = memory(context);
        if (m == null) return GuideMemory.Outcome.REJECTED_NOT_STYLE;
        return m.correction(question, text, System.currentTimeMillis());
    }

    public static String describe(Context context) {
        GuideMemory m = memory(context);
        return m == null ? "The guide's memory is unavailable on this device." : m.describe(System.currentTimeMillis());
    }

    public static void setDisplayName(Context context, String name) {
        GuideMemory m = memory(context);
        if (m != null) m.setDisplayName(name);
    }

    public static void forget(Context context) {
        conversationStore(context).clearConversation();
        answerCache(context).clear();
        GuideMemory m = memory(context);
        if (m != null) m.forgetAll();
        org.perazimchurch.app.ai.gaps.GapLog.clear(context);
    }

    /** The visible assistant transcript, stored encrypted on this device and bounded to the latest 100 messages. */
    public static GuideConversationStore conversationStore(Context context) {
        synchronized (LOCK) {
            if (conversations == null) conversations = new GuideConversationStore(vault(context));
            return conversations;
        }
    }

    /** Returns a previously checked answer only for the exact same complete model input and this app/model version. */
    public static String cachedAnswer(Context context, String modelInput, String question) {
        return answerCache(context).get(cacheMaterial(modelInput), question, System.currentTimeMillis());
    }

    /** Stores only a reply that has passed the current evidence and output checks. Sensitive questions are skipped. */
    public static void cacheAnswer(Context context, String modelInput, String question, String checkedAnswer) {
        answerCache(context).put(cacheMaterial(modelInput), question, checkedAnswer, System.currentTimeMillis());
    }

    /** Drops a stale entry if its current verification rules reject it. */
    public static void invalidateCachedAnswer(Context context, String modelInput) {
        answerCache(context).remove(cacheMaterial(modelInput));
    }

    /** The bundled skill index (trigger rows and playbook names). Empty when the guide files cannot be read. */
    public static List<GuideDocs.SkillEntry> skillIndex(Context context) {
        GuideDocs loaded = loadDocs(context);
        return loaded == null ? new ArrayList<GuideDocs.SkillEntry>() : loaded.index();
    }

    /** Locked Markdown instructions for model-composed greetings and approved supportive replies. */
    public static String compositionGuide(Context context) {
        GuideDocs loaded = loadDocs(context);
        return loaded == null ? "" : loaded.composition();
    }

    private static GuideDocs loadDocs(Context context) {
        synchronized (LOCK) {
            if (docs != null) return docs;
            try {
                Context app = context.getApplicationContext();
                docs = GuideDocs.load(new AssetGuideSource(app.getAssets()));
                return docs;
            } catch (Exception e) {
                return null;
            }
        }
    }

    /** Bundled operating files still guide the model if the optional encrypted style-memory vault is unavailable. */
    private static GuideBlock withoutPersonalMemory(GuideDocs loaded, String question) {
        List<GuideDocs.SkillEntry> routed = GuideRouter.route(question, loaded.index(), 1);
        String playbook = routed.isEmpty() ? null : routed.get(0).playbook;
        return GuideBlock.build(loaded.core(), loaded.hermeneutics(), playbook,
                playbook == null ? null : loaded.playbook(playbook), "",
                new ArrayList<String>(), new ArrayList<String>(), GuideBlock.BUDGET_CHARS);
    }

    /** Opens the memory once per process. Returns null when the keystore or the bundled files are unavailable. */
    static GuideMemory memory(Context context) {
        synchronized (LOCK) {
            if (memory != null || failed) return memory;
            try {
                Context app = context.getApplicationContext();
                if (docs == null) docs = GuideDocs.load(new AssetGuideSource(app.getAssets()));
                GuideVault localVault = vault(app);
                if (localVault == null) throw new IllegalStateException("guide vault unavailable");
                memory = GuideMemory.open(docs, localVault);
            } catch (Exception e) {
                failed = true;
                memory = null;
            }
            return memory;
        }
    }

    private static GuideAnswerCache answerCache(Context context) {
        synchronized (LOCK) {
            if (answerCache == null) answerCache = new GuideAnswerCache(vault(context));
            return answerCache;
        }
    }

    private static GuideVault vault(Context context) {
        synchronized (LOCK) {
            if (vault != null || vaultFailed) return vault;
            try {
                Context app = context.getApplicationContext();
                File dir = new File(app.getFilesDir(), "ai/guide-memory");
                vault = new GuideVault(dir, new AndroidGuideCipher());
            } catch (Exception e) {
                vaultFailed = true;
            }
            return vault;
        }
    }

    private static String cacheMaterial(String input) {
        return org.perazimchurch.app.BuildConfig.VERSION_CODE + "|"
                + org.perazimchurch.app.ai.local.OnDeviceAi.MODEL_NAME + "|" + (input == null ? "" : input);
    }

    /** Evidence texts for the self-check, from the excerpts the model actually saw. */
    public static List<String> evidenceTexts(org.json.JSONArray shown) {
        List<String> out = new ArrayList<>();
        if (shown == null) return out;
        for (int i = 0; i < shown.length(); i++) {
            org.json.JSONObject item = shown.optJSONObject(i);
            if (item != null) out.add(item.optString("text", ""));
        }
        return out;
    }
}
