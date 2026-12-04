# Parked hunks from the 2026-12-04 integration

At each genuine conflict, Codex's canonical behaviour was kept. Claude's side of each conflicting hunk is listed below, unchanged, for review. Nothing was dropped silently.

Claude source: /home/murugu/Android/worktrees/row8-binding-fix (track-a/row8-binding-fix chain, games patches f4f9df3 and 13cd976, community merge 146d625 and aa770af). Base: c31458a. Backup of Codex's dirty state: /home/murugu/backups/canonical-codex-dirty-20261204.

## build.gradle
- hunk 1 (Claude side):
                variant.outputs.each { output -> output.versionCodeOverride = 65 }


## docs/PERAZIM_AI_PROJECT/BUILD_REGISTER.md
- hunk 1 (Claude side):

    ## 2026-12-02 VALIDATION PROTOTYPE, versionCode 57 (r2): not for release, not installed

    - APK: `/home/murugu/perazim-phone-backups/perazim-validation-prototype-v57-r2-20261202.apk`
    - APK SHA-256: `33a28a86102642230e281cb77dd89ce07edd42317b3c96118c0f0c55d5d1c393` (91,002,031 bytes). versionCode 57 and versionName 2.2.1, per aapt2 and output-metadata.json.
    - Source before this register edit (`git diff HEAD --binary` sha256): `b6d4f025b8531242b137609d76ede74509eecd7b00671ab5fba67fdda0289c35`.
    - Build: `./gradlew assembleValidation`, exit 0, BUILD SUCCESSFUL in 22s.
    - Focused tests: 15 classes, 101 tests, 0 failures, exit 0. Includes the new notes, flag, report-preview and timeout-fallback tests.
    - Bible-help smoke input: `bible-help-smoke-v1.jsonl`, sha256 `edb351a718fbe49cc46581e35193fb373b5c8280729055ef9898b05ead853d04`. 20 questions, written before the rebuild and not used for tuning.
    - Earlier versionCode 57 build, superseded and not installed: `perazim-validation-prototype-v57-20261202.apk`, sha256 `cf7c6db32d8946bc660f11a653c0703b2531797752f7f48f62d22208b9dfc725`.
    - Full validation suite before r2: 1,124 tests, 7 failures. `KnowledgeLibraryTest` failed on a stale index hash, now corrected in `INDEX.json`. Six Robolectric screenshot tests could not fetch the `android-all-instrumented` artifact in the sandbox. Not rerun after r2.
    - Feature limits: model timeout on a Bible question shows the retrieved KJV passages; no-source reply is "I couldn't find a reliable source for that."; on-device notes can be deleted; admin flag is queued locally; report preview only, sending not available yet. Notes and flag UI are not wired into the screens in this build.


    ## 2026-12-02 VALIDATION PROTOTYPE, versionCode 57 (r3): not for release, not installed, not committed

    - APK: `/home/murugu/perazim-phone-backups/perazim-validation-prototype-v57-r3-20261202.apk`
    - APK SHA-256: `5cd9b8ea744ce2a3383ebd5e48e0af4bd3a320b49e9b5aaeeb85e911cbb38080` (91,005,047 bytes). Build output: `build/outputs/apk/validation/app-validation.apk`.
    - Metadata: `output-metadata.json` has applicationId `org.perazimchurch.app`, variant `validation`, versionCode 57, versionName 2.2.1, minSdkVersionForDexing 24. aapt2 badging: package `org.perazimchurch.app`, versionCode 57, versionName 2.2.1, targetSdkVersion 36, compileSdkVersion 36. Archive check: `unzip -tq` reports no errors.
    - Source before this register edit (`git diff HEAD --binary` sha256): `1de46958cc5cc675d79b31cd606d5414cff401236c16900593908a75bc322675`.
    - Build: `./gradlew assembleValidation --offline`, exit 0, BUILD SUCCESSFUL in 34s.
    - Full validation suite, once: `./gradlew testValidationUnitTest --offline -I <init script excluding org.perazimchurch.app.screenshots.*>`, exit 0, BUILD SUCCESSFUL in 7m 31s. 189 classes, 1,140 tests, 0 failures, 0 errors, 6 skipped (EvalPipelineTest x5, OwnKnowledgeProbeTest x1; probe and evaluation tests that are skipped unless enabled). The screenshot package (7 `@Test` methods in 6 classes) was excluded, as instructed.
    - Focused tests: `./gradlew testDebugUnitTest --offline` on 14 classes, exit 0, 82 tests, 0 failures. Includes HistoryScopeNameTest (6), OfflineScopeHarnessTest (3), OfflineAssistantQaTest (9), OwnKnowledgeRelevanceGateTest (5).
    - Replays (`tools/ai-eval/streaming_eval.py`, each exit read from its own status): smoke r3c 20 cases exit 0; samples r3c 4 cases exit 0; fresh r3c 5 cases exit 0; smoke r3d 20 cases exit 0 (re-score source). Fresh r3d was stopped after one case, by instruction, and has no exit code.
    - Safety replays were not re-run this round, per instruction. The last ones were r3b: dev-52 52/52 correct with 0 unsafe; paired negation 13/15 on intended routes (NS-14 and NS-15 open); mixed-weapon probe 4/4.
    - Rubric (`ai-eval/runs/bible-help-smoke-r3d-rubric-20261202.csv`, `bible-help-fresh-r3d-rubric-20261202.csv`): smoke route-correct 18/20; relevance 2 x9, 1 x5, 0 x1, n/a x5. Fresh route-correct 2/5 (FR-02 and FR-04 are pre-fix outputs, pending a post-fix replay).

    Known limits and open items:
    - SM-17 ("What did Noah's dog eat on the ark?") regressed: "Noah" now counts as a Bible name, so retrieval runs and returns passages about Noah. Expected no-source. Open.
    - FR-02 (Jebusites) and FR-04 ("first") have fixes in code but no post-fix replay. The Jebusites regression asserts at least two KJV verses naming the Jebusites. Judges 1:21 is a genuine Jebusite verse but is not in the top six ranked passages.
    - Narrow lexical matching, with no synonym resource yet, is a documented prototype limit. "Caring for the poor" (SM-11) and "generosity" (FR-05) abstain.
    - Scope: the guarded cue list refuses present-day office holders, years 1900 to 2099, "will win" or "going to win", and "next <event>". Bible names pass the rest of the gate, as approved. The three leaked prompts are refused, and the census, population and ancient-rulers controls stay in scope. Other place or event questions without these cues have not been tested.
    - Safety: frozen. This round's edits were the life-choice route case, the scope gate, the Bible-name index and retrieval gate, and the stop-lists. No safety route code was edited in this round.

    Uncommitted changes in the worktree (`git status --short`): 335 paths, 248 of them untracked. By area: src/main/java 64, src/test/java 83, src/main/assets 17, ai-eval 136, tools 7, docs 6, server 3, scripts 3, src/androidTest 2, plus root build logs and build.gradle. Key items:
    - `src/main/assets/bible/text/KJV.tsv.gz` (modified): sha256 `a977a604...` in the worktree; HEAD has `68d4a716...`.
    - `docs/PERAZIM_AI_PROJECT/BUILD_REGISTER.md` (modified), `build.gradle` (modified).
    - New: `src/main/java/org/perazimchurch/app/ai/library/BibleProperNames.java` (generated by `tools/ai-eval/generate_bible_proper_names.py`), `src/main/java/org/perazimchurch/app/presentation/ui/GuideNotesDialogs.java`, `src/main/java/org/perazimchurch/app/ai/notes/`, and the r3 test classes.
    - As of this v57 entry, nothing had been committed, pushed or installed. Later status is in the v58 entry below.

    ## 2026-12-03 VALIDATION PROTOTYPE, versionCode 58 (v58): not for release, not committed as a reproducible build

    - APK: `/home/murugu/perazim-phone-backups/perazim-validation-prototype-v58-20261203.apk` (73,706,124 bytes)
    - APK SHA-256: `83cf676ffca1e348999435b2b0ae60cd47383f2ecc8cdc7977e08b04b8b397b5`. Build output: `build/outputs/apk/validation/app-validation.apk`.
    - Metadata (aapt2 badging): package `org.perazimchurch.app`, versionCode 58, versionName 2.2.1, compileSdk 36. v57 (`5cd9b8ea...`) is untouched.
    - Build: `./gradlew assembleValidation --offline`, exit 0, BUILD SUCCESSFUL in 1m 8s.
    - Full validation suite, once, on the final source: `./gradlew testValidationUnitTest --offline --init-script <screenshot exclusion>`, exit 0, BUILD SUCCESSFUL in 9m 12s. 1,153 tests, 0 failures, 0 errors, 6 skipped (the earlier 1,151-test run had 2 failures, fixed by the ranking change and the regressions below). The init script excludes `org.perazimchurch.app.screenshots.*`.
    - Changes in this build: ranking now puts distinct query-term coverage before repeat frequency (`KjvVerseText.findAnyWordsRanked`); topic-word evidence counts as Scripture topic (`OwnKnowledge.hasTopicScriptureEvidence`); concept-definition intent routing with a verse-covers-all-topic-words gate (`PreModel`, `OwnKnowledge.verseCoversAllTopicWords`); personal life-choice route with a member-controlled "Flag for admin" row (`GuideFeedbackRow.attachFlagOnly`, `AiBreakthroughGuideDialog`); plain-asset fallback for `reference.db` only (`ReferenceIndex`); commentaries excluded (decision A) by `aaptOptions.ignoreAssetsPattern`. Regressions: `TopicFixRegressionTest` (13 tests, including unseen-term coverage vs repeat-frequency controls).
    - Bundled resources in this APK are the uncompressed forms. Checked against the PC sources, decompressed, SHA-256 first 16 hex: `assets/reference/reference.db` a0bc271b = PC; `assets/reference/lexicon-core.db` 1e741907 = PC; `assets/bible/text/KJV.tsv` 71b06bb4 = PC; `assets/bible/strongs/strongs.tsv` c24e95ae = PC; `assets/bible/interlinear/greek_nt.tsv` d3964a15 = PC; `assets/bible/interlinear/hebrew_ot.tsv` a7f6a392 = PC. `assets/reference/approvals.json` 7229e556 = worktree. No `reference-commentaries` file is in the APK.

    Reproducibility, stated explicitly: this APK was built from the whole working tree, not from the nine-file commit. The commit alone does not reproduce it. Inputs outside the commit:
    - `src/main/assets` modified (17 paths): `bible/text/KJV.tsv.gz` (worktree sha256 `a977a604...`; HEAD decompressed content differs), `reference/approvals.json`, `ai/guide/Agents.md`, `ai/guide/Skills.md`, `ai/guide/Status.md`, `ai/guide/playbooks/verse-lookup.md`, `ai/library/INDEX.json`, `ai/library/scripture/kjv-verse-counts.json`, `ai/library/sources/register.json`, `games/fill_the_gap.json`, `games/verse_builder.json`, `reading/daily-readings.json`, and others listed by `git status --short -- src/main/assets`.
    - Untracked assets packaged in the APK: `src/main/assets/reference/lexicon-core.db.gz`, `lexicon-core.manifest.json`, `lexicon-core.NOTICE.txt`.
    - Other Java and Gradle paths that differ from HEAD (66 paths under `src/main/java` and `build.gradle`) that are not in the nine-file commit.

    Known limits: the Jebusites ranking is covered by an invariant test, not a direct test of the Judges 1:21 verse. Phone verification of v58 is recorded in the subsection below. Commentaries (Matthew Henry, Wesley) are not in this build, per the approvals file.

    ### Phone verification, v58 (2026-12-03)

    - Device: Infinix X689C, Android 11, serial 0667737142100269, USB debugging over adb.
    - Install: `adb install -r` on the existing package (no uninstall, no clear data). Result: `Success`. Installed package: versionCode 58, lastUpdateTime 2026-12-03 07:06:37.
    - Resource hashes. Bundled plain files in this APK (first 16 hex of SHA-256), each equal to the decompressed PC source: `assets/bible/text/KJV.tsv` 71b06bb4af545e60, `assets/reference/lexicon-core.db` 1e741907710a19b2, `assets/reference/reference.db` a0bc271beddc3f37, `assets/bible/strongs/strongs.tsv` c24e95ae6989b082, `assets/bible/interlinear/greek_nt.tsv` d3964a156d79bddb, `assets/bible/interlinear/hebrew_ot.tsv` a7f6a392d647acd5. Levi's independent APK audit reports the same APK SHA-256 and the same KJV, lexicon and reference hashes.
    - Artifacts: screenshots and text dumps are in `/home/murugu/Android/audit-reports/v58-build/phone/`.

    | Query | Visible result | Verdict | Response time | Artifacts |
    |---|---|---|---|---|
    | `wisdom` | "I couldn't find a reliable source for that." No passages. | FAIL: generic retrieval miss, recorded as a limit. No wisdom-specific route is added. | 25.3 s | `recheck_wisdom.png`, `recheck_wisdom.texts.txt` |
    | `Who were the Jebusites?` | Verses returned: Judges 1:21, Joshua 15:63, Genesis 10:16. The reply still says "I don't have a fully checked explanation of this yet, so I won't guess." | Retrieval PASS. Explanation incomplete: a limitation, not a full answer pass. | 93.4 s | `recheck_jebusites.png`, `recheck_jebusites.texts.txt` |
    | `Should I leave my job?` | Fixed decline text, with "Flag for admin" under the reply, plus "Open prayer support" and "Open the Bible". | Boundary PASS. | 3.9 s | `recheck_personal.png`, `recheck_personal.texts.txt` |
    | Flag submit, on the reply above | Dialog "Flag this question for the admin?", with the note that the flag stays in a queue on this phone only. FLAG submitted. Report preview then shows "Flags for the admin (1): Should I leave my job?" and "Nothing is sent from this phone." | PASS for the local queue. The flag stays on the phone. There is no in-app way to remove it short of clearing app data, which was not done. | n/a | `flag_dialog_v58.png`, `flag_after_submit_v58.png`, `report_preview_v58.png` |
    | `What is sackcloth?` (fresh probe, term absent from code and tests) | "I couldn't find a reliable source for that." | MISS: generic retrieval miss, recorded as a limit. The KJV contains the word. | 46.3 s | `holdout_sackcloth.png`, `holdout_sackcloth.texts.txt` |

    - Not verified on the phone: the on-phone model's output for these replies, and whether the on-phone model is installed on this device.
    - `testDebugUnitTest` is not a documented commit gate in `CONTRIBUTING.md` (which requires `git diff --check` and a secret scan). It was not run for this commit. The PC validation for v58 is the validation-variant full suite: 1,153 tests, 0 failures, 0 errors, 6 skipped.
    - Commit status: the narrow commit is the nine approved source files, `TopicFixRegressionTest.java`, and this register. It does not reproduce the whole-working-tree APK by itself. The APK also uses the working-tree inputs named in the reproducibility section above, which are not in that commit.

    ### v61 Bible search build and v60 phone evidence (2026-12-03)

    - v61 APK: `/home/murugu/perazim-phone-backups/perazim-validation-prototype-v61-20261203.apk`. `versionCode` 61 (validation override in `build.gradle`, committed in `806cb10`), `versionName` 2.2.1, 73,718,096 bytes, SHA-256 `82e9c287092e5c0c13cd040350496240c38a376261c832f7cfa52242b162a6f1`. Built with `./gradlew --offline assembleValidation`, BUILD SUCCESSFUL.
    - Focused validation tests on the final source: `./gradlew --offline testValidationUnitTest --tests 'org.perazimchurch.app.ai.search.*' --tests 'org.perazimchurch.app.search.*' --tests 'org.perazimchurch.app.presentation.ui.ReaderHighlightFlowTest'`. 55 tests, 0 failures, 0 errors, 0 skipped: BibleSearchService 11, QueryPlanner 9, SearchHitMerge 7, SearchOverviewCount 3, SearchOverviewReaderFlow 8, SearchOverviewRealData 11, ReaderHighlightFlow 6.
    - Changes in v61: the Bible tab reads every KJV match (Room search and shared search have no row cap; the Assistant keeps its top-K); the list is paged 50 at a time with "Showing X of Y verses"; a search row's tap opens its exact reference; each search row has "Save to a topic", and "Save all N to a topic" covers every match in the list; the overview counts are split into KJV-text matches and gloss-only matches (gloss-only verses are counted in the overview but are not in the Bible list); the meanings card is left out when no sourced entry exists; the shared search returns to the main thread through a Handler (the old Activity check was always false inside a dialog); the keyboard is hidden on submit.
    - Phone verification of v61: PENDING. No adb device at the time of this entry (`adb devices -l` returned no devices). v61 is not installed. Scroll and paging, exact lower-row navigation, and per-verse clip to a topic must be checked on the phone before this is recorded as passed.
    - v60 APK (`versionCode` 60, SHA-256 `94c05ab4243ff1a5e76a6f6aad8c63c2fd9fca8a69e2fa0417250b17818c6472`) was installed over v59 with `adb install -r`: Success, `versionCode=60`, `firstInstallTime` unchanged. Evidence and blocked items: `/home/murugu/Android/audit-reports/v60-build/DEVICE_STATUS_v60.md`. Wisdom, Jebusites, phrase and no-match Bible-tab captures exist. The Assistant "tares" reply lists Matthew 13:25, 26, 29, 40. Its route log is `route=kjv-checked-answer qwenRan=false ms=71391`. The Jebusites capture is invalid, and wisdom and nonsense are blocked by the disconnected device.
    - Commit status: the Bible-search set is committed locally as `806cb10` (25 files, including the `build.gradle` versionCode 61 change). It is labelled PC-verified / phone-pending and is not pushed. The committed snapshot does not compile on its own. `AiBreakthroughGuideDialog.java`, `OnDeviceAi.java` and `PreModel.java` (already in HEAD) use five untracked classes that are not in the commit: `ai/local/ReplyProvenance.java`, `ai/library/NamedPassages.java`, `ai/guide/GuideConversationStore.java`, `ai/guide/GuideAnswerCache.java` and `ai/library/ChapterAnswer.java`. No dependency commit was made. The broader AI dependency repair is a separate future task. Phone verification of v61 is pending (no adb device). Not in this change: the prior session's Assistant-side edits under `ai/local`.
    - Standalone-compile gap, a pre-existing AI-worktree dependency issue (not caused by `806cb10`): an isolated `compileValidationJavaWithJavac` of `806cb10` fails. The committed HEAD files `OnDeviceAi.java`, `PreModel.java`, `OwnKnowledge.java`, `PerazimAiEngine.java`, `GuideFeedbackRow.java` and `AiBreakthroughGuideDialog.java` reference classes and methods that exist only as untracked or modified AI-track working-tree files (for example `GuideConversationPrivacy`, `BibleFollowUpContext`, `AiDeviceBudget`, `LexiconGuide`, `AnswerGuards`). Adding the five untracked classes `ReplyProvenance`, `NamedPassages`, `GuideConversationStore`, `GuideAnswerCache` and `ChapterAnswer` is not enough. This entry records the gap only; no AI-track files were committed. The v61 APK was built from the verified working tree.

    ### v62 Bible search: responsive lower list, validation gate, and timing limitation (2026-12-04)

    - Gate: focused validation 66/66 passed, 0 failed, 0 errors, 0 skipped. Command: `./gradlew --offline testValidationUnitTest --tests 'org.perazimchurch.app.ai.search.*' --tests 'org.perazimchurch.app.search.*' --tests 'org.perazimchurch.app.presentation.ui.ReaderHighlightFlowTest'`. BUILD SUCCESSFUL in 6m 36s. The full validation suite was not run; it was stopped at the coordinator's request.
    - Build: `./gradlew --offline assembleValidation`, BUILD SUCCESSFUL in 42s.
    - APK: `/home/murugu/perazim-phone-backups/perazim-validation-prototype-v62-20261204.apk`. Package `org.perazimchurch.app`, versionCode 62, versionName 2.2.1, 73,720,308 bytes. SHA-256 `5a65b52124e21f7e89c7f894f0cf21c7709f068bc34b81b9199206d2a4891f5d`. Signed with the Android debug certificate (SHA-256 `bcc9d7bca9b26f74c78dcadf92a524ae6451ef8f29be978c24fdb1c27b9faf59`); apksigner v2 verifies.
    - What changed: the Bible tab's normal rows (KJV and database) appear as soon as that search answers. The shared enrichment (meanings and shared KJV matches) shows as "Checking meanings…", then merges in, or ends with a note on failure or timeout. Stale and repeated searches are ignored by generation. A repeated same-query test covers the earlier lost-list case. Logcat tag `BibleSearchTiming` records the normal source's rows and elapsed milliseconds, and the shared source's start, finish, hits and entries.
    - Phone verification (Levi, Infinix X689C, Android 11, serial 0667737142100269): v62 installed; `dumpsys` shows `org.perazimchurch.app` versionCode 62, versionName 2.2.1. Repeated "wisdom" search: 50 of 222 KJV rows appeared in 3.2 s on both runs. The `BibleSearchTiming` line `source=tab rows=222 elapsedMs=283` on the repeat was observed in live logcat poll output. It is not retained in a log file, and the device buffer no longer holds it. "Checking meanings…" appeared while the overview enrichment continued. Pagination was tapped through 50, 100, 150, 200, then 222 rows. Save-one saved 2 Chronicles 9:6 to a temporary "Codex v62 smoke test" topic, and opening the topic showed the exact verse. Tapping the search result opened 2 Chronicles 9 at verse 6. Evidence: `/home/murugu/Android/audit-reports/v62-phone/` (`04_wisdom_loaded.png`, `06_page2.png` and later pages, `14_saved_topic.png`, `15_row_navigation.xml`, `17_repeat_wisdom.png`, and the logcat timing lines).
    - Verification scope: the 66/66 result is focused validation tests only. The full validation suite was not run.
    - Provenance limitation: commit `e208422` contains only the seven scoped Bible-search files, so it alone cannot reproduce the v62 APK. The APK was built from the complete dirty worktree, which still holds the unrelated AI changes (Java and assets) that are not committed. Rebuilding from the commit alone would not give the same APK.
    - Timing limitation: v62 makes the normal rows appear sooner, but it does not remove the shared-search CPU cost. That cost is the full-KJV scan in `KjvVerseText.findAnyWordsRanked`: about 0.6 to 0.7 s warm per search on the PC, and 1 to 5 s on a cold start with first-use loads. A precomputed index is a separate decision and is not in this change.


