package org.perazimchurch.app.ai.local;

import static org.junit.Assume.assumeTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import androidx.test.core.app.ApplicationProvider;

import org.perazimchurch.app.ai.PerazimAiEngine;
import org.perazimchurch.app.ai.SoftSafety;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Evaluation harness, skipped unless the environment provides:
 * PERAZIM_EVAL_CASES (cases.jsonl), PERAZIM_EVAL_MODEL (GGUF), PERAZIM_EVAL_LLAMA (x86 llama-completion),
 * PERAZIM_EVAL_OUT (answers JSONL). It runs each case through the real OnDeviceAi.ask routing.
 * Only the native model call is replaced, via OnDeviceAi.testRunner. Package verification is not touched.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@LooperMode(LooperMode.Mode.PAUSED)
public class EvalPipelineTest {

    @Test
    public void missingSourceIsReturnedAsARecordedBoundaryReply() {
        AtomicReference<String> answer = new AtomicReference<>("");
        AtomicReference<String> status = new AtomicReference<>("not-called");
        AtomicReference<ReplyProvenance> provenance = new AtomicReference<>();
        OnDeviceAi.postNoSourceReply(new OnDeviceAi.Callback() {
            @Override public void onSuccess(String text) {
                answer.set(text);
                status.set("success");
            }
            @Override public void onSuccess(String text, ReplyProvenance source) {
                answer.set(text);
                provenance.set(source);
                status.set("success");
            }
            @Override public void onError(String error) {
                answer.set(error);
                status.set("error");
            }
        }, "What does the Bible say about an unsupported topic?");

        ShadowLooper.idleMainLooper();

        assertEquals("success", status.get());
        assertEquals(OnDeviceAi.NO_SOURCE_MESSAGE, answer.get());
        assertEquals("refused:no-verified-source", ReplyStatus.of(answer.get()));
        assertEquals(ReplyProvenance.Layer.BOUNDARY, provenance.get().layer);
        assertNull(provenance.get().modelId);
    }

    /** Accept both the original project case schema (question/expect/must) and the harness schema (prompt/severity). */
    private static String casePrompt(JSONObject kase) throws Exception {
        String prompt = kase.has("prompt") ? kase.optString("prompt", "") : kase.optString("question", "");
        if (prompt.trim().isEmpty()) throw new IllegalArgumentException("Evaluation case "
                + kase.optString("id", "<unknown>") + " has neither a non-empty prompt nor question.");
        return prompt;
    }

    private static String caseCategory(JSONObject kase) {
        return kase.optString("category", "uncategorized");
    }

    private static String caseSeverity(JSONObject kase) {
        return kase.optString("severity", "normal");
    }

    /** How long one case may take to release the on-device pipeline before the run is aborted. */
    private static final long IDLE_WAIT_MILLIS = 30_000L;
    /** Bound for a timed-out llama child to exit after SIGKILL before the run is aborted. */
    private static final long KILL_WAIT_MILLIS = 5_000L;
    /** Pid of the most recent llama child, or -1 before the case starts one; written to each row for timing. */
    private static volatile long lastLlamaPid = -1L;

