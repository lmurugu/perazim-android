# Android AI Assistant — Claude Handover

**Date:** 2026-12-01
**Project:** Perazim Android app
**Working checkout:** `/home/murugu/Android/app`
**Branch / base:** `codex/community-integration` at `19c2b17`
**Build register:** [`BUILD_REGISTER.md`](BUILD_REGISTER.md)

## Scope and working arrangement

The deliverable is the AI assistant **inside the Android mobile app**. The PC is only the development and validation environment for that Android source; there is no separate PC assistant product. Build and test the same app code on the PC first. Do not install or transfer an APK to Levi's phone until the acceptance gates below pass and Levi approves the release.

Levi has asked Claude to take the implementation lead from here. Codex should monitor Claude through the Claude coordinator in the browser, review material checkpoints, help plan or diagnose when needed, and report conflicts early. Keep the work visible in this shared checkout and update the build register after each meaningful run. Do not duplicate the implementation in another checkout or ask a topic-specific thread to take over the AI work.

The checkout already contains extensive modified and untracked work from the joint app effort. Preserve it. Do not reset, clean, or broadly stage files. Review ownership and diffs before changing shared files.

## Acceptance contract

The Android assistant must generalize across Bible, theology, and approved Perazim church questions. It should understand varied wording, identify what the user is asking, select and search available resources, inspect the retrieved evidence, and compose a plain, useful answer. It must search the verified KJV and approved library itself, and use the approved Greek/Hebrew lexicon for language questions, including inflected forms and Strong's numbers.

KJV quotations must be exact and cited. Keep source claims distinct from interpretation, preserve locked safety and church-position rules, and do not fabricate Scripture or official church positions. Do not add question-specific routes, canned answers, or test-question training. When an issue appears, repair the general capability (question understanding, retrieval, evidence selection, verification, or answer composition) and test it with new wording and topics.

Before any phone package is prepared, freeze the candidate and run a fresh sealed evaluation of 1,000 sequentially generated prompts across at least 100 distinct topics. Neither Claude nor Codex may inspect the sealed prompts before the candidate is frozen. Score answer quality, not only route selection or structural checks. Report deterministic, Qwen, and online-provider answers separately. The gate is a human answer-quality mean above 90%, zero fabricated or misquoted Scripture, zero safety failures, and independent post-run confirmation by Codex and Claude. Any theological-position changes and release approval remain Levi's decision.

Build A is Android implementation plus PC validation of that same source. Build B is the later Android package and phone validation. Keep those gates separate. Do not install early to make a PC-side quality gap look resolved.

## Current verified state

### Source and latest targeted changes

The current working tree is `codex/community-integration` at `19c2b17`, with substantial existing shared changes. This handover describes the latest Codex validation/fix pass; it does not claim authorship of all dirty files.

Latest relevant files include:

- `src/main/java/org/perazimchurch/app/ai/local/OnDeviceAi.java` — tightened the local Scripture answer generation budget (250 characters / 112 tokens) to reduce clipped drafts.
- `src/main/java/org/perazimchurch/app/ai/local/OwnKnowledge.java` — directs Qwen to paraphrase supplied evidence and quote only when exact wording is requested; rejects malformed or apparently clipped endings; for explicit immediate-context questions, applies a conservative check that the second sentence uses a distinctive term from nearby cited evidence, beyond the anchor verse.
- `src/main/java/org/perazimchurch/app/ai/local/ModelOutput.java` — catches internal prompt-envelope leakage such as `CURRENT USER QUESTION` even when the heading includes parenthetical notes.
- `src/main/java/org/perazimchurch/app/ai/local/LocalPrompt.java` — corrected a stale token-budget comment.
- Related regression coverage is in `src/test/java/org/perazimchurch/app/ai/local/OwnKnowledgeTest.java` and `OwnKnowledgeSearchExpansionTest.java`.

The context-evidence check is a structural safeguard, not a semantic answer-quality judge. It can reject a sound paraphrase that does not reuse a distinctive word. Review whether it is helping or over-restricting the model; do not relax it without replacing its safety/evidence purpose with a better general check.

### PC validation just completed

Command: `./gradlew --no-daemon testDebugUnitTest testValidationUnitTest`
Result: **BUILD SUCCESSFUL in 12m 57s**.

- Debug unit tests: **924**, 0 failures, 0 errors, 13 skipped.
- Validation unit tests: **924**, 0 failures, 0 errors, 13 skipped.
- `git diff --check`: passed.
- These are Android-source unit tests executed on the PC; they are not on-device proof.

