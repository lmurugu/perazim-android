package org.perazimchurch.app.ai.local;

import org.perazimchurch.app.ai.reference.ReferenceGuide;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import org.perazimchurch.app.BuildConfig;
import org.perazimchurch.app.ai.PerazimAiEngine;
import org.perazimchurch.app.ai.library.KjvVerseText;
import org.perazimchurch.app.ai.remote.ConversationHistory;
import org.perazimchurch.app.ai.guide.GuideRuntime;
import org.perazimchurch.app.ai.guide.GuideSafety;
import org.perazimchurch.app.ai.guide.GuideAnswerCache;
import org.perazimchurch.app.ai.guide.SelfCheck;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Executes the packaged official llama.cpp ARM64 binary locally. Inference never opens a socket. */
public final class OnDeviceAi {
    // Qwen 0.5B tends to ignore prose length instructions. Bound Scripture drafts in the citation grammar
    // as well as in the prompt; exact verse quotations are handled by the deterministic KJV lookup route.
    private static final int SCRIPTURE_ANSWER_MAX_CHARS = 250;
    private static final int SCRIPTURE_ANSWER_MAX_TOKENS = 112;
    /** Shown when no approved source supports a question. Warm and specific, so the member knows what to do next. */
    static final String NO_SOURCE_MESSAGE = "I couldn't find a reliable source for that.";
    public static final String MODEL_NAME = "Qwen2.5 0.5B Instruct · Q4_K_M";
    public static final long MODEL_BYTES = 491400032L;
    private static final String MODEL_SHA = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db";
    private static final String MODEL_URL = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf?download=true";
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Process active;
    private static volatile HttpURLConnection activeDownload;
    private static volatile boolean cancelled;
    private static final AtomicBoolean busy = new AtomicBoolean(false);
    private static final Object MODEL_STATUS_LOCK = new Object();
    private static String verifiedModelPath;
    private static long verifiedModelLength = -1L;
    private static long verifiedModelModified = -1L;
    private static boolean verifiedModelStatus;
    private OnDeviceAi() {}
    /** Test seam for the model call. Production code never sets this. */
    public interface ModelRunner { String generate(String prompt, String grammar, int limit) throws IOException; }
    static volatile ModelRunner testRunner;
    /** PC evaluator trace only; production leaves the observer unset. */
    interface TestEventObserver { void onEvent(String event); }
    static volatile TestEventObserver testEventObserver;
    private static void traceTestEvent(String event) {
        TestEventObserver observer = testEventObserver;
        if (observer != null) observer.onEvent(event);
    }
    private static void postTestSuccess(Callback callback, String answer, ReplyProvenance provenance) {
        traceTestEvent("callback.success.post");
        MAIN.post(() -> { traceTestEvent("callback.success.run"); callback.onSuccess(answer, provenance); });
    }
    private static void postTestError(Callback callback, String answer) {
        traceTestEvent("callback.error.post");
        MAIN.post(() -> { traceTestEvent("callback.error.run"); callback.onError(answer); });
    }

    private static void postBoundaryReply(Callback callback, String route, String answer, String question) {
        traceTestEvent("reply.boundary." + route);
        ReplyProvenance provenance = ReplyProvenance.fromRoute("scope-refusal:" + route, answer, question);
        postTestSuccess(callback, answer, provenance);
    }

    static void postNoSourceReply(Callback callback, String question) {
        postBoundaryReply(callback, "no-verified-source", NO_SOURCE_MESSAGE, question);
    }

    /** Use only evidence shown to the model when its scripture answer fails citation validation. */
    static String scriptureFallbackAfterCitationRejection(JSONArray shown, boolean scriptureReasoning,
                                                           boolean contextualFollowUp, boolean explicitReference) {
        if (!scriptureReasoning) return null;
        return OwnKnowledge.scriptureOnlyReplyFromEvidence(shown, contextualFollowUp, explicitReference);
    }

    public interface Callback {
        void onSuccess(String answer);
        default void onSuccess(String answer, ReplyProvenance provenance) { onSuccess(answer); }
        void onError(String error);
    }
    public interface DownloadCallback { void onProgress(int percent); void onComplete(); void onError(String error); }
    public interface ModelStatusCallback { void onComplete(boolean verified); }
    public static File modelFile(Context c) { return new File(c.getFilesDir(), "ai/qwen2.5-0.5b-instruct-q4_k_m.gguf"); }
    public static boolean hasModelFiles(Context c) {
        File model = modelFile(c);
        return model.exists() || new File(model.getPath() + ".part").exists();
    }
    public static boolean isInstalled(Context c) { return modelFile(c).isFile() && modelFile(c).length() == MODEL_BYTES; }
    public static boolean runtimeAvailable(Context c) { return new File(c.getApplicationInfo().nativeLibraryDir, "libperazim_llama.so").isFile(); }

    /** Removes only the optional, regenerable model and its resumable partial download. */
    public static boolean removeModelFiles(Context context) {
        if (!busy.compareAndSet(false, true)) return false;
        try {
            File model = modelFile(context.getApplicationContext());
            File partial = new File(model.getPath() + ".part");
            if ((model.exists() && !model.delete()) || (partial.exists() && !partial.delete())) return false;
            cacheModelStatus(model, false);
            return true;
        } finally {
            busy.set(false);
        }
    }

    /** Checks the full model digest on the worker pool; never call this from the UI thread. */
    public static boolean isModelVerified(Context context) throws Exception {
        File model = modelFile(context.getApplicationContext());
        if (!model.isFile() || model.length() != MODEL_BYTES) {
            cacheModelStatus(model, false);
            return false;
        }
        long modified = model.lastModified();
        synchronized (MODEL_STATUS_LOCK) {
            if (model.getAbsolutePath().equals(verifiedModelPath)
                    && verifiedModelLength == MODEL_BYTES && verifiedModelModified == modified) {
                return verifiedModelStatus;
            }
        }
        boolean verified = MODEL_SHA.equals(sha256(model));
        synchronized (MODEL_STATUS_LOCK) {
            if (model.isFile() && model.length() == MODEL_BYTES && model.lastModified() == modified) {
                verifiedModelPath = model.getAbsolutePath();
                verifiedModelLength = MODEL_BYTES;
                verifiedModelModified = modified;
                verifiedModelStatus = verified;
            }
        }
        return verified;
    }