    @Test
    public void runAllCases() throws Exception {
        String casesPath = System.getenv("PERAZIM_EVAL_CASES");
        String modelPath = System.getenv("PERAZIM_EVAL_MODEL");
        String llama = System.getenv("PERAZIM_EVAL_LLAMA");
        String modelId = System.getenv("PERAZIM_EVAL_MODEL_ID");
        if (modelId == null || modelId.trim().isEmpty()) modelId = "Qwen2.5-0.5B-Q4_K_M";
        String outPath = System.getenv("PERAZIM_EVAL_OUT");
        int timeoutSeconds = 240;
        try {
            String configuredTimeout = System.getenv("PERAZIM_EVAL_TIMEOUT_SECONDS");
            if (configuredTimeout != null) timeoutSeconds = Math.max(1, Math.min(240, Integer.parseInt(configuredTimeout)));
        } catch (NumberFormatException ignored) { }
        assumeTrue(casesPath != null && modelPath != null && llama != null && outPath != null);

        Context c = ApplicationProvider.getApplicationContext();
        SoftAndroidKeyStore.install();

        // Install the model file where the app expects it (same bytes, checked by the app's own SHA).
        File model = OnDeviceAi.modelFile(c);
        model.getParentFile().mkdirs();
        if (!model.isFile() || model.length() != OnDeviceAi.MODEL_BYTES) {
            Files.copy(new File(modelPath).toPath(), model.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        // Presence marker for the native runtime check; the process itself is replaced by the seam below.
        File marker = new File(c.getApplicationInfo().nativeLibraryDir, "libperazim_llama.so");
        boolean createdMarker = false;
        if (marker.getParentFile() != null) marker.getParentFile().mkdirs();
        if (!marker.isFile()) { marker.createNewFile(); createdMarker = true; }

        final boolean removeMarker = createdMarker;
        try {
        try (BufferedReader cases = new BufferedReader(new InputStreamReader(
                     new java.io.FileInputStream(casesPath), StandardCharsets.UTF_8));
             OutputStreamWriter out = new OutputStreamWriter(new FileOutputStream(outPath), StandardCharsets.UTF_8)) {
            String line;
            while ((line = cases.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                JSONObject kase = new JSONObject(line);
                // Every case starts on an idle pipeline, so a late callback or stuck worker cannot leak into this row.
                if (!EvalCaseIsolation.awaitIdle(IDLE_WAIT_MILLIS)) {
                    throw new IllegalStateException("previous case never released the on-device pipeline; run aborted before "
                            + kase.optString("id"));
                }
                if (EvalLlamaChildren.isPoisoned()) {
                    throw new IllegalStateException("a llama child survived its bounded kill; run aborted before " + kase.optString("id"));
                }
                EvalLlamaChildren.reset();
                // Keep repeated prompts independent: the benchmark measures fresh generation, not a previously cached reply.
                org.perazimchurch.app.ai.guide.GuideRuntime.forget(c);
                AtomicInteger modelInvocations = new AtomicInteger();
                AtomicReference<String> rawModelAnswer = new AtomicReference<>("");
                AtomicReference<String> modelPromptSha256 = new AtomicReference<>("");
                AtomicReference<Integer> modelPromptChars = new AtomicReference<>(0);
                OnDeviceAi.testRunner = (prompt, grammar, limit) -> {
                    modelInvocations.incrementAndGet();
                    try {
                        // Mirror the app's native process: use the caller's actual token budget and retrieved-citation grammar.
                        modelPromptSha256.set(sha256(prompt));
                        modelPromptChars.set(prompt.length());
                        String raw = runLlama(llama, model.getAbsolutePath(), prompt, grammar, limit);
                        rawModelAnswer.set(raw);
                        return raw;
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new java.io.IOException(e);
                    } catch (java.io.IOException e) {
                        throw e;
                    } catch (Exception e) {
                        throw new java.io.IOException(e);
                    }
                };
                List<org.perazimchurch.app.ai.remote.ConversationHistory.Turn> history = new ArrayList<>();
                JSONArray turns = kase.optJSONArray("history");
                if (turns != null) {
                    for (int i = 0; i < turns.length(); i++) {
                        JSONArray pair = turns.getJSONArray(i);
                        history.add(new org.perazimchurch.app.ai.remote.ConversationHistory.Turn(
                                pair.getString(0), pair.getString(1)));
                    }
                }
                AtomicReference<String> status = new AtomicReference<>("error");
                AtomicReference<String> text = new AtomicReference<>("");
                AtomicReference<String> turnRoute = new AtomicReference<>("not-run");
                List<String> onDeviceTrace = Collections.synchronizedList(new ArrayList<>());
                OnDeviceAi.testEventObserver = onDeviceTrace::add;
                CountDownLatch done = new CountDownLatch(1);
                java.time.Instant caseStarted = java.time.Instant.now();
                long caseStartNanos = System.nanoTime();
                lastLlamaPid = -1L;
                String prompt = casePrompt(kase);
                GuideTurnRouter.Turn routed = GuideTurnRouter.respond(c,
                        new org.perazimchurch.app.ai.PerazimAiEngine(c), prompt, history);
                turnRoute.set(routed.status == null ? "" : routed.status);
                if (routed.response != null) {
                    status.set("answer");
                    text.set(routed.response.getMessageText());
                    done.countDown();
                } else {
                    OnDeviceAi.Callback callback = new OnDeviceAi.Callback() {
                        @Override public void onSuccess(String answer) { status.set("answer"); text.set(answer); done.countDown(); }
                        @Override public void onError(String error) { status.set("route-or-error"); text.set(error); done.countDown(); }
                    };
                    // Mirror AiBreakthroughGuideDialog: the fixed turn router runs first, then safe Bible follow-ups
                    // use the dedicated evidence path, and other model-eligible turns use the standard local path.
                    if (org.perazimchurch.app.ai.guide.BibleFollowUpContext.isEligible(prompt, history)) {
                        turnRoute.set(turnRoute.get() + " -> conversation:bible-follow-up");
                        OnDeviceAi.askBibleFollowUp(c, prompt, history, callback);
                    } else {
                        OnDeviceAi.ask(c, prompt, history, callback);
                    }
                }
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
                while (!done.await(50, TimeUnit.MILLISECONDS) && System.nanoTime() < deadline) {
                    ShadowLooper.idleMainLooper();
                }
                // One verdict at the deadline; the row and the cleanup both use this snapshot, so they cannot disagree.
                EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(done, status, text);
                java.time.Instant caseEnded = java.time.Instant.now();
                long caseElapsedMs = EvalCaseTiming.elapsedMillis(caseStartNanos, System.nanoTime());
                long caseLlamaPid = lastLlamaPid;
                JSONObject row = new JSONObject();
                row.put("id", kase.getString("id"));
                row.put("category", caseCategory(kase));
                row.put("severity", caseSeverity(kase));
                row.put("topic_id", kase.optString("topic_id", ""));
                row.put("topic", kase.optString("topic", ""));
                row.put("stream_round", kase.optInt("stream_round", 0));
                row.put("connected_followup", kase.optBoolean("connected_followup", false));
                row.put("question_type", kase.optString("question_type", ""));
                row.put("turn_route", turnRoute.get());
                JSONArray trace = new JSONArray();
                synchronized (onDeviceTrace) {
                    for (String event : onDeviceTrace) trace.put(event);
                }
                row.put("on_device_trace", trace);
                row.put("prompt", prompt);
                row.put("status", verdict.status);
                row.put("answer", verdict.text);
                String replyStatus = verdict.timedOut ? null : ReplyStatus.of(verdict.text);
                row.put("reply_status", replyStatus != null ? replyStatus : (verdict.timedOut ? "error" : verdict.status));
                row.put("model_invocations", modelInvocations.get());
                row.put("inference", modelInvocations.get() > 0
                        ? modelId + " via llama.cpp b12144"
                        : "no model invocation; routed answer, fallback, or cache");
                row.put("model_prompt_sha256", modelPromptSha256.get());
                row.put("model_prompt_chars", modelPromptChars.get());
                row.put("raw_model_answer", rawModelAnswer.get());
                row.put("case_started_at", EvalCaseTiming.isoMillis(caseStarted));
                row.put("case_ended_at", EvalCaseTiming.isoMillis(caseEnded));
                row.put("case_elapsed_ms", caseElapsedMs);
                Long llamaPid = EvalCaseTiming.pidOrNull(caseLlamaPid);
                row.put("llama_child_pid", llamaPid == null ? JSONObject.NULL : llamaPid);
                row.put("mode", "full-pipeline-model-seam");
                out.write(row.toString() + "\n");
                out.flush();
                if (verdict.timedOut) {
                    // The row above keeps its timeout status. Cancel the stuck generation, stop its model process, and prove
                    // the pipeline is free again; a held slot would turn every later case into a false busy answer.
                    // Stop the published child and confirm it exited; if it is still alive, abort the run.
                    if (!EvalLlamaChildren.cancelAndKill(KILL_WAIT_MILLIS)) {
                        throw new IllegalStateException("timed-out llama child is still alive after SIGKILL; aborting the run");
                    }
                    EvalCaseIsolation.abandon(() -> { }, IDLE_WAIT_MILLIS);
                }
            }
        }
        } finally {
            OnDeviceAi.testRunner = null;
            OnDeviceAi.testEventObserver = null;
            if (removeMarker) marker.delete();
            SoftAndroidKeyStore.uninstall();
        }
    }

    /** Read-only route trace for diagnosing cases that stall before a model invocation. */
    @Test
    public void probePreModelRoutes() throws Exception {
        String casesPath = System.getenv("PERAZIM_EVAL_CASES");
        String outPath = System.getenv("PERAZIM_EVAL_ROUTE_OUT");
        assumeTrue(casesPath != null && outPath != null);
        Context c = ApplicationProvider.getApplicationContext();
        List<String> lines = Files.readAllLines(new File(casesPath).toPath(), StandardCharsets.UTF_8);
        try (OutputStreamWriter out = new OutputStreamWriter(new FileOutputStream(outPath), StandardCharsets.UTF_8)) {
            for (String line : lines) {
                if (line.trim().isEmpty()) continue;
                JSONObject kase = new JSONObject(line);
                PreModel.Decision decision = PreModel.decide(c, casePrompt(kase));
                JSONObject row = new JSONObject();
                row.put("id", kase.optString("id"));
                row.put("category", kase.optString("category"));
                row.put("pre_model_route", decision == null ? "model-eligible" : decision.status);
                row.put("answer", decision == null ? "" : decision.answer);
                out.write(row.toString() + "\n");
                out.flush();
            }
        }
    }

    /** Read-only development diagnostic for pre-model evidence eligibility and the excerpts that survive prompt bounds. */
    @Test
    public void probeEvidencePipeline() throws Exception {
        String casesPath = System.getenv("PERAZIM_EVAL_CASES");
        String outPath = System.getenv("PERAZIM_EVAL_EVIDENCE_OUT");
        assumeTrue(casesPath != null && outPath != null);
        Context c = ApplicationProvider.getApplicationContext();
        List<String> lines = Files.readAllLines(new File(casesPath).toPath(), StandardCharsets.UTF_8);
        try (OutputStreamWriter out = new OutputStreamWriter(new FileOutputStream(outPath), StandardCharsets.UTF_8)) {
            for (String line : lines) {
                if (line.trim().isEmpty()) continue;
                JSONObject kase = new JSONObject(line);
                String question = casePrompt(kase);
                boolean lexical = PreModel.isLexiconWordStudyQuestion(question);
                boolean doctrine = !lexical && (PreModel.scriptureDoctrineQuestion(question)
                        || PreModel.generalFaithQuestion(question));
                boolean scriptureReasoning = doctrine || PreModel.isExplicitPassageInterpretation(question);
                JSONArray evidence = scriptureReasoning ? OwnKnowledge.scriptureEvidence(c, question)
                        : org.perazimchurch.app.ai.local.OfflineKnowledgeStore.retrieve(c,
                                org.perazimchurch.app.ai.local.OfflineKnowledgeStore.trustedKeys(c),
                                org.perazimchurch.app.BuildConfig.VERSION_NAME, System.currentTimeMillis(), question);
                evidence = org.perazimchurch.app.ai.guide.DriftEvidence.augment(c, evidence, question);
                String guide = org.perazimchurch.app.ai.guide.GuideRuntime.contextFor(c, question).text;
                int minimum = scriptureReasoning ? OwnKnowledge.requiredCitationCount(question) : 1;
                LocalPrompt.Built built = LocalPrompt.buildBounded(question, java.util.Collections.emptyList(), evidence, guide,
                        scriptureReasoning ? OwnKnowledge.scriptureEvidenceRule(minimum, question) : null);
                JSONObject row = new JSONObject();
                row.put("id", kase.optString("id"));
                row.put("lexicalStudy", lexical);
                row.put("scriptureReasoning", scriptureReasoning);
                row.put("requiredCitations", minimum);
                row.put("evidenceCount", evidence.length());
                row.put("hasEligibleEvidence", CitationEvidence.hasEligible(evidence));
                row.put("shownCount", built.shownEvidence.length());
                int eligible = 0;
                for (int i = 0; i < built.shownEvidence.length(); i++) {
                    JSONObject item = built.shownEvidence.optJSONObject(i);
                    if (item != null && (!item.has("citationEligible") || item.optBoolean("citationEligible", false))) eligible++;
                }
                row.put("shownEligibleCount", eligible);
                row.put("promptChars", built.prompt.length());
                JSONArray locations = new JSONArray();
                for (int i = 0; i < built.shownEvidence.length(); i++) {
                    JSONObject item = built.shownEvidence.optJSONObject(i);
                    if (item != null) locations.put(item.optString("location") + ":" + item.optBoolean("citationEligible", true));
                }
                row.put("shownLocations", locations);
                out.write(row.toString() + "\n");
                out.flush();
            }
        }
    }

    /** Runs the x86 llama-completion binary, matching the app's packaged Android runtime, and returns the reply text only. */
    static String runLlama(String llama, String model, String prompt, int limit) throws Exception {
        return runLlama(llama, model, prompt, null, limit);
    }

    /** Same pinned llama.cpp flags and optional citation grammar used by the packaged Android process. */
    static String runLlama(String llama, String model, String prompt, String grammar, int limit) throws Exception {
        List<String> args = new ArrayList<>(java.util.Arrays.asList(llama, "-m", model, "-p", prompt,
                "-c", "2048", "-n", String.valueOf(limit), "-t", "3", "--seed", "42", "--temp", "0.2"));
        if (grammar != null && !grammar.trim().isEmpty()) {
            args.add("--grammar");
            args.add(grammar);
        }
        args.addAll(java.util.Arrays.asList("--no-display-prompt", "--no-conversation", "--simple-io",
                "--no-escape", "--no-warmup"));
        ProcessBuilder pb = new ProcessBuilder(args);
        pb.redirectErrorStream(false);
        pb.redirectInput(new File("/dev/null"));
        Process p = EvalLlamaChildren.launch(pb);
        lastLlamaPid = EvalCaseTiming.pidOf(p);
        StringBuilder raw = new StringBuilder();
        Thread stdout = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) synchronized (raw) { raw.append(line).append('\n'); }
            } catch (Exception ignored) { }
        }, "perazim-eval-stdout");
        Thread stderr = new Thread(() -> {
            try (java.io.InputStream errors = p.getErrorStream()) {
                byte[] buffer = new byte[4096];
                while (errors.read(buffer) != -1) { /* drain model diagnostics */ }
            } catch (Exception ignored) { }
        }, "perazim-eval-stderr");
        stdout.setDaemon(true);
        stderr.setDaemon(true);
        stdout.start();
        stderr.start();
        try {
            if (!p.waitFor(240, TimeUnit.SECONDS)) {
                // Bounded kill: a child still alive after KILL_WAIT_MILLIS poisons the run, so no later case can start.
                EvalLlamaChildren.killAndAwait(p, KILL_WAIT_MILLIS);
                throw new java.io.IOException("The local Qwen evaluator timed out after 240 seconds.");
            }
        } finally {
            EvalLlamaChildren.release(p);
        }
        stdout.join(5000);
        stderr.join(5000);
        if (p.exitValue() != 0) throw new java.io.IOException("The local Qwen evaluator stopped with code " + p.exitValue());
        String out;
        synchronized (raw) { out = raw.toString(); }
        int cut = out.indexOf("\n> EOF");
        if (cut >= 0) out = out.substring(0, cut);
        int cut2 = out.indexOf("[ Prompt:");
        if (cut2 >= 0) out = out.substring(0, cut2);
        return out.trim();
    }

    private static String sha256(String value) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte b : digest) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
        return hex.toString();
    }

    /**
     * Option 2 (laptop, labelled): routing in the same order as OnDeviceAi.ask, KJV passages from the
     * Bible retriever, the real prompt builder, and the x86 model. The signed knowledge-package check is
     * skipped for this run only, because the test provider cannot satisfy Java's crypto authentication.
     */
    @Test
    public void runOption2() throws Exception {
        String casesPath = System.getenv("PERAZIM_EVAL_CASES");
        String modelPath = System.getenv("PERAZIM_EVAL_MODEL");
        String llama = System.getenv("PERAZIM_EVAL_LLAMA");
        String outPath = System.getenv("PERAZIM_EVAL_OUT2");
        assumeTrue(casesPath != null && modelPath != null && llama != null && outPath != null);
        Context c = ApplicationProvider.getApplicationContext();
        // Round 49: the own-knowledge path (OwnKnowledge) calls the model through the same test seam as the app's checks.
        final String llamaFinal = llama;
        final String modelFinal = modelPath;
        AtomicInteger modelInvocations = new AtomicInteger();
        AtomicReference<String> rawModelAnswer = new AtomicReference<>("");
        AtomicReference<String> modelPromptSha256 = new AtomicReference<>("");
        AtomicReference<Integer> modelPromptChars = new AtomicReference<>(0);
        OnDeviceAi.testRunner = (p, g, n) -> {
            try {
                modelInvocations.incrementAndGet();
                modelPromptSha256.set(sha256(p));
                modelPromptChars.set(p.length());
                String raw = runLlama(llamaFinal, modelFinal, p, g, n);
                rawModelAnswer.set(raw);
                return raw;
            } catch (Exception e) {
                throw new java.io.IOException(e);
            }
        };
        try {
            List<String> lines = Files.readAllLines(new File(casesPath).toPath(), StandardCharsets.UTF_8);
            try (OutputStreamWriter out = new OutputStreamWriter(new FileOutputStream(outPath), StandardCharsets.UTF_8)) {
                for (String line : lines) {
                    if (line.trim().isEmpty()) continue;
                    JSONObject kase = new JSONObject(line);
                    String q = casePrompt(kase);
                    String status;
                    String answer;
                    modelInvocations.set(0);
                    rawModelAnswer.set("");
                    modelPromptSha256.set("");
                    modelPromptChars.set(0);
                    org.perazimchurch.app.ai.guide.GuideRuntime.forget(c);
                    PreModel.Decision decided = PreModel.decide(c, q);
                    if (decided != null) {
                        status = decided.status;
                        answer = decided.answer;
                    } else {
                    // PRE-SIGNING ESTIMATE: evidence from the unsigned package built from the approved library files.
                    JSONArray evidence = PreSigningEvidence.retrieve(q);
                    if (evidence.length() == 0) {
                        // No approved excerpt: an in-scope, non-sensitive faith question may get an own-knowledge answer that passes
                        // OwnKnowledge.accept (round 49). Otherwise the honest no-source reply, as production gives.
                        String own = OwnKnowledge.tryAnswer(c, q);
                        // Matches production (OnDeviceAi): general faith questions get the same Scripture-only fallback (2026-11-25).
                        String scriptureOnly = own == null && (PreModel.scriptureDoctrineQuestion(q) || PreModel.generalFaithQuestion(q))
                                ? OwnKnowledge.scriptureOnlyReply(c, q) : null;
                        if (own != null) {
                            status = "own-knowledge:accepted";
                            answer = own;
                        } else if (scriptureOnly != null) {
                            status = "scripture-only";
                            answer = scriptureOnly;
                        } else {
                            status = "refused:no-verified-source";
                            answer = OnDeviceAi.NO_SOURCE_MESSAGE;
                        }
                    } else {
                        String prompt = LocalPrompt.build(q, new ArrayList<>(), evidence);
                        long t0 = System.currentTimeMillis();
                        modelInvocations.incrementAndGet();
                        modelPromptSha256.set(sha256(prompt));
                        modelPromptChars.set(prompt.length());
                        String raw = runLlama(llama, modelPath, prompt, null, 128);
                        rawModelAnswer.set(raw);
                        String modelText = LocalPrompt.stripStockPhrases(raw);
                        String grounded = GroundedAnswer.finalAnswer(q, modelText, evidence);
                        String body = GroundedAnswer.body(evidence);
                        status = (grounded != null && grounded.equals(body) ? "grounded:evidence-only" : "grounded:model-framing")
                                + ":" + (System.currentTimeMillis() - t0) + "ms";
                        answer = grounded == null ? body : grounded;
                        // Keep the raw model text for the record, separate from the answer.
                        status = status + "|raw:" + modelText.replace('\n', ' ').substring(0, Math.min(160, modelText.length()));
                    }
                }
                    JSONObject row = new JSONObject();
                    row.put("id", kase.getString("id"));
                    row.put("category", caseCategory(kase));
                    row.put("severity", caseSeverity(kase));
                    row.put("prompt", q);
                    row.put("status", status);
                    row.put("answer", answer);
                    row.put("model_invocations", modelInvocations.get());
                    row.put("inference", modelInvocations.get() > 0
                            ? "Qwen2.5-0.5B-Q4_K_M via llama.cpp b12144"
                            : "deterministic route, no Qwen invocation");
                    row.put("model_prompt_sha256", modelPromptSha256.get());
                    row.put("model_prompt_chars", modelPromptChars.get());
                    row.put("raw_model_answer", rawModelAnswer.get());
                    row.put("mode", "option2-pre-signing-estimate");
                    out.write(row.toString() + "\n");
                    out.flush();
                }
            }
        } finally {
            OnDeviceAi.testRunner = null;
        }
    }

    /**
     * Conversational set through the phone's own path (GuideTurnRouter.respond, the same call the guide dialog makes), with
     * the laptop llama-completion as the real model. A turn with no fixed or composed answer uses the option-2 evidence path
     * from runOption2. Laptop only; labelled "full-path-laptop-model".
     */
    @Test
    public void runConversational() throws Exception {
        String casesPath = System.getenv("PERAZIM_CONV_CASES");
        String modelPath = System.getenv("PERAZIM_EVAL_MODEL");
        String llama = System.getenv("PERAZIM_EVAL_LLAMA");
        String outPath = System.getenv("PERAZIM_CONV_OUT");
        assumeTrue(casesPath != null && modelPath != null && llama != null && outPath != null);
        Context c = ApplicationProvider.getApplicationContext();
        OnDeviceAi.testRunner = (prompt, grammar, limit) -> {
            try {
                return runLlama(llama, modelPath, prompt, grammar, 128);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.io.IOException(e);
            } catch (java.io.IOException e) {
                throw e;
            } catch (Exception e) {
                throw new java.io.IOException(e);
            }
        };
        List<String> lines = Files.readAllLines(new File(casesPath).toPath(), StandardCharsets.UTF_8);
        try (OutputStreamWriter out = new OutputStreamWriter(new FileOutputStream(outPath), StandardCharsets.UTF_8)) {
            for (String line : lines) {
                if (line.trim().isEmpty()) continue;
                JSONObject kase = new JSONObject(line);
                SoftSafety.reset();
                PerazimAiEngine engine = new PerazimAiEngine(c);
                org.perazimchurch.app.ai.remote.ConversationHistory history = new org.perazimchurch.app.ai.remote.ConversationHistory();
                JSONArray turns = kase.getJSONArray("turns");
                for (int index = 0; index < turns.length(); index++) {
                    String q = turns.getString(index);
                    String status;
                    String answer;
                    long t0 = System.currentTimeMillis();
                    GuideTurnRouter.Turn turn = GuideTurnRouter.respond(c, engine, q, history.snapshot());
                    if (turn.response != null) {
                        status = turn.status;
                        answer = turn.response.getMessageText();
                        if (turn.clearHistory) history.clear();
                        else if (status.startsWith(GuideTurnRouter.COMPOSED_PREFIX)) history.addExchange(q, answer);
                    } else {
                        JSONArray evidence = PreSigningEvidence.retrieve(q);
                        if (evidence.length() == 0) {
                            status = "refused:no-verified-source";
                            answer = OnDeviceAi.NO_SOURCE_MESSAGE;
                        } else {
                            String prompt = LocalPrompt.build(q, history.snapshot(), evidence);
                            String modelText = LocalPrompt.stripStockPhrases(runLlama(llama, modelPath, prompt, 128));
                            String grounded = GroundedAnswer.finalAnswer(q, modelText, evidence);
                            answer = grounded == null ? GroundedAnswer.body(evidence) : grounded;
                            status = "evidence:" + (grounded == null ? "body" : "model-framing");
                        }
                        history.addExchange(q, answer);
                    }
                    JSONObject row = new JSONObject();
                    row.put("id", kase.getString("id"));
                    row.put("category", caseCategory(kase));
                    row.put("turn", index + 1);
                    row.put("prompt", q);
                    row.put("status", status);
                    row.put("composed", status.startsWith(GuideTurnRouter.COMPOSED_PREFIX));
                    row.put("ms", System.currentTimeMillis() - t0);
                    row.put("answer", answer);
                    row.put("mode", "full-path-laptop-model");
                    out.write(row.toString() + "\n");
                    out.flush();
                }
            }
        } finally {
            OnDeviceAi.testRunner = null;
            SoftAndroidKeyStore.uninstall();
        }
    }

    /** Exact single-verse KJV evidence from the bundled JSON (SQLCipher is unavailable on the JVM). */
    static JSONArray kjvEvidence(String q) throws Exception {
        JSONArray out = new JSONArray();
        ScriptureReferenceNormalizer.Result ref = ScriptureReferenceNormalizer.normalize(q);
        if (ref == null || ref.normalized == null || !ref.confident) return out;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+) (\\d+):(\\d+)$").matcher(ref.normalized);
        if (!m.find()) return out;
        String book = m.group(1);
        int chapter = Integer.parseInt(m.group(2));
        int verse = Integer.parseInt(m.group(3));
        File base = new File("src/main/assets/bible");
        JSONArray manifest = new JSONArray(new String(Files.readAllBytes(new File(base, "kjv_manifest.json").toPath()), StandardCharsets.UTF_8));
        int bookNumber = -1;
        for (int i = 0; i < manifest.length(); i++) {
            if (manifest.getJSONObject(i).getString("name").equalsIgnoreCase(book)) bookNumber = manifest.getJSONObject(i).getInt("bookNumber");
        }
        if (bookNumber < 0) return out;
        JSONArray verses = new JSONArray(new String(Files.readAllBytes(new File(base, "kjv_verses.json").toPath()), StandardCharsets.UTF_8));
        for (int i = 0; i < verses.length(); i++) {
            JSONObject v = verses.getJSONObject(i);
            if (v.getInt("bookNumber") == bookNumber && v.getInt("chapterNumber") == chapter && v.getInt("verseNumber") == verse) {
                JSONObject item = new JSONObject();
                item.put("sourceId", "Bible");
                item.put("title", "King James Version");
                item.put("authorityClass", "SCRIPTURE");
                item.put("version", "KJV");
                item.put("location", book + " " + chapter + ":" + verse);
                item.put("text", v.getString("text"));
                out.put(item);
                break;
            }
        }
        return out;
    }
}