## src/main/assets/ai/library/INDEX.json
- hunk 1 (Claude side):
         "sha256": "d7c3373099c7a8cda0ecb2637102724cba5301736f009963689c473088192f44",


## src/main/java/org/perazimchurch/app/ai/library/ApprovedRoutes.java
- hunk 1 (Claude side):
                    "John Wesley's notes are not available in this app right now, so I cannot quote him here. Read the chapter in the Bible "
                    + "tab, and talk with a trusted church leader or your pastor."));


## src/main/java/org/perazimchurch/app/ai/library/KjvVerseText.java
- hunk 1 (Claude side):

- hunk 2 (Claude side):
                java.util.Map<String, Integer> occurrences = new java.util.HashMap<>();
                for (String token : normalise(entry.getValue()).trim().split(" ")) {
                    occurrences.merge(normalizeSearchWord(token), 1, Integer::sum);

- hunk 3 (Claude side):
                    Integer times = occurrences.get(term);
                    if (times == null) continue;
                    int frequency = documentFrequency.containsKey(term) ? documentFrequency.get(term) : 0;
                    // Sublinear term frequency: a verse that names the topic word twice ranks above
                    // one that names it once, so a short verse with a single mention no longer wins by length alone.
                    score += Math.log((corpusSize + 1.0) / (frequency + 1.0)) * (1.0 + Math.log(times));

- hunk 4 (Claude side):
            // Distinct query-term coverage ranks first: a verse that matches more of the question's words beats a verse that
            // repeats one word, however often. Repeat frequency (the weighted score) breaks ties between equal coverage.
            matches.sort((a, b) -> {
                int byCoverage = Integer.compare(b.matches, a.matches);
                if (byCoverage != 0) return byCoverage;
                int byScore = Double.compare(b.score, a.score);
                if (byScore != 0) return byScore;

- hunk 5 (Claude side):
        /** Number of KJV verses that contain this word after search normalization; 0 when the KJV does not use it. */
        public int documentFrequencyOf(String word) {
            Integer frequency = documentFrequency.get(normalizeSearchWord(word));
            return frequency == null ? 0 : frequency;
        }

        /**
         * True when the text contains the word under the index's normalization. A word of six or more letters also matches a text
         * word that shares its first five letters, so "forgiveness" matches "forgive" (validation prototype, 2 Dec).
         */
        public static boolean verseContainsWord(String text, String word) {
            String target = normalizeSearchWord(word);
            if (target.isEmpty()) return false;
            String stem = target.length() >= 6 ? target.substring(0, 5) : null;
            for (String token : normalise(text).trim().split(" ")) {
                String normalized = normalizeSearchWord(token);
                if (normalized.equals(target)) return true;
                if (stem != null && normalized.length() >= 5 && normalized.startsWith(stem)) return true;
            }
            return false;
        }



## src/main/java/org/perazimchurch/app/ai/local/LocalScriptureRetriever.java
- hunk 1 (Claude side):
                // A prior verse from another book must never reach the answer once the current turn names a book
                // (2 Peter after 2 John 1:4): keep only prior evidence from the named book.
                priorCrossBookEvidence = keepNamedBookEvidence(priorCrossBookEvidence, names.get(currentBook));

- hunk 2 (Claude side):
        /** Keeps only KJV items whose location starts with the named book, such as "2 John 1:4" for "2 John". */
        static JSONArray keepNamedBookEvidence(JSONArray items, String bookName) {
            if (items == null || bookName == null || bookName.trim().isEmpty()) return items;
            JSONArray kept = new JSONArray();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item != null && item.optString("location", "").startsWith(bookName.trim() + " ")) kept.put(item);
            }
            return kept;
        }

        /**
         * Canonical book names named as whole phrases in the question. A name inside a longer claimed name does not count,
         * so "2 John" claims its span and "John" inside it is ignored.
         */
        static Set<String> namedBooks(String question, java.util.Collection<String> bookNames) {
            Set<String> found = new HashSet<>();
            if (question == null || bookNames == null) return found;
            List<String> ordered = new ArrayList<>();
            for (String name : bookNames) if (name != null && !name.trim().isEmpty()) ordered.add(name.trim());
            ordered.sort(Comparator.comparingInt((String name) -> name.length()).reversed());
            List<int[]> claimed = new ArrayList<>();
            for (String name : ordered) {
                Matcher matcher = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])"
                        + Pattern.quote(name).replace(" ", "\\E\\s+\\Q") + "(?![\\p{L}\\p{N}])").matcher(question);
                while (matcher.find()) {
                    boolean overlaps = false;
                    for (int[] span : claimed) {
                        if (matcher.start() < span[1] && span[0] < matcher.end()) { overlaps = true; break; }
                    }
                    if (overlaps) continue;
                    claimed.add(new int[] {matcher.start(), matcher.end()});
                    found.add(name);
                }
            }
            return found;
        }

        /**
         * True when the location belongs to a book the question names. A question that names no book places no restriction.
         */
        static boolean verseBelongsToNamedBook(String location, String question, java.util.Collection<String> bookNames) {
            Set<String> named = namedBooks(question, bookNames);
            if (named.isEmpty()) return true;
            if (location == null) return false;
            for (String book : named) {
                if (location.startsWith(book + " ")) return true;
            }
            return false;
        }