    private static void cacheModelStatus(File model, boolean verified) {
        synchronized (MODEL_STATUS_LOCK) {
            verifiedModelPath = model.getAbsolutePath();
            verifiedModelLength = model.isFile() ? model.length() : -1L;
            verifiedModelModified = model.isFile() ? model.lastModified() : -1L;
            verifiedModelStatus = verified;
        }
    }

    static void invalidateModelVerification() {
        synchronized (MODEL_STATUS_LOCK) {
            verifiedModelPath = null;
            verifiedModelLength = -1L;
            verifiedModelModified = -1L;
            verifiedModelStatus = false;
        }
    }

    public static void checkModel(Context context, ModelStatusCallback callback) {
        Context app = context.getApplicationContext();
        WORK.execute(() -> {
            boolean verified;
            try { verified = isModelVerified(app); }
            catch (Exception ignored) { verified = false; }
            final boolean result = verified;
            MAIN.post(() -> callback.onComplete(result));
        });
    }
    private static void terminate(Process process) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) process.destroyForcibly();
        else process.destroy();
    }

    public static void cancel() {
        cancelled = true;
        Process p = active;
        if (p != null) terminate(p);
        HttpURLConnection connection = activeDownload;
        if (connection != null) connection.disconnect();
    }
    /** True while a generation or download owns the single on-device slot. The evaluation harness waits on it between cases. */
    static boolean isBusy() { return busy.get(); }

    public static void ask(Context context, String question, List<ConversationHistory.Turn> history, Callback callback) {
        ask(context, question, history, OfflineKnowledgeStore.trustedKeys(context), callback);
    }

    /** Resolves a short pronoun follow-up from the latest safe Bible exchange, then applies the usual KJV checks. */
    public static void askBibleFollowUp(Context context, String question,
                                        List<ConversationHistory.Turn> history, Callback callback) {
        Context app = context.getApplicationContext();
        boolean eligible = org.perazimchurch.app.ai.guide.BibleFollowUpContext.isEligible(question, history);
        String modelQuestion = eligible
                ? org.perazimchurch.app.ai.guide.BibleFollowUpContext.modelQuestion(question, history) : question;
        askInternal(app, question, modelQuestion, history, OfflineKnowledgeStore.trustedKeys(app), eligible, callback);
    }

    public static void ask(Context context, String question, List<ConversationHistory.Turn> history,
                           Map<String, String> trustedKeys, Callback callback) {
        askInternal(context, question, question, history, trustedKeys, false, callback);
    }

    private static void askInternal(Context context, String question, String modelQuestion,
                                    List<ConversationHistory.Turn> history, Map<String, String> trustedKeys,
                                    boolean allowScopedBibleFollowUp, Callback callback) {
        Context c = context.getApplicationContext();
        traceTestEvent("ask.enter followup=" + allowScopedBibleFollowUp);
        // One ordered decision before any model call: crisis, missing reference, pre-model route, approved doctrine,
        // verbatim verse, no-go zone. The evaluation harness calls the same method.
        PreModel.Decision decided = PreModel.decide(c, question);
        traceTestEvent("pre-model=" + (decided == null ? "model-eligible" : decided.status));
        boolean contextualFollowUp = allowScopedBibleFollowUp
                && org.perazimchurch.app.ai.guide.BibleFollowUpContext.isEligible(question, history)
                && (decided == null || "routed:scope-refusal".equals(decided.status));
        if (decided != null && !contextualFollowUp) {
            final String answer = decided.answer;
            String status = decided.status == null ? "" : decided.status;
            boolean bibleAnswer = status.startsWith("routed:verse") || status.startsWith("routed:word-search");
            boolean referenceAnswer = "routed:strongs-lexicon".equals(status)
                    || "routed:dictionary-easton".equals(status);
            boolean approvedAnswer = "routed:doctrine-approved".equals(status) || bibleAnswer || referenceAnswer;
            if (approvedAnswer) {
                ReplyProvenance provenance = ReplyProvenance.fromRoute(status, answer, question);
                MAIN.post(() -> { traceTestEvent("callback.success.route"); callback.onSuccess(answer, provenance); });
            }
            else MAIN.post(() -> { traceTestEvent("callback.error.route"); callback.onError(answer); });
            traceTestEvent("ask.return.routed");
            return;
        }
        if (!BuildConfig.OFFLINE_QWEN_ENABLED) {
            traceTestEvent("ask.return.qwen-disabled");
            MAIN.post(() -> { traceTestEvent("callback.error.qwen-disabled"); callback.onError("On-device AI is unavailable until approved-source controls are implemented and verified."); });
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            traceTestEvent("ask.return.busy");
            MAIN.post(() -> { traceTestEvent("callback.error.busy"); callback.onError("An on-phone AI operation is already running."); });
            return;
        }
        cancelled = false;
        traceTestEvent("worker.enqueue");
        WORK.execute(() -> {
            Process process = null;
            traceTestEvent("worker.start");
            try {
                // Validation builds never ship a synthetic knowledge package (build check: assertNoSyntheticKnowledge).
                // If a bundled package is absent or not installable, answers continue from the approved library and
                // KJV text, which is what the benchmark evaluated.
                if ("validation".equals(BuildConfig.BUILD_TYPE)
                        && OfflineKnowledgeStore.read(c, trustedKeys, BuildConfig.VERSION_NAME,
                        System.currentTimeMillis()) == null) {
                    try {
                        OfflineKnowledgeStore.installBundledValidationPackage(c, BuildConfig.VERSION_NAME,
                                System.currentTimeMillis());
                    } catch (Exception ignored) {
                        // No bundled package: continue without knowledge-store evidence.
                    }
                }
                String effectiveQuestion = contextualFollowUp ? modelQuestion : question;
                String evidenceQuery = contextualFollowUp
                        ? org.perazimchurch.app.ai.guide.BibleFollowUpContext.retrievalQuestion(question, history)
                        : evidenceQuery(effectiveQuestion, history);
                // A Christian doctrine question is answered from Scripture and the library, never from a name or word dictionary:
                // no stored or reference dictionary evidence (the Hitchcock "Mary" entry, 2026-11-25).
                boolean lexicalStudy = PreModel.isLexiconWordStudyQuestion(effectiveQuestion);
                boolean doctrineQuestion = !lexicalStudy && (PreModel.scriptureDoctrineQuestion(effectiveQuestion)
                        || PreModel.generalFaithQuestion(effectiveQuestion));
                boolean scriptureReasoning = !lexicalStudy && (doctrineQuestion || contextualFollowUp
                        || PreModel.isExplicitPassageInterpretation(effectiveQuestion)
                        || LocalScriptureRetriever.isScriptureRelated(effectiveQuestion));
                traceTestEvent("evidence.begin scripture=" + scriptureReasoning + " contextual=" + contextualFollowUp);
                // Every model-eligible request uses the same governed retrieval path. For Bible/theology queries,
                // it selects signed approved-library evidence first and tops up with verified bundled KJV passages.
                // This keeps follow-ups grounded in fresh evidence without opening the encrypted Room database.
                JSONArray evidence = OfflineKnowledgeStore.retrieve(c, trustedKeys, BuildConfig.VERSION_NAME,
                        System.currentTimeMillis(), evidenceQuery);
                traceTestEvent("evidence.ready count=" + evidence.length());
                // Word study by Strong's number (G26, H7225): answer from the bundled entry, never generate it.
                java.util.regex.Matcher strongsMatch = java.util.regex.Pattern.compile("\\b([GH]\\d{1,4})\\b").matcher(effectiveQuestion);
                if (strongsMatch.find()) {
                    org.perazimchurch.app.domain.model.StrongsEntry entry =
                            org.perazimchurch.app.data.interlinear.StrongsStore.getEntry(c, strongsMatch.group(1));
                    if (entry != null) {
                        String wordAnswer = entry.getCode() + " (" + entry.getOriginal() + ", "
                                + entry.getTransliteration() + "): " + entry.getDefinition();
                        ReplyProvenance provenance = ReplyProvenance.fromRoute(
                                "routed:strongs-lexicon", wordAnswer, effectiveQuestion);
                        postTestSuccess(callback, wordAnswer, provenance);
                        return;
                    }
                }
                // Exact verse reference with one KJV passage: quote the Bible text directly, never generate it.
                if (evidence.length() == 1 && LocalScriptureRetriever.hasExplicitReference(effectiveQuestion)
                        && "Bible".equals(evidence.optJSONObject(0) == null ? "" : evidence.optJSONObject(0).optString("sourceId"))) {
                    JSONObject verse = evidence.getJSONObject(0);
                    String verseAnswer = verse.optString("location") + " (King James Version): “"
                            + verse.optString("text") + "”";
                    ReplyProvenance provenance = ReplyProvenance.fromRoute(
                            "routed:verse-kjv", verseAnswer, effectiveQuestion);
                    postTestSuccess(callback, verseAnswer, provenance);
                    return;
                }
                // Approved reference items (dictionary and cross-references). A no-op until Levi approves a source.
                if (!scriptureReasoning) {
                    evidence = ReferenceGuide.augment(c, evidence, evidenceQuery);
                    // Word meanings from approved lexicons: evidence only, after Scripture. No-op without a Greek or Hebrew word.
                    evidence = org.perazimchurch.app.ai.reference.LexiconGuide.augment(c, evidence, evidenceQuery);
                }
                // Drift: a question that uses another faith's idea gets at least two KJV passages plus a false-doctrine note to refute from Scripture; never a credible source (no-op otherwise).
                evidence = org.perazimchurch.app.ai.guide.DriftEvidence.augment(c, evidence,
                        contextualFollowUp ? question : effectiveQuestion);
                // Context-only excerpts can help retrieval but cannot be named as citations. When no source permits a
                // citation, use the existing own-knowledge route, which independently checks every reference and quote
                // against the bundled KJV; never pass an empty citation grammar to llama.cpp.
                if (evidence.length() > 0 && !CitationEvidence.hasEligible(evidence)) {
                    traceTestEvent("fallback.no-citable-evidence.begin");
                    traceTestEvent("fallback.own-answer.begin");
                    String checkedOwn = OwnKnowledge.tryAnswer(c, effectiveQuestion);
                    traceTestEvent("fallback.own-answer.done=" + (checkedOwn != null));
                    String own = checkedOwn != null || !scriptureReasoning ? checkedOwn
                            : OwnKnowledge.scriptureOnlyReply(c, effectiveQuestion);
                    traceTestEvent("fallback.scripture-only.done=" + (own != null));
                    if (own == null) {
                        postNoSourceReply(callback, effectiveQuestion);
                        return;
                    }
                    ReplyProvenance provenance = scriptureFallbackProvenance(
                            question, own, contextualFollowUp, false);
                    postTestSuccess(callback, own, provenance);
                    return;
                }
                if (evidence.length() == 0) {
                    // No approved excerpt: an in-scope, non-sensitive faith question may be answered from the model's own
                    // knowledge, accepted only by the KJV, reference and official-claim checks in OwnKnowledge (Levi, 2026-11-25).
                    traceTestEvent("fallback.empty-evidence.begin");
                    String checkedOwn = OwnKnowledge.tryAnswer(c, effectiveQuestion);
                    traceTestEvent("fallback.own-answer.done=" + (checkedOwn != null));
                    // A doctrine question with no checked answer gets the Scripture-only reply, not the no-source line (2026-11-25).
                    final String own = checkedOwn != null || !scriptureReasoning ? checkedOwn
                            : OwnKnowledge.scriptureOnlyReply(c, effectiveQuestion);
                    if (own == null) {
                        postNoSourceReply(callback, effectiveQuestion);
                        return;
                    }
                    ReplyProvenance provenance = scriptureFallbackProvenance(
                            question, own, contextualFollowUp, false);
                    postTestSuccess(callback, own, provenance);
                    return;
                }
                // Locked Markdown rules, hermeneutics, one playbook and optional style memory, all bounded.
                traceTestEvent("guide.begin");
                String guideText = GuideRuntime.contextFor(c, effectiveQuestion).text;
                traceTestEvent("guide.ready chars=" + (guideText == null ? -1 : guideText.length()));
                if (guideText.trim().isEmpty()) {
                    throw new IOException("The locked Markdown guide files are unavailable; no unguided model answer was generated.");
                }
                int minimumCitations = OwnKnowledge.minimumCitationCount(
                        scriptureReasoning, contextualFollowUp, effectiveQuestion);
                List<ConversationHistory.Turn> promptHistory = contextualFollowUp
                        ? org.perazimchurch.app.ai.guide.BibleFollowUpContext.modelHistory(question, history)
                        : history;
                LocalPrompt.Built built = LocalPrompt.buildBounded(effectiveQuestion, promptHistory, evidence, guideText,
                        scriptureReasoning ? OwnKnowledge.scriptureEvidenceRule(minimumCitations, effectiveQuestion) : null);
                // Only excerpts the model actually saw may be cited, verified, or titled.
                JSONArray shown = built.shownEvidence;
                java.util.List<String> shownPassages = OwnKnowledge.shownEvidencePassages(shown);
                // Expose evidence provenance to the offline evaluation record without logging passage contents.
                traceTestEvent("evidence.shown sources=" + sourceRefs(shown));
                if (shown.length() > 0 && !CitationEvidence.hasEligible(shown)) {
                    // LocalPrompt may retain context-only excerpts while dropping citation-eligible material to fit its
                    // prompt budget. Recheck the final displayed evidence, then use the KJV-validated fallback.
                    String checkedOwn = OwnKnowledge.tryAnswer(c, effectiveQuestion);
                    String own = checkedOwn != null || !scriptureReasoning ? checkedOwn
                            : OwnKnowledge.scriptureOnlyReply(c, effectiveQuestion);
                    if (own == null) {
                        postNoSourceReply(callback, effectiveQuestion);
                        return;
                    }
                    ReplyProvenance provenance = scriptureFallbackProvenance(
                            question, own, contextualFollowUp, false);
                    postTestSuccess(callback, own, provenance);
                    return;
                }
                if (shown.length() == 0) {
                    // Only a long question is "too long". A short one with no fitting excerpt gets the honest no-source reply.
                    if (effectiveQuestion.length() < 120) {
                        postNoSourceReply(callback, effectiveQuestion);
                        return;
                    }
                    throw new IOException("The question is too long for the on-device model. Ask a shorter question.");
                }
                if (scriptureReasoning && eligibleCitationCount(shown) < minimumCitations) {
                    String checkedOwn = OwnKnowledge.tryAnswer(c, effectiveQuestion);
                    String verses = checkedOwn == null
                            ? OwnKnowledge.scriptureOnlyReplyFromEvidence(shown, contextualFollowUp,
                                    LocalScriptureRetriever.hasExplicitReference(effectiveQuestion))
                            : null;
                    String fallback = checkedOwn != null ? checkedOwn : verses;
                    if (fallback == null) {
                        postNoSourceReply(callback, effectiveQuestion);
                        return;
                    }
                    ReplyProvenance provenance = scriptureFallbackProvenance(
                            question, fallback, contextualFollowUp, false);
                    postTestSuccess(callback, fallback, provenance);
                    return;
                }
                if (cancelled) throw new IOException("Generation cancelled.");
                int maxAnswerChars = scriptureReasoning ? SCRIPTURE_ANSWER_MAX_CHARS
                        : LocalPrompt.requiresStructuredBiblicalAnswer(effectiveQuestion) ? 450 : 300;
                int answerTokens = scriptureReasoning ? SCRIPTURE_ANSWER_MAX_TOKENS
                        : LocalPrompt.requiresStructuredBiblicalAnswer(effectiveQuestion) ? 180 : 128;
                // Context questions that name a passage get exactly two sentences, the same rule the validator enforces.
                boolean twoSentence = scriptureReasoning && OwnKnowledge.requiresTwoSentenceAnswer(effectiveQuestion);
                // The actual prompt keeps recent turns for follow-up reasoning. Cache identity omits those turns only
                // for standalone questions, so the same question can reuse a checked answer in a later session.
                String cacheInput = !contextualFollowUp && GuideAnswerCache.isCacheableQuestion(question)
                        ? LocalPrompt.buildBounded(question, java.util.Collections.<ConversationHistory.Turn>emptyList(),
                                evidence, guideText, scriptureReasoning
                                        ? OwnKnowledge.scriptureEvidenceRule(minimumCitations, effectiveQuestion) : null).prompt
                        : null;
                String cachedRaw = cacheInput == null ? null : GuideRuntime.cachedAnswer(c, cacheInput, question);
                boolean cacheHit = cachedRaw != null;
                String rawAnswer;
                if (cacheHit) {
                    rawAnswer = cachedRaw;
                } else {
                    if (testRunner != null) {
                        // Test-only seam: the evaluator can swap GGUF models without changing production's pinned Qwen checks.
                        traceTestEvent("model.begin");
                        rawAnswer = testRunner.generate(built.prompt,
                                CitationGrammar.build(shown, maxAnswerChars, minimumCitations, twoSentence), answerTokens);
                        traceTestEvent("model.done");
                    } else {
                        if (!runtimeAvailable(c)) throw new IOException("This build does not include the ARM64 model runtime.");
                        if (!isInstalled(c)) throw new IOException("Download the on-device model first.");
                        // Uses cached verification; a full 491 MB digest runs only when the file changed.
                        if (!isModelVerified(c)) throw new IOException("The installed model failed its integrity check. Use Model download to repair it.");
                        try {
                            rawAnswer = runModelProcess(c, built.prompt,
                                    CitationGrammar.build(shown, maxAnswerChars, minimumCitations, twoSentence), answerTokens);
                        } catch (ModelCapacityException limited) {
                            traceTestEvent("model.skipped.resource-budget");
                            String fallback = scriptureReasoning
                                    ? OwnKnowledge.scriptureOnlyReplyFromEvidence(shown, contextualFollowUp,
                                            LocalScriptureRetriever.hasExplicitReference(effectiveQuestion)) : null;
                            if (fallback == null) throw limited;
                            postTestSuccess(callback, fallback, scriptureFallbackProvenance(
                                    question, fallback, contextualFollowUp, false));
                            return;
                        }
                    }
                }
                String result = LocalPrompt.stripStockPhrases(
                        ModelOutput.stripEndMarkers(rawAnswer));
                if (result.isEmpty()) {
                    traceTestEvent("model.rejected.empty-output");
                    if (cacheHit) GuideRuntime.invalidateCachedAnswer(c, cacheInput);
                    throw new IOException("The local model did not produce an answer.");
                }
                if (PerazimAiEngine.claimsAppActionOrHumanAuthority(result)
                        || (PerazimAiEngine.claimsOfficialStatus(result)
                        && !PerazimAiEngine.officialClaimHasApprovedProvenance(result, shown))) {
                    traceTestEvent("model.rejected.unverified-authority-or-action");
                    if (cacheHit) GuideRuntime.invalidateCachedAnswer(c, cacheInput);
                    postBoundaryReply(callback, "unverified-authority",
                            "I couldn't verify that statement as official church guidance. Please check with the church office.",
                            effectiveQuestion);
                    return;
                }
                if (!hasVerifiedCitations(result, shown, minimumCitations)) {
                    traceTestEvent("model.rejected.unverified-citation");
                    if (cacheHit) GuideRuntime.invalidateCachedAnswer(c, cacheInput);
                    String fallback = scriptureFallbackAfterCitationRejection(shown, scriptureReasoning,
                            contextualFollowUp, LocalScriptureRetriever.hasExplicitReference(effectiveQuestion));
                    if (fallback != null) {
                        traceTestEvent("fallback.citation-rejected.kjv-evidence");
                        postTestSuccess(callback, fallback, scriptureFallbackProvenance(
                                question, fallback, contextualFollowUp, true));
                    } else {
                        postBoundaryReply(callback, "unverified-answer",
                                "I couldn't verify the draft against the approved sources I retrieved, so I won't guess. "
                                        + "Try narrowing the question or ask a trusted church leader.", effectiveQuestion);
                    }
                    return;
                }
                // Self-heal before the answer is shown: fix or refuse unverified quotes, verdicts and references.
                boolean sensitive = GuideSafety.isSensitive(question);
                SelfCheck.Result checked = SelfCheck.check(result, GuideRuntime.evidenceTexts(shown), sensitive);
                GuideRuntime.afterAnswer(c, question, checked.issues, sensitive);
                if (checked.refused) {
                    traceTestEvent("model.rejected.self-check");
                    if (cacheHit) GuideRuntime.invalidateCachedAnswer(c, cacheInput);
                    throw new IOException(checked.answer);
                }
                // Grounded answer: the evidence text is the answer; the model may add only a supported framing sentence.
                String finalAnswer;
                if (scriptureReasoning) {
                    OwnKnowledge.AcceptanceResult grounding = OwnKnowledge.acceptDetailed(checked.answer,
                            KjvVerseText.load(c), OwnKnowledge.loadTable(c), effectiveQuestion,
                            shownPassages, minimumCitations, maxAnswerChars);
                    finalAnswer = grounding.answer;
                    if (finalAnswer == null) {
                        traceTestEvent("model.rejected.kjv-grounding reason=" + grounding.reason);
                        if (cacheHit) GuideRuntime.invalidateCachedAnswer(c, cacheInput);
                        String verses = OwnKnowledge.scriptureOnlyReplyFromEvidence(shown, contextualFollowUp,
                                LocalScriptureRetriever.hasExplicitReference(effectiveQuestion));
                        if (verses == null) {
                            postNoSourceReply(callback, effectiveQuestion);
                            return;
                        }
                        ReplyProvenance provenance = scriptureFallbackProvenance(
                                question, verses, contextualFollowUp, true);
                        postTestSuccess(callback, verses, provenance);
                        return;
                    }
                } else {
                    finalAnswer = GroundedAnswer.finalAnswer(effectiveQuestion, checked.answer, shown);
                }
                if (finalAnswer == null) {
                    if (cacheHit) GuideRuntime.invalidateCachedAnswer(c, cacheInput);
                    postNoSourceReply(callback, effectiveQuestion);
                    return;
                }
                if (!cacheHit && cacheInput != null) GuideRuntime.cacheAnswer(c, cacheInput, question, result);
                String citedResult = appendVerifiedSourceTitles(finalAnswer, shown);
                ReplyProvenance provenance = ReplyProvenance.modelAnswer(
                        contextualFollowUp ? "bible-follow-up" : cacheHit ? "answer-cache" : "qwen-answer",
                        sourceRefs(shown), !cacheHit, cacheHit,
                        java.util.Arrays.asList("authority-check", "verified-citations", "self-check",
                                scriptureReasoning ? "kjv-grounding" : "approved-source-grounding"));
                postTestSuccess(callback, citedResult, provenance);
            } catch (Exception e) {
                String detail = e.getMessage() == null ? "" : ": " + e.getMessage();
                traceTestEvent("worker.error " + e.getClass().getSimpleName() + detail);
                StackTraceElement[] frames = e.getStackTrace();
                for (int i = 0; i < Math.min(6, frames.length); i++) {
                    traceTestEvent("worker.error.at " + frames[i].getClassName() + "."
                            + frames[i].getMethodName() + ":" + frames[i].getLineNumber());
                }
                String message = cancelled ? "Generation cancelled." : e.getMessage();
                MAIN.post(() -> { traceTestEvent("callback.error.worker"); callback.onError(message == null ? "Local model could not run." : message); });
            } catch (Error e) {
                // The PC evaluator must record VM/linkage failures instead of waiting silently until its timeout.
                // Fatal memory/stack failures still escape; production errors are not converted into normal replies.
                if (e instanceof OutOfMemoryError || e instanceof StackOverflowError || testEventObserver == null) throw e;
                String detail = e.getMessage() == null ? "" : ": " + e.getMessage();
                traceTestEvent("worker.error " + e.getClass().getSimpleName() + detail);
                StackTraceElement[] frames = e.getStackTrace();
                for (int i = 0; i < Math.min(6, frames.length); i++) {
                    traceTestEvent("worker.error.at " + frames[i].getClassName() + "."
                            + frames[i].getMethodName() + ":" + frames[i].getLineNumber());
                }
                postTestError(callback, "The local AI worker terminated unexpectedly.");
            }
            finally { if (process != null) terminate(process); active = null; busy.set(false); traceTestEvent("worker.finally"); }
        });
    }

    /**
     * Runs the packaged llama.cpp binary once and returns its reply text. The caller owns the prompt and the checks.
     * {@code grammar} may be null (free composition) or the citation grammar (grounded answers).
     */
    static String runModelProcess(Context c, String prompt, String grammar, int tokens) throws IOException {
        requireInferenceMemory(c);
        String dir = c.getApplicationInfo().nativeLibraryDir;
        java.util.List<String> args = new java.util.ArrayList<>(java.util.Arrays.asList(
                new File(dir, "libperazim_llama.so").getAbsolutePath(), "-m", modelFile(c).getAbsolutePath(), "-p", prompt,
                "-c", "2048", "-n", String.valueOf(tokens), "-t", "3", "--seed", "42", "--temp", "0.2"));
        if (grammar != null) { args.add("--grammar"); args.add(grammar); }
        args.addAll(java.util.Arrays.asList("--no-display-prompt", "--no-conversation", "--simple-io", "--no-escape", "--no-warmup"));
        ProcessBuilder builder = new ProcessBuilder(args);
        builder.environment().put("LD_LIBRARY_PATH", dir);
        Process process = builder.start(); active = process;
        if (cancelled) { terminate(process); throw new IOException("Generation cancelled."); }
        final Process running = process;
        try {
            Thread stderrDrain = new Thread(() -> {
                try (InputStream errors = running.getErrorStream()) {
                    byte[] discard = new byte[4096];
                    while (errors.read(discard) != -1) { /* discard diagnostics; never persist prompt-adjacent logs */ }
                } catch (IOException ignored) { }
            }, "perazim-ai-stderr");
            stderrDrain.setDaemon(true);
            stderrDrain.start();
            ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
            java.util.concurrent.atomic.AtomicBoolean timedOut = new java.util.concurrent.atomic.AtomicBoolean(false);
            ScheduledFuture<?> deadline = timer.schedule(() -> { timedOut.set(true); terminate(running); }, 150, TimeUnit.SECONDS);
            StringBuilder answer = new StringBuilder();
            try (Reader reader = new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8)) {
                char[] buffer = new char[512]; int count;
                while ((count = reader.read(buffer)) != -1) {
                    int available = 16000 - answer.length();
                    if (available > 0) answer.append(buffer, 0, Math.min(available, count));
                }
                process.waitFor();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Generation interrupted.", e);
            } finally { deadline.cancel(false); timer.shutdownNow(); }
            int exit = process.exitValue();
            if (cancelled) throw new IOException("Generation cancelled.");
            if (timedOut.get()) throw new IOException("The local model timed out. Try a shorter question.");
            if (exit != 0) throw new IOException("The local model stopped (code " + exit + "). Try again with a shorter question.");
            return answer.toString();
        } finally {
            terminate(process);
            active = null;
        }
    }

    private static final class ModelCapacityException extends IOException {
        ModelCapacityException(String message) { super(message); }
    }

    private static void requireInferenceMemory(Context context) throws ModelCapacityException {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) {
            throw new ModelCapacityException("Android could not check available memory, so Qwen was paused. Verified Bible lookup remains available.");
        }
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        manager.getMemoryInfo(memory);
        boolean lowRamDevice = Build.VERSION.SDK_INT >= 19 && manager.isLowRamDevice();
        if (lowRamDevice) {
            throw new ModelCapacityException("This phone is marked as a low-memory device. Qwen is paused; verified Bible lookup remains available.");
        }
        if (!AiDeviceBudget.hasInferenceMemory(false, memory.lowMemory, memory.availMem)) {
            throw new ModelCapacityException("Qwen needs about 1 GiB of available memory. Android is low on memory, so verified Bible lookup remains available; close other apps and try again.");
        }
    }

    /**
     * Reply when the local model times out on a Bible question (2 Dec, validation prototype): the retrieved KJV passages, verbatim,
     * with their locations. Null for any other error, or when no KJV passage was retrieved.
     */
    static String modelTimeoutTopicFallback(Exception e, JSONArray evidence) {
        if (e == null || e.getMessage() == null || !e.getMessage().startsWith("The local model timed out")) return null;
        if (evidence == null) return null;
        StringBuilder out = new StringBuilder(
                "The model did not finish in time. These King James Version passages were retrieved for your question:");
        int shown = 0;
        for (int i = 0; i < evidence.length() && shown < 3; i++) {
            JSONObject item = evidence.optJSONObject(i);
            if (item == null || !"Bible".equals(item.optString("sourceId"))) continue;
            String text = item.optString("text").trim();
            if (text.isEmpty()) continue;
            out.append("\n\n“").append(text).append("” (").append(item.optString("location")).append(")");
            shown++;
        }
        return shown == 0 ? null : out.toString();
    }

    /**
     * Free composition for conversational and approved pastoral replies (no citation grammar). The caller verifies every
     * sentence and falls back to fixed approved text when this returns null. Crisis, safeguarding and doctrine never call it.
     */
    public static String composeText(Context context, String prompt, int maxTokens) {
        Context c = context.getApplicationContext();
        if (!BuildConfig.OFFLINE_QWEN_ENABLED) return null;
        if (testRunner != null) {
            // Test-only seam: production never sets testRunner.
            try { return testRunner.generate(prompt, null, maxTokens); } catch (IOException e) { return null; }
        }
        if (!runtimeAvailable(c) || !isInstalled(c)) return null;
        if (!busy.compareAndSet(false, true)) return null;
        try {
            if (cancelled) return null;
            try {
                if (!isModelVerified(c)) return null;
            } catch (Exception e) {
                return null;
            }
            return runModelProcess(c, prompt, null, maxTokens);
        } catch (IOException e) {
            return null;
        } finally {
            busy.set(false);
        }
    }

    private static String evidenceQuery(String question, List<ConversationHistory.Turn> history) {
        if (!OfflineKnowledgeStore.isUnderspecifiedReferenceQuestion(question) || history == null) return question;
        for (int i = history.size() - 1; i >= 0; i--) {
            ConversationHistory.Turn turn = history.get(i);
            if (turn != null && "user".equals(turn.role)
                    && LocalScriptureRetriever.hasExplicitReference(turn.text)) return turn.text;
        }
        return question;
    }

    private static ReplyProvenance scriptureFallbackProvenance(String question, String answer,
                                                               boolean contextualFollowUp, boolean modelRan) {
        java.util.List<String> checks = new java.util.ArrayList<>();
        checks.add("kjv-reference-checked");
        checks.add("answer-checked-against-kjv");
        if (modelRan) checks.add("model-output-rejected-or-unavailable");
        return ReplyProvenance.of(ReplyProvenance.Layer.SCRIPTURE_KJV,
                contextualFollowUp ? "bible-follow-up" : "kjv-checked-answer",
                ReplyProvenance.sourceRefsFromText(question, answer), modelRan,
                modelRan ? "qwen2.5-0.5b-instruct-q4_k_m" : null, checks);
    }

    private static java.util.List<String> sourceRefs(JSONArray evidence) {
        java.util.List<String> sources = new java.util.ArrayList<>();
        if (evidence == null) return sources;
        for (int i = 0; i < evidence.length() && sources.size() < 12; i++) {
            JSONObject item = evidence.optJSONObject(i);
            if (item == null) continue;
            String sourceId = item.optString("sourceId", "").trim();
            String version = item.optString("version", "").trim();
            String location = item.optString("location", "").trim();
            String reference;
            if ("Bible".equalsIgnoreCase(sourceId)) reference = location;
            else if (!sourceId.isEmpty() && !location.isEmpty()) {
                reference = sourceId + (version.isEmpty() ? "" : "@" + version) + ":" + location;
            } else if (!sourceId.isEmpty()) reference = sourceId;
            else reference = location;
            if (!reference.isEmpty() && !sources.contains(reference)) sources.add(reference);
        }
        return sources;
    }

    private static boolean hasVerifiedCitations(String answer, JSONArray evidence, int minimumDistinct) {
        java.util.regex.Matcher citations = java.util.regex.Pattern
                .compile("\\[([^@\\]]+)@([^:]+): ([^\\]]+)\\]").matcher(answer);
        java.util.Set<String> found = new java.util.HashSet<>();
        while (citations.find()) {
            boolean matched = false;
            for (int i = 0; i < evidence.length(); i++) {
                org.json.JSONObject source = evidence.optJSONObject(i);
                if (source != null && citations.group(1).equals(source.optString("sourceId"))
                        && citations.group(2).equals(source.optString("version"))
                        && citations.group(3).equals(source.optString("location"))
                        && (!source.has("citationEligible") || source.optBoolean("citationEligible", false))) matched = true;
            }
            if (!matched) return false;
            found.add(citations.group(1) + "\u0000" + citations.group(2) + "\u0000" + citations.group(3));
        }
        return found.size() >= Math.max(1, minimumDistinct);
    }

    private static int eligibleCitationCount(JSONArray evidence) {
        java.util.Set<String> distinct = new java.util.HashSet<>();
        if (evidence == null) return 0;
        for (int i = 0; i < evidence.length(); i++) {
            JSONObject source = evidence.optJSONObject(i);
            if (source == null || (source.has("citationEligible") && !source.optBoolean("citationEligible", false))) continue;
            distinct.add(source.optString("sourceId") + "\u0000" + source.optString("version")
                    + "\u0000" + source.optString("location"));
        }
        return distinct.size();
    }

    private static String appendVerifiedSourceTitles(String answer, JSONArray evidence) {
        java.util.regex.Matcher citations = java.util.regex.Pattern
                .compile("\\[([^@\\]]+)@([^:]+): ([^\\]]+)\\]").matcher(answer);
        StringBuffer formatted = new StringBuffer();
        while (citations.find()) {
            String title = "";
            for (int i = 0; i < evidence.length(); i++) {
                org.json.JSONObject source = evidence.optJSONObject(i);
                if (source != null && citations.group(1).equals(source.optString("sourceId"))
                        && citations.group(2).equals(source.optString("version"))
                        && citations.group(3).equals(source.optString("location"))) {
                    title = source.optString("title", "");
                    break;
                }
            }
            title = title.replaceAll("[\\p{Cntrl}\\[\\]{}<>|*`_]+", " ")
                    .replaceAll("\\s+", " ").trim();
            if (title.length() > 120) title = title.substring(0, 120).trim();
            String replacement = citations.group();
            if (!title.isEmpty()) replacement += " — source: " + title;
            citations.appendReplacement(formatted, java.util.regex.Matcher.quoteReplacement(replacement));
        }
        citations.appendTail(formatted);
        return formatted.toString();
    }

    public static void download(Context context, DownloadCallback callback) {
        Context c = context.getApplicationContext();
        if (!BuildConfig.OFFLINE_QWEN_ENABLED) {
            MAIN.post(() -> callback.onError("On-device AI downloads are disabled until approved-source controls are implemented and verified."));
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            MAIN.post(() -> callback.onError("An on-phone AI operation is already running."));
            return;
        }
        cancelled = false;
        WORK.execute(() -> {
            HttpURLConnection connection = null;
            File target = modelFile(c), part = new File(target.getPath() + ".part");
            try {
                if (!runtimeAvailable(c)) throw new IOException("This phone needs an ARM64 build for on-device AI.");
                File parent = target.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("Cannot create model storage.");
                if (isModelVerified(c)) {
                    MAIN.post(() -> callback.onProgress(100));
                    MAIN.post(callback::onComplete);
                    return;
                }
                if (installStagedValidationModel(c, target, part)) {
                    MAIN.post(() -> callback.onProgress(100));
                    MAIN.post(callback::onComplete);
                    return;
                }
                long offset = part.exists() ? part.length() : 0;
                if (offset >= MODEL_BYTES) {
                    if (offset == MODEL_BYTES && MODEL_SHA.equals(sha256(part))) {
                        if (cancelled) throw new IOException("Download paused.");
                        if (!part.renameTo(target)) throw new IOException("Cannot finish model installation.");
                        cacheModelStatus(target, true);
                        MAIN.post(callback::onComplete);
                        return;
                    }
                    if (!part.delete()) throw new IOException("Cannot remove an invalid partial download.");
                    offset = 0;
                }
                if (cancelled) throw new IOException("Download paused.");
                requireDownloadSpace(c, MODEL_BYTES, offset, 0L);
                connection = (HttpURLConnection) new URL(MODEL_URL).openConnection();
                activeDownload = connection;
                if (cancelled) throw new IOException("Download paused.");
                connection.setConnectTimeout(20000); connection.setReadTimeout(30000);
                if (offset > 0) connection.setRequestProperty("Range", "bytes=" + offset + "-");
                int code = connection.getResponseCode();
                if (code != 200 && code != 206) throw new IOException("Model download returned HTTP " + code);
                if (code == 206) {
                    String contentRange = connection.getHeaderField("Content-Range");
                    if (contentRange == null || !contentRange.equals("bytes " + offset + "-" + (MODEL_BYTES - 1) + "/" + MODEL_BYTES)) {
                        throw new IOException("The model server returned an invalid resume range.");
                    }
                }
                long partialBytesToReplace = code == 206 ? 0L : part.length();
                if (code != 206) offset = 0;
                // A host may ignore Range and require a full restart. Recheck before truncating the resumable file.
                requireDownloadSpace(c, MODEL_BYTES, offset, partialBytesToReplace);
                long total = offset;
                try (InputStream input = connection.getInputStream(); OutputStream output = new FileOutputStream(part, offset > 0)) {
                    byte[] buffer = new byte[65536]; int read, previousPercent = -1;
                    while ((read = input.read(buffer)) != -1) {
                        if (cancelled) throw new IOException("Download paused. Tap Download to resume.");
                        total += read;
                        if (total > MODEL_BYTES) throw new IOException("Unexpected model size.");
                        output.write(buffer, 0, read);
                        int percent = (int) (total * 100 / MODEL_BYTES);
                        if (percent != previousPercent) { previousPercent = percent; MAIN.post(() -> callback.onProgress(percent)); }
                    }
                }
                if (part.length() != MODEL_BYTES || !MODEL_SHA.equals(sha256(part))) { part.delete(); throw new IOException("Model integrity check failed; please download again."); }
                if (cancelled) throw new IOException("Download paused.");
                if (!part.renameTo(target)) throw new IOException("Cannot finish model installation.");
                cacheModelStatus(target, true);
                MAIN.post(callback::onComplete);
            } catch (Exception e) {
                // Cancel closes the socket, which surfaces as a low-level error; report it as a pause instead.
                String error = cancelled ? "Download paused. Tap Download to resume." : e.getMessage();
                MAIN.post(() -> callback.onError(error == null ? "Model download failed." : error)); }
            finally { if (connection != null) connection.disconnect(); activeDownload = null; busy.set(false); }
        });
    }

    private static void requireDownloadSpace(Context context, long modelBytes, long completedBytes,
                                             long bytesFreedWhenRestarting) throws IOException {
        long required = AiDeviceBudget.requiredDownloadSpace(modelBytes, completedBytes);
        long usable = context.getFilesDir().getUsableSpace();
        if (usable + Math.max(0L, bytesFreedWhenRestarting) < required) {
            throw new IOException("Not enough free storage. Keep at least " + AiDeviceBudget.requiredMiB(required)
                    + " MiB free to download the optional model and preserve a 256 MiB device-space reserve.");
        }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) != -1) digest.update(b, 0, n); }
        StringBuilder s = new StringBuilder(); for (byte b : digest.digest()) s.append(String.format(java.util.Locale.ROOT, "%02x", b & 255)); return s.toString();
    }

    private static boolean installStagedValidationModel(Context context, File target, File partial) throws Exception {
        if (!"validation".equals(BuildConfig.BUILD_TYPE)) return false;
        if (target.isFile() && target.length() == MODEL_BYTES && MODEL_SHA.equals(sha256(target))) {
            cacheModelStatus(target, true);
            return true;
        }
        File external = context.getExternalFilesDir(null);
        File staged = external == null ? null : new File(external, "qwen-validation.gguf");
        if (staged == null || !staged.isFile()) return false;
        if (staged.length() != MODEL_BYTES || !MODEL_SHA.equals(sha256(staged))) {
            throw new IOException("The staged validation model failed its integrity check.");
        }
        requireDownloadSpace(context, MODEL_BYTES, 0L, partial.length());
        try (InputStream input = new FileInputStream(staged); OutputStream output = new FileOutputStream(partial)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (cancelled) throw new IOException("Model installation cancelled.");
                output.write(buffer, 0, count);
            }
        }
        if (partial.length() != MODEL_BYTES || !MODEL_SHA.equals(sha256(partial))) {
            partial.delete();
            throw new IOException("The staged validation model failed its integrity check.");
        }
        if (target.exists() && !target.delete()) throw new IOException("Cannot replace the current validation model.");
        if (!partial.renameTo(target)) throw new IOException("Cannot install the staged validation model.");
        cacheModelStatus(target, true);
        return true;
    }

}