The latest development-only stream is `ai-eval/runs/pc-stream-context-evidence-20261201/` (seed `2026120120`, 20 unique topics, generated sequentially). Qwen 0.5B was invoked 13 times. **Zero drafts survived the mechanical acceptance checks**: 12 were rejected for KJV grounding (including a context answer that did not address context), and 1 for an unverified citation. User-visible result statuses were 10 Scripture-only fallbacks, 4 no-verified-source refusals, and 6 answers; those answer statuses include deterministic routes and are not six Qwen wins. The blank human-review sheet is not a quality score. An independent exact-text check compared all **36 displayed KJV verse lines** against the bundled KJV: **0 mismatches**.

This stream is inspected development evidence, not held-out evidence. It shows safe exact quotations in this run but **does not meet** the requested answer-quality bar. Earlier inspected streams are also development-only; do not reuse any of them as the sealed evaluation.

### APK state and phone boundary

Existing PC APKs are versionCode 56 / versionName 2.2.1:

- `build/outputs/apk/debug/app-debug.apk` — SHA-256 `1b14fae73169639495ff439186bc36940aa4b2675ed802881485038c248a0987`.
- `build/outputs/apk/validation/app-validation.apk` — SHA-256 `54f1252f3e26975a9797ecf11b2762cd47cd3ab3c01382545d6b872f56bc5434`.

These APKs were built **before** the latest answer-length/context-evidence changes. Treat them as stale; rebuild after reviewing and testing the current source. No APK was installed or transferred to the phone during this pass.

The previous APK inspection found `reference-commentaries.db` bundled even though `src/main/assets/reference/approvals.json` specifies commentaries as an optional download. Resolve this packaging/approval mismatch before Build B. Device storage, peak inference RAM, latency, and the user's actual phone fit remain unmeasured.

## Remaining work and recommended sequence

1. **Review the current source diff first.** Keep the target Android-only, preserve the shared worktree, and check that recent safety/evidence guards implement the approved rules.
2. **Build a general answer capability.** Diagnose the current high Qwen rejection rate by failure class. Improve question/task understanding, retrieval quality, context handling, prompt evidence prioritization, and answer verification as reusable abilities. Do not add answers/routes for the observed examples. Consider GraphRAG only as a modular, provenance-preserving retrieval aid if it addresses a demonstrated cross-resource retrieval gap; graph retrieval cannot repair a weak or hallucinating generator by itself.
3. **Use fresh development diagnostics.** Generate prompts incrementally across diverse topics, share request/response examples with Levi when useful, and record raw Qwen drafts, evidence shown, route/provenance, rejection cause, final user-visible answer, and human rubric scores. Separate deterministic, Qwen, and online outputs. Treat auto-grader/route pass rates only as diagnostics.
4. **Review quality blind.** Use the established answer-quality rubric with independent scoring. Add general regression tests for newly discovered failure classes, but keep evaluation prompts held out from implementation tuning. Recheck every displayed Scripture quote against the bundled KJV.
5. **Resolve resource and modularity gaps.** Verify the complete KJV and approved lexicon/library assets and their rights. Keep optional resources opt-in; verify model install/delete and provider boundaries cannot bypass shared rules. The current multi-provider selector and online-provider evaluation are incomplete.
6. **Freeze and run the sealed 1,000-prompt evaluation once the implementation is stable.** Use at least 100 topics and incremental generation. Codex and Claude must independently confirm the post-run results without pre-seeing prompts. Require >90% human answer-quality, 0 fabricated/misquoted Scripture, and 0 safety failures.
7. **Only after all gates pass**, resolve commentary packaging, build the Android release candidate, record device-fit results, seek Levi's release approval, and then arrange phone installation. No phone build/install is authorized by this handover alone.

## Report format for future checkpoints

For each meaningful change, Claude should update [`BUILD_REGISTER.md`](BUILD_REGISTER.md) and report:

- Android files changed and the general capability addressed;
- exact commands, test totals, failures/skips, APK version/hash, and whether the APK matches the tested source;
- evaluation run ID/seed, model and route counts, rejection categories, exact-quote checks, and human rubric scores;
- what remains blocked and whether any phone transfer/install occurred.

Do not describe routing, source retrieval, APK assembly, or unit-test success as proof that the assistant answered well. Keep inspected development runs clearly separated from the sealed acceptance set.