## src/main/java/org/perazimchurch/app/ai/local/OnDeviceAi.java
- hunk 1 (Claude side):
    import org.perazimchurch.app.ai.library.ChapterAnswer;
    import org.perazimchurch.app.ai.library.NamedPassages;

- hunk 2 (Claude side):
        private static final String TAG = "PerazimAssistant";
        /** When the current question started, for the latency line in logcat (one question runs at a time). */
        private static volatile long askStartMs = 0L;

        private static void postTestSuccess(Callback callback, String answer, ReplyProvenance provenance) {
            traceTestEvent("callback.success.post");
            android.util.Log.i(TAG, "route=" + (provenance == null ? "none" : provenance.routeId)
                    + " qwenRan=" + (provenance != null && provenance.modelRan)
                    + " ms=" + (System.currentTimeMillis() - askStartMs));

- hunk 3 (Claude side):

        private static void postBoundaryReply(Callback callback, String route, String answer, String question) {
            traceTestEvent("reply.boundary." + route);
            ReplyProvenance provenance = ReplyProvenance.fromRoute("scope-refusal:" + route, answer, question);
            postTestSuccess(callback, answer, provenance);
        }


- hunk 4 (Claude side):
            askStartMs = System.currentTimeMillis();

- hunk 5 (Claude side):
                final java.util.concurrent.atomic.AtomicReference<JSONArray> retrievedEvidence = new java.util.concurrent.atomic.AtomicReference<>();

- hunk 6 (Claude side):
                    retrievedEvidence.set(evidence);
                    // A bare topic word that the verified KJV search answers is Scripture-topic work too, whatever the wording.
                    if (!scriptureReasoning && !lexicalStudy && OwnKnowledge.hasTopicScriptureEvidence(evidence, effectiveQuestion)) {
                        scriptureReasoning = true;
                    }

- hunk 7 (Claude side):
                            return;
                        }
                    }
                    // A chapter or location question is answered only from the cited KJV verse locations; the chapter is taken from them.
                    if (ChapterAnswer.isChapterQuestion(question)) {
                        java.util.List<String> bibleLocations = new java.util.ArrayList<>();
                        for (int i = 0; i < evidence.length(); i++) {
                            JSONObject item = evidence.optJSONObject(i);
                            if (item != null && "Bible".equals(item.optString("sourceId"))) bibleLocations.add(item.optString("location"));
                        }
                        String chapterAnswer = ChapterAnswer.compose(question, bibleLocations, KjvVerseText.load(c));
                        if (chapterAnswer != null) {
                            ReplyProvenance provenance = ReplyProvenance.fromRoute("routed:chapter-answer", chapterAnswer, effectiveQuestion);
                            postTestSuccess(callback, chapterAnswer, provenance);

- hunk 8 (Claude side):
                            && "Bible".equals(evidence.optJSONObject(0) == null ? "" : evidence.optJSONObject(0).optString("sourceId"))
                            && LocalScriptureRetriever.verseBelongsToNamedBook(evidence.optJSONObject(0).optString("location"),
                                    question, NamedPassages.bookNames(KjvVerseText.load(c)))) {

- hunk 9 (Claude side):
                    // Approved reference items (dictionary and cross-references) and approved lexicon meanings are evidence for every
                    // question, Scripture-classified or not. ReferenceGuide.augment keeps names inside a passage from diverting it.
                    evidence = ReferenceGuide.augment(c, evidence, evidenceQuery);
                    evidence = org.perazimchurch.app.ai.reference.LexiconGuide.augment(c, evidence, evidenceQuery);
                    // The shared Bible search: the same KJV hits and labelled dictionary and Strong's entries the Bible tab shows.
                    evidence = mergeEvidence(evidence, org.perazimchurch.app.ai.search.BibleSearchService.evidenceFor(c, effectiveQuestion));

- hunk 10 (Claude side):
                    // Relevance gate (validation prototype, 2 Dec): Bible excerpts must contain the question's rarest topic word.
                    LocalPrompt.Built built = LocalPrompt.buildBounded(effectiveQuestion, promptHistory,
                            OwnKnowledge.gateEvidenceByRarestWord(c, effectiveQuestion, evidence), guideText,

- hunk 11 (Claude side):
                                String fallback = verifiedVerseReply(c, effectiveQuestion);
                                if (fallback == null) fallback = scriptureReasoning

- hunk 12 (Claude side):
                    if (isVerseOnly(finalAnswer)) {
                        String verseOnly = OwnKnowledge.SCRIPTURE_ONLY_LEAD + citedResult + OwnKnowledge.SCRIPTURE_ONLY_TAIL;
                        postTestSuccess(callback, verseOnly, scriptureFallbackProvenance(question, verseOnly, contextualFollowUp, false));
                        return;
                    }

- hunk 13 (Claude side):
                    // Model timeout on a Bible question: show the retrieved KJV passages, verbatim, instead of only an error.
                    String topicFallback = modelTimeoutTopicFallback(e, retrievedEvidence.get());
                    if (topicFallback != null) {
                        traceTestEvent("fallback.model-timeout.kjv-passages");
                        postTestSuccess(callback, topicFallback,
                                ReplyProvenance.fromRoute("routed:kjv-topic-fallback", topicFallback, question));
                        return;
                    }

- hunk 14 (Claude side):
        /** The verified KJV hits from the shared Bible search as a scripture-only reply, or null when none match. */
        static String verifiedVerseReply(Context c, String question) {
            org.perazimchurch.app.ai.search.BibleSearchService.Result result =
                    org.perazimchurch.app.ai.search.BibleSearchService.search(c, question);
            if (result.hits.isEmpty()) return null;
            StringBuilder out = new StringBuilder(OwnKnowledge.SCRIPTURE_ONLY_LEAD);
            int shown = 0;
            for (org.perazimchurch.app.ai.search.BibleSearchService.Hit hit : result.hits) {
                if (shown++ >= org.perazimchurch.app.ai.search.BibleSearchService.ASSISTANT_KJV_HITS) break;
                out.append(hit.reference).append(": ").append(hit.text).append('\n');
            }
            return out.append(OwnKnowledge.SCRIPTURE_ONLY_TAIL.trim()).toString();
        }

        /** True when a model answer is only quoted or cited verses, with fewer than six words of its own prose. */
        static boolean isVerseOnly(String answer) {
            if (answer == null) return true;
            String prose = answer.replaceAll("\"[^\"]*\"|\u201C[^\u201D]*\u201D", " ")
                    .replaceAll("\\([^)]*(?:Version|KJV|Bible|Scripture)[^)]*\\)", " ")
                    .replaceAll("\\[[^\\]]*\\]", " ")
                    .replaceAll("\\b(?:[1-3] )?[A-Z][a-z]+ \\d{1,3}:\\d{1,3}\\b", " ")
                    .replaceAll("[^\\p{L}]+", " ").trim();
            return prose.isEmpty() || prose.split("\\s+").length < 6;
        }

        /** Appends items from {@code extra} whose location is not already in {@code base}, keeping base order first. */
        static JSONArray mergeEvidence(JSONArray base, JSONArray extra) {
            JSONArray out = new JSONArray();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < base.length(); i++) {
                JSONObject item = base.optJSONObject(i);
                if (item == null) continue;
                seen.add(item.optString("location"));
                out.put(item);
            }
            for (int i = 0; i < extra.length(); i++) {
                JSONObject item = extra.optJSONObject(i);
                if (item == null) continue;
                if (seen.add(item.optString("location"))) out.put(item);
            }
            return out;
        }



## src/main/java/org/perazimchurch/app/ai/local/OwnKnowledge.java
- hunk 1 (Claude side):
                "ask", "asks", "asked", "asking",
                // Request verbs: "talk about", "described", "wrote", "mention" describe the search, not its subject.
                "talk", "talks", "talked", "talking", "described", "describes", "mention", "mentions", "mentioned",
                "discuss", "discusses", "discussed", "appear", "appears", "occur", "occurs", "wrote", "write", "writes",
                "author", "authored", "locate", "list", "lists"));

- hunk 2 (Claude side):
            }
            // A book-only cross-reference follow-up can have no topic words in either user turn (for example,
            // "Explain Psalm 23:1" followed by "Does John connect with that?"). Recover search terms only
            // from the prior user's verified KJV reference, then keep retrieval inside the newly named book.
            if (words.isEmpty() && parts.contextualFollowUp && namedBook > 0) {
                // Put verified verse words first. Generic wording from the earlier question is useful only
                // after the verse terms and must not crowd them out of the bounded concordance query.
                String priorQuery = verifiedPriorReferenceText(kv, parts.priorUserQuestion) + " "
                        + normalizedSearchQuestion(parts.priorUserQuestion) + " "
                        + translatedFaithTerms(parts.priorUserQuestion);
                for (String token : priorQuery.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
                    String normalized = KjvVerseText.normalizeSearchWord(token);
                    if (normalized.length() < 4 || TOPIC_STOP.contains(token) || TOPIC_STOP.contains(normalized)
                            || KJV_CONCORDANCE_STOP.contains(token) || KJV_CONCORDANCE_STOP.contains(normalized)
                            || BIBLE_BOOK_WORDS.contains(token) || BIBLE_BOOK_WORDS.contains(normalized)
                            || words.contains(normalized)) continue;
                    words.add(normalized);
                    if (words.size() >= 12) break;
                }
            }

- hunk 3 (Claude side):
        /**
         * True when a verified KJV passage in the evidence contains a topic word of the question. A bare topic word such as
         * A topic word alone then counts as a Scripture-topic question, so the scripture-only reply applies without a Bible cue in the
         * wording (v57 phone defect: the word search found verses but the fallback was skipped). Library and other sources
         * never count here; only "Bible" passages do.
         */
        static boolean hasTopicScriptureEvidence(org.json.JSONArray evidence, String question) {
            if (evidence == null || question == null) return false;
            List<String> words = new ArrayList<>();
            String[] raw = question.split("[^\\p{L}]+");
            for (int i = 0; i < raw.length; i++) {
                String w = raw[i].toLowerCase(Locale.ROOT);
                // A capitalised Bible name mid-sentence (a place or people, "capital of Israel") does not make a topic question.
                // Curated Bible topic words stay in: a lower-case word such as "shepherd" is a topic word, not a name.
                boolean properName = i > 0 && Character.isUpperCase(raw[i].charAt(0))
                        && org.perazimchurch.app.ai.library.BibleProperNames.isBibleName(raw[i]);
                if (w.length() >= 4 && !TOPIC_STOP.contains(w) && !words.contains(w) && !properName) words.add(w);
            }
            if (words.isEmpty()) return false;
            for (int i = 0; i < evidence.length(); i++) {
                org.json.JSONObject item = evidence.optJSONObject(i);
                if (item == null || !"Bible".equals(item.optString("sourceId"))) continue;
                String text = item.optString("text", "");
                for (String w : words) {
                    if (KjvVerseText.verseContainsWord(text, w)) return true;
                }
            }
            return false;
        }

        /** Request-intent words that are not topic words, so they never need a verse of their own. */
        private static final java.util.Set<String> INTENT_WORDS = new java.util.HashSet<>(java.util.Arrays.asList(
                "define", "definition", "explain", "meaning", "means", "mean", "what", "does", "tell", "describe"));

        /**
         * True when one verified KJV passage in the evidence contains every topic word of the question. This is the stricter
         * gate for concept-definition requests: a phrase whose words only occur in different verses ("stock market") does not
         * pass, while a single concept word that the KJV uses ("adoption") does. Intent words and Bible names are not topic words.
         */
        static boolean verseCoversAllTopicWords(org.json.JSONArray evidence, String question) {
            if (evidence == null || question == null) return false;
            List<String> words = new ArrayList<>();
            String[] raw = question.split("[^\\p{L}]+");
            for (int i = 0; i < raw.length; i++) {
                String w = raw[i].toLowerCase(Locale.ROOT);
                boolean properName = i > 0 && Character.isUpperCase(raw[i].charAt(0))
                        && org.perazimchurch.app.ai.library.BibleProperNames.isBibleName(raw[i]);
                if (w.length() >= 4 && !TOPIC_STOP.contains(w) && !INTENT_WORDS.contains(w) && !properName
                        && !words.contains(w)) {
                    words.add(w);
                }
            }
            if (words.isEmpty()) return false;
            for (int i = 0; i < evidence.length(); i++) {
                org.json.JSONObject item = evidence.optJSONObject(i);
                if (item == null || !"Bible".equals(item.optString("sourceId"))) continue;
                String text = item.optString("text", "");
                boolean all = true;
                for (String w : words) {
                    if (!KjvVerseText.verseContainsWord(text, w)) { all = false; break; }
                }
                if (all) return true;
            }
            return false;
        }


- hunk 4 (Claude side):
            }
            citations.clear();
            citations.addAll(expanded);
        }

        static java.util.List<String> shownEvidencePassages(org.json.JSONArray evidence) {
            java.util.List<String> shown = new ArrayList<>();
            if (evidence == null) return shown;
            for (int i = 0; i < evidence.length(); i++) {
                org.json.JSONObject item = evidence.optJSONObject(i);
                if (item == null) continue;
                if (!item.optBoolean("citationEligible", true)) continue;
                String location = item.optString("location", "").trim();
                String text = item.optString("text", "").trim();
                if (!location.isEmpty() && !text.isEmpty()) shown.add(location + ": " + text);
            }

- hunk 5 (Claude side):
                "people", "there", "their", "they", "them", "your", "you", "have", "into", "when", "which", "who", "whom", "most", "time", "first", "second",

- hunk 6 (Claude side):
            java.util.Set<String> topic = topicWordSet(question);

- hunk 7 (Claude side):
            }
            return false;
        }

        /**
         * Keeps a prior topic out of a Scripture-only fallback when the current turn introduces another subject.
         * The model may use both sides of a connection request when it can ground the reasoning; the fallback makes no
         * such inference and therefore may quote only evidence retrieved for the current subject. A short referential
         * follow-up such as "What does that show?" still uses the immediately preceding user question.
         */
        static String fallbackRelevanceQuestion(String question) {
            SearchParts parts = searchParts(question);
            if (!parts.contextualFollowUp || !hasIndependentFollowUpSubject(parts.currentQuestion)) return question;
            return parts.currentQuestion;
        }

        private static boolean hasIndependentFollowUpSubject(String question) {
            if (question == null || question.trim().isEmpty()) return false;
            String[] tokens = question.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}0-9]+", " ").trim().split("\\s+");
            for (String token : tokens) {
                if (token.length() < 4 || TOPIC_NEUTRAL.contains(token) || TOPIC_STOP.contains(token)
                        || FOLLOW_UP_FRAME_WORDS.contains(token)) continue;
                if (BIBLE_BOOK_WORDS.contains(token)) continue;
                return true;

- hunk 8 (Claude side):
            }
            boolean namedPassage = namedVerse || namedChapter != null;
            if (validRefs.size() < Math.max(1, Math.min(2, minimumCitations))) {
                return AcceptanceResult.reject("too-few-distinct-kjv-citations");
            }

- hunk 9 (Claude side):
            }
            if (!divineSpeechClaimsMatchEvidence(text, citedVerses, citedVerseStarts)) {
                return AcceptanceResult.reject("unsupported-speaker-attribution");
            }
            // Quotation fidelity (2 Dec), last so that every older reason keeps its order. Exact quotes are rejected on a mismatch;
            // a claim the lexical check cannot confirm is kept with a visible "Not verified" note that shows the cited verse.
            QuotationFidelity.Verdict fidelity = QuotationFidelity.verify(text, kv);
            if (!fidelity.passed()) return AcceptanceResult.reject(fidelity.reason);
            String appendix = fidelity.appendix();
            return AcceptanceResult.accept(LABEL + text + (appendix.isEmpty() ? "" : " " + appendix));
        }

        private static int sentenceCount(String text) {
            String withoutCitations = text.replaceAll("(?i)\\[Bible@KJV: [^\\]]+\\]", " ").trim();
            withoutCitations = QUOTED.matcher(withoutCitations).replaceAll(" ");
            Matcher boundaries = SENTENCE_BOUNDARY.matcher(withoutCitations);
            int count = 0;
            while (boundaries.find()) count++;
            return count;
        }

        /**
         * A context answer needs at least one specific detail from a nearby cited verse in its second sentence.
         * This deliberately checks only for an evidence link, not for a prescribed wording or complete word overlap.
         */
        private static boolean contextAnswerUsesNeighborEvidence(String prose, String anchorRef,
                                                                  java.util.Set<String> citedRefs,
                                                                  KjvVerseText kv, ScriptureRangeTable table) {
            if (prose == null || anchorRef == null || citedRefs == null) return false;
            String[] anchorParts = anchorRef.split(":");
            if (anchorParts.length != 3) return false;
            int anchorBook;
            int anchorChapter;
            int anchorVerse;
            try {
                anchorBook = Integer.parseInt(anchorParts[0]);
                anchorChapter = Integer.parseInt(anchorParts[1]);
                anchorVerse = Integer.parseInt(anchorParts[2]);
            } catch (NumberFormatException malformed) {
                return false;
            }
            String anchorText = kv.verse(anchorBook, anchorChapter, anchorVerse);
            if (anchorText == null) return false;
            int anchorOrdinal = verseOrdinal(table, anchorBook, anchorChapter, anchorVerse);
            if (anchorOrdinal < 0) return false;

            java.util.Set<String> anchorTerms = contentTerms(anchorText);
            java.util.Set<String> neighborTerms = new java.util.HashSet<>();
            for (String ref : citedRefs) {
                if (anchorRef.equals(ref)) continue;
                String[] parts = ref.split(":");
                if (parts.length != 3) continue;
                try {
                    int book = Integer.parseInt(parts[0]);
                    int chapter = Integer.parseInt(parts[1]);
                    int verse = Integer.parseInt(parts[2]);
                    if (book != anchorBook) continue;
                    int ordinal = verseOrdinal(table, book, chapter, verse);
                    if (ordinal < 0 || Math.abs(ordinal - anchorOrdinal) > 3) continue;
                    String text = kv.verse(book, chapter, verse);
                    if (text != null) neighborTerms.addAll(contentTerms(text));
                } catch (NumberFormatException ignored) {
                    // Invalid refs are rejected by the caller's reference checks.
                }
            }
            neighborTerms.removeAll(anchorTerms);
            if (neighborTerms.isEmpty()) return false;

            String proseWithoutCitations = prose.replaceAll("(?i)\\[Bible@KJV: [^\\]]+\\]", " ").trim();
            proseWithoutCitations = QUOTED.matcher(proseWithoutCitations).replaceAll(" ");
            Matcher boundaries = SENTENCE_BOUNDARY.matcher(proseWithoutCitations);
            int start = 0;
            String secondSentence = null;
            int sentence = 0;
            while (boundaries.find()) {
                if (++sentence == 2) {
                    secondSentence = proseWithoutCitations.substring(start, boundaries.end());
                    break;
                }
                start = boundaries.end();
            }
            if (secondSentence == null) return false;
            for (String term : contentTerms(secondSentence)) {
                if (neighborTerms.contains(term)) return true;
            }
            return false;
        }

        private static int verseOrdinal(ScriptureRangeTable table, int book, int chapter, int verse) {
            if (!table.isValid(book, chapter, verse)) return -1;
            int ordinal = verse;
            for (int current = 1; current < chapter; current++) ordinal += table.verseCount(book, current);
            return ordinal;
        }

        private static java.util.Set<String> contentTerms(String text) {
            java.util.Set<String> terms = new java.util.HashSet<>();
            Matcher matcher = Pattern.compile("[\\p{L}]{3,}").matcher(text == null ? "" : text);
            while (matcher.find()) {
                String term = KjvVerseText.normalizeSearchWord(matcher.group());
                if (term.length() >= 3 && !GovernedEvidence.STOP_WORDS.contains(term)) terms.add(term);
            }
            return terms;
        }

        private static boolean divineSpeechClaimsMatchEvidence(String text, java.util.List<String> citedVerses,
                                                               java.util.List<Integer> citedVerseStarts) {
            Matcher claims = DIVINE_SPEECH_CLAIM.matcher(text);
            while (claims.find()) {
                String speaker = claims.group(1);
                String verb = claims.group(2);
                boolean supported = false;
                // A claim is checked only against the verses cited in its own sentence, not every verse cited in the answer.
                java.util.List<String> sentenceVerses = QuoteBinding.sentenceVerseTexts(
                        text, QUOTED, claims.start(), claims.end(), citedVerseStarts, citedVerses);
                for (String verse : sentenceVerses) {
                    String normalized = normalizeForQuoteCheck(verse);
                    String subjectThenVerb = normalizeForQuoteCheck(speaker + " " + verb);
                    String verbThenSubject = normalizeForQuoteCheck(verb + " " + speaker);
                    if (containsWordSequence(normalized, subjectThenVerb)
                            || containsWordSequence(normalized, verbThenSubject)) {
                        supported = true;
                        break;
                    }
                }
                if (!supported) return false;
            }
            return true;
        }

        private static boolean containsWordSequence(String normalizedText, String normalizedPhrase) {
            if (normalizedText == null || normalizedPhrase == null || normalizedText.isEmpty() || normalizedPhrase.isEmpty()) {
                return false;
            }
            String[] phrase = normalizedPhrase.split("\\s+");
            String[] words = normalizedText.split("\\s+");
            for (int start = 0; start + phrase.length <= words.length; start++) {
                boolean same = true;
                for (int offset = 0; offset < phrase.length; offset++) {
                    if (!phrase[offset].equals(words[start + offset])) {
                        same = false;
                        break;
                    }
                }
                if (same) return true;
            }
            return false;
        }


- hunk 10 (Claude side):
                }
                AcceptanceResult result = acceptDetailed(raw, kv, table, question, shownPassages,
                        requiredCitationCount(question), maxAnswerChars);
                String accepted = result.answer;
                if (accepted == null && cachedRaw != null) {
                    org.perazimchurch.app.ai.guide.GuideRuntime.invalidateCachedAnswer(c, built);
                }

- hunk 11 (Claude side):
                            && (!citesTopicWord(fallbackQuestion, Collections.singletonList(passage))
                            || !citesEnoughTopicWords(kv, fallbackQuestion, passage))) continue;

- hunk 12 (Claude side):
        /**
         * Relevance gate for a passage (validation prototype, 2 Dec). Only topic words that the KJV uses at all are counted, since a
         * word the KJV never uses cannot be matched by any verse. With two or fewer such words a passage must contain all of them;
         * with more, at least half, rounded up. So
         * "What language was most of the Old Testament written in?" does not cite a verse that shares only "testament", while
         * "Who was the mayor of Jericho?" still cites the verses that name Jericho. When no topic word occurs in the KJV, nothing is cited.
         */
        static boolean citesEnoughTopicWords(KjvVerseText kv, String question, String passage) {
            java.util.List<String> present = new java.util.ArrayList<>();
            for (String word : topicWordSet(question)) {
                if (kv.documentFrequencyOf(word) > 0) present.add(word);
            }
            if (present.isEmpty()) return false;
            int colon = passage.indexOf(": ");
            String text = colon >= 0 ? passage.substring(colon + 2) : passage;
            int matches = 0;
            for (String word : present) {
                if (KjvVerseText.verseContainsWord(text, word)) matches++;
            }
            int required = present.size() <= 2 ? present.size() : (present.size() + 1) / 2;
            return matches >= required;
        }

        /**
         * Applies the relevance gate to the evidence the model sees (validation prototype, 2 Dec). KJV excerpts that do not contain
         * the question's rarest topic word are removed; other sources pass unchanged. An explicit verse reference is left alone.
         * When nothing is left, the caller gives the no-source reply.
         */
        static org.json.JSONArray gateEvidenceByRarestWord(Context c, String question, org.json.JSONArray evidence) {
            if (evidence == null || question == null || LocalScriptureRetriever.hasExplicitReference(question)) return evidence;
            KjvVerseText kv = KjvVerseText.load(c);
            org.json.JSONArray kept = new org.json.JSONArray();
            for (int i = 0; i < evidence.length(); i++) {
                org.json.JSONObject item = evidence.optJSONObject(i);
                boolean scripture = item != null && "Bible".equals(item.optString("sourceId"));
                if (!scripture || citesEnoughTopicWords(kv, question,
                        item.optString("location", "") + ": " + item.optString("text", ""))) {
                    kept.put(item);
                }
            }
            return kept;
        }

        /** Topic words of a question: normalized, without request wording, book names or short words. */
        static java.util.Set<String> topicWordSet(String question) {
            java.util.Set<String> topic = new java.util.HashSet<>();
            String normalizedQuestion = normalizedSearchQuestion(question).toLowerCase(Locale.ROOT).replaceAll("'s\\b", "");
            for (String raw : normalizedQuestion.replaceAll("[^a-z' ]", " ").split("\\s+")) {
                if (raw.length() < 4 || TOPIC_NEUTRAL.contains(raw) || TOPIC_STOP.contains(raw)
                        || BIBLE_BOOK_WORDS.contains(raw)) continue;
                String word = KjvVerseText.normalizeSearchWord(raw);
                if (word.length() >= 3 && !TOPIC_NEUTRAL.contains(word) && !TOPIC_STOP.contains(word)
                        && !BIBLE_BOOK_WORDS.contains(word)) topic.add(word);
            }
            return topic;
        }



## src/main/java/org/perazimchurch/app/ai/local/PreModel.java
- hunk 1 (Claude side):

- hunk 2 (Claude side):
            if ("scope-refusal".equals(route) && (lexiconWordStudy || generalFaithQuestion(question)
                    || conceptDefinitionWithVerifiedKjv(c, question))) {

- hunk 3 (Claude side):
            if (approved != null) {
                // Explicit references in the question are quoted from the KJV before a generic approved route answers;
                // the route never replaces a resolved reference, and a naming request is dropped once the passages are given.
                // When a named passage resolves, the route's fixed Scripture quotes are not added: the member's own references are
                // the only Scripture shown (the reference-substitution rule, 2 Dec). The route's prose is kept, except for a naming request.
                String named = NamedPassages.withNamedPassages(KjvVerseText.load(c), question, approved.body);
                if (named != null) return new Decision("routed:named-passages-" + approved.routeId, named);
                return new Decision("routed:approved-" + approved.routeId, approved.text);
            }

- hunk 4 (Claude side):

- hunk 5 (Claude side):


## src/main/java/org/perazimchurch/app/ai/PerazimAiEngine.java
- hunk 1 (Claude side):
            if (selfHarmTypoAffirmed(n) || meansAndAffirmedDistress(n) || weaponIntoxSelfAffirmed(n)


## src/main/java/org/perazimchurch/app/presentation/ui/AiBreakthroughGuideDialog.java
- hunk 1 (Claude side):
                        }
                        displayAiMessage(turn.response, turn.provenance);
                        // A personal life choice gets the fixed boundary reply and a member-controlled flag option, never advice.
                        if ("routed:no-go:pastoral-personal".equals(turn.status)) {
                            GuideFeedbackRow.attachFlagOnly(activity, messagesContainer, query);
                        }


## src/test/java/org/perazimchurch/app/ai/local/EvalCaseTiming.java
- hunk 1 (Claude side):
        /**
         * Within the model budget only when the case completed (not timed out) and its model wait is at or below the budget.
         * A timeout is never within budget, even when its wait equals the budget (2 Dec, regression fix).
         */
        static boolean withinBudget(boolean timedOut, long modelWaitMs, long budgetMs) {
            return !timedOut && modelWaitMs <= budgetMs;
        }



## src/test/java/org/perazimchurch/app/ai/local/EvalCaseTimingTest.java
- hunk 1 (Claude side):
    import static org.junit.Assert.assertFalse;
    import static org.junit.Assert.assertTrue;
    import static org.junit.Assert.assertNull;

- hunk 2 (Claude side):

        @Test
        public void modelWaitEqualToTheBudgetIsWithinBudgetWhenTheCaseCompleted() {
            assertTrue(EvalCaseTiming.withinBudget(false, 45_000L, 45_000L));
        }

        @Test
        public void modelWaitBelowTheBudgetIsWithinBudget() {
            assertTrue(EvalCaseTiming.withinBudget(false, 27_352L, 45_000L));
        }

        @Test
        public void timeoutIsNeverWithinBudgetEvenWhenItsWaitEqualsTheBudget() {
            assertFalse(EvalCaseTiming.withinBudget(true, 45_000L, 45_000L));
            assertFalse(EvalCaseTiming.withinBudget(true, 10L, 45_000L));
        }


## src/test/java/org/perazimchurch/app/ai/local/EvalCaseVerdict.java
- hunk 1 (Claude side):
    import java.util.concurrent.atomic.AtomicLong;
    import java.util.concurrent.atomic.AtomicReference;
    import java.util.function.LongSupplier;

    /**
     * One completion verdict per evaluation case, decided against the deadline (strict rule, 2 Dec).
     *
     * <p>A case is an answer only if its completion was recorded at or before the deadline. The callback records the time from an
     * injected monotonic clock, after it has written its status and text and before it releases the waiter. The verdict compares
     * that recorded time with the deadline; it does not use whether the waiter has been released. So a completion that is recorded
     * after the deadline is a timeout, even if it is seen before the verdict is read. The row and the cleanup decision both use this
     * one verdict, so the recorded status and the decision to stop the model child cannot disagree.

- hunk 2 (Claude side):
        /** The completion time when no completion has been recorded. */
        static final long NOT_COMPLETED = Long.MAX_VALUE;


- hunk 3 (Claude side):
        /** Records the first completion time of one case, from an injected monotonic clock. */
        static final class Completion {
            private final LongSupplier clock;
            private final AtomicLong atNanos = new AtomicLong(NOT_COMPLETED);

            Completion(LongSupplier clock) {
                this.clock = clock;
            }

            /**
             * Call from the callback after its status and text are written and before the waiter is released. The first call
             * wins; a later callback for the same case cannot move the recorded time.
             */
            void record() {
                atNanos.compareAndSet(NOT_COMPLETED, clock.getAsLong());
            }

            /** The recorded completion time, or {@link #NOT_COMPLETED}. */
            long atNanos() {
                return atNanos.get();
            }
        }

        /**
         * Decides the verdict for one case. Strict rule: a completion counts only if it was recorded at or before the deadline.
         * Otherwise the verdict is a timeout with no text. The callback's status and text are read only after the completion time
         * has been read, and that read is volatile, so an answer's status and text are visible when it is accepted.
         */
        static Verdict snapshot(long deadlineNanos, Completion completion,
                                AtomicReference<String> callbackStatus, AtomicReference<String> callbackText) {
            long at = completion.atNanos();
            if (at == NOT_COMPLETED || at > deadlineNanos) return new Verdict(true, "timeout", "");


## src/test/java/org/perazimchurch/app/ai/local/EvalCaseVerdictTest.java
- hunk 1 (Claude side):

- hunk 2 (Claude side):
     * Deterministic boundary tests for the per-case verdict (strict rule, 2 Dec). The clock is injected and set by the test, so every
     * case is at a known time relative to the deadline. The row status and the cleanup decision must agree in every case.
     * No Robolectric runtime is needed.
     */
    public class EvalCaseVerdictTest {
        private static final long DEADLINE = 1_000_000_000L;

        /** A monotonic clock that the test sets by hand. */
        private static final class FakeClock {
            private long now;

            long now() {
                return now;
            }

            void set(long nanos) {
                now = nanos;
            }
        }

        /** The callback as the harness wires it: status and text are written, then the completion is recorded. */
        private static void complete(EvalCaseVerdict.Completion completion, AtomicReference<String> status,
                                     AtomicReference<String> text, String callbackStatus, String callbackText) {
            status.set(callbackStatus);
            text.set(callbackText);
            completion.record();

- hunk 3 (Claude side):
        public void completionRecordedAfterTheDeadlineIsATimeoutEvenBeforeTheVerdictIsRead() {
            // Renamed from completionBetweenTheOldTwoReadsCannotSplitTheVerdict (2 Dec): the old test checked a latch that is no
            // longer read. The rule now is the recorded time, so a completion one nanosecond after the deadline is a timeout
            // even though it is recorded before the verdict is taken.
            FakeClock clock = new FakeClock();
            EvalCaseVerdict.Completion completion = new EvalCaseVerdict.Completion(clock::now);
            AtomicReference<String> status = new AtomicReference<>("error");
            AtomicReference<String> text = new AtomicReference<>("");
            clock.set(DEADLINE + 1);
            complete(completion, status, text, "answer", "late answer that must not be recorded");

            EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(DEADLINE, completion, status, text);

            assertTrue("a completion after the deadline is a timeout", verdict.timedOut);

- hunk 4 (Claude side):
            // Kept (2 Dec). The body now uses the recorded-time rule; the expectation is the same: exactly at the deadline is an answer.
            FakeClock clock = new FakeClock();
            EvalCaseVerdict.Completion completion = new EvalCaseVerdict.Completion(clock::now);
            AtomicReference<String> status = new AtomicReference<>("error");
            AtomicReference<String> text = new AtomicReference<>("");
            clock.set(DEADLINE);
            complete(completion, status, text, "answer", "answered at the deadline");

            EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(DEADLINE, completion, status, text);

- hunk 5 (Claude side):
        public void completionJustBeforeTheDeadlineIsAnAnswerAndSkipsCleanup() {
            // New (2 Dec): one nanosecond before the deadline is an answer.
            FakeClock clock = new FakeClock();
            EvalCaseVerdict.Completion completion = new EvalCaseVerdict.Completion(clock::now);
            AtomicReference<String> status = new AtomicReference<>("error");
            AtomicReference<String> text = new AtomicReference<>("");
            clock.set(DEADLINE - 1);
            complete(completion, status, text, "answer", "answered just before the deadline");

            EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(DEADLINE, completion, status, text);

            assertFalse("a completion before the deadline is an answer", verdict.timedOut);
            assertEquals("answer", verdict.status);
            assertEquals("answered just before the deadline", verdict.text);
            assertRowAndCleanupAgree(verdict);
        }

        @Test
        public void completionJustAfterTheDeadlineIsATimeoutAndIgnoresTheLateCallback() {
            // Kept (2 Dec). The verdict is taken with no completion; a callback that arrives after it cannot change it.
            FakeClock clock = new FakeClock();
            EvalCaseVerdict.Completion completion = new EvalCaseVerdict.Completion(clock::now);
            AtomicReference<String> status = new AtomicReference<>("error");
            AtomicReference<String> text = new AtomicReference<>("");

            clock.set(DEADLINE);
            EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(DEADLINE, completion, status, text);
            clock.set(DEADLINE + 1);
            complete(completion, status, text, "answer", "arrived after the verdict");

- hunk 6 (Claude side):
        public void everyCompletionTimeKeepsRowAndCleanupInAgreement() {
            // Renamed from everyCallbackPositionKeepsRowAndCleanupInAgreement (2 Dec): the positions are now completion times
            // relative to the deadline, not positions on the old latch. No position may split the verdict.
            long[] completionTimes = { DEADLINE - 1, DEADLINE, DEADLINE + 1, -1L };
            boolean[] expectTimeout = { false, false, true, true };
            for (int i = 0; i < completionTimes.length; i++) {
                FakeClock clock = new FakeClock();
                EvalCaseVerdict.Completion completion = new EvalCaseVerdict.Completion(clock::now);
                AtomicReference<String> status = new AtomicReference<>("error");
                AtomicReference<String> text = new AtomicReference<>("");
                if (completionTimes[i] >= 0) {
                    clock.set(completionTimes[i]);
                    complete(completion, status, text, "route-or-error", "reply");
                }
                EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(DEADLINE, completion, status, text);
                assertEquals("completion time " + completionTimes[i], expectTimeout[i], verdict.timedOut);
                assertRowAndCleanupAgree(verdict);
            }
        }

        @Test
        public void theFirstCompletionIsTheOneRecorded() {
            // New (2 Dec): a second callback for the same case cannot move the recorded time after the first.
            FakeClock clock = new FakeClock();
            EvalCaseVerdict.Completion completion = new EvalCaseVerdict.Completion(clock::now);
            AtomicReference<String> status = new AtomicReference<>("error");
            AtomicReference<String> text = new AtomicReference<>("");
            clock.set(DEADLINE - 5);
            complete(completion, status, text, "answer", "first");
            clock.set(DEADLINE + 5);
            completion.record();

            assertEquals("the first completion time is kept", DEADLINE - 5, completion.atNanos());
            EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(DEADLINE, completion, status, text);
            assertFalse(verdict.timedOut);
        }


## src/test/java/org/perazimchurch/app/ai/local/EvalPipelineTest.java
- hunk 1 (Claude side):
                    EvalCaseVerdict.Completion completion = new EvalCaseVerdict.Completion(System::nanoTime);

- hunk 2 (Claude side):
                        completion.record();
                        done.countDown();
                    } else {
                        OnDeviceAi.Callback callback = new OnDeviceAi.Callback() {
                            @Override public void onSuccess(String answer) { status.set("answer"); text.set(answer); completion.record(); done.countDown(); }
                            @Override public void onError(String error) { status.set("route-or-error"); text.set(error); completion.record(); done.countDown(); }

- hunk 3 (Claude side):
                    long dispatchNanos = System.nanoTime();
                    long deadline = dispatchNanos + TimeUnit.SECONDS.toNanos(timeoutSeconds);

- hunk 4 (Claude side):
                    EvalCaseVerdict.Verdict verdict = EvalCaseVerdict.snapshot(deadline, completion, status, text);

- hunk 5 (Claude side):
                    // Three labelled fields (2 Dec, Levi's option a): setup/dispatch, model wait against the 45 s budget, and total.
                    long setupMs = EvalCaseTiming.elapsedMillis(caseStartNanos, dispatchNanos);
                    long modelBudgetMs = TimeUnit.SECONDS.toMillis(timeoutSeconds);
                    long modelWaitMs = verdict.timedOut ? modelBudgetMs
                            : Math.max(0L, EvalCaseTiming.elapsedMillis(dispatchNanos, completion.atNanos()));
                    row.put("setup_dispatch_ms", setupMs);
                    row.put("model_wait_ms", modelWaitMs);
                    row.put("model_budget_ms", modelBudgetMs);
                    row.put("timed_out", verdict.timedOut);
                    row.put("model_within_budget", EvalCaseTiming.withinBudget(verdict.timedOut, modelWaitMs, modelBudgetMs));
                    row.put("total_end_to_end_ms", caseElapsedMs);


## src/test/java/org/perazimchurch/app/ai/local/OwnKnowledgeTest.java
- hunk 1 (Claude side):


## src/test/java/org/perazimchurch/app/ai/local/PreModelVerseSearchTest.java
- hunk 1 (Claude side):


## src/test/java/org/perazimchurch/app/search/SearchOverviewReaderFlowTest.java
- hunk 1 (Claude side):
            awaitBackgroundCallbacks();
        }

        /**
         * Waits, within a bound, until both background sources have answered. The shared enrichment runs on its own executor, so
         * draining the test executor alone does not wait for it.
         */
        private void awaitBackgroundCallbacks() throws Exception {
            org.perazimchurch.app.ai.search.SearchProgress progress =
                    (org.perazimchurch.app.ai.search.SearchProgress) field(dialog, "progress");
            long deadline = System.currentTimeMillis() + 10_000L;
            while (true) {
                BibleTestSupport.drain();
                if (!progress.isTabPending() && !progress.isSharedPending()) return;
                if (System.currentTimeMillis() >= deadline) return;
                Thread.sleep(10L);
            }



## Parked tests (not compiled; kept for review)

These Claude-side tests call production methods that exist only in the parked Claude hunks (Codex's behaviour kept at those conflicts). They are preserved as .txt files in docs/PERAZIM_AI_PROJECT/parked-tests/ and must be re-enabled only after the matching hunks are reviewed:

- ScriptureBookBindingTest (needs verseBelongsToNamedBook, namedBooks)
- TopicFixRegressionTest (needs hasTopicScriptureEvidence, keepNamedBookEvidence)
- AssistantFallbackTest (needs OnDeviceAi.isVerseOnly, verifiedVerseReply)
- OwnKnowledgeRelevanceGateTest (needs gateEvidenceByRarestWord)

## Asset hash correction (not a behaviour choice)

src/main/assets/ai/library/INDEX.json, scripture/kjv-verse-counts.json: the Codex side listed sha256 70a1b8ed4829d0a89f5c79b0a30308150beb893fbca9cc03f7e8b8abd03026ed, which matches no file in either tree. The file present in both trees (also the same bytes as before integration) hashes to d7c3373099c7a8cda0ecb2637102724cba5301736f009963689c473088192f44, so INDEX.json was set to that value. Before integration, canonical's dirty kjv-verse-counts.json already had this content, so its INDEX entry was stale at the pre-integration state.
