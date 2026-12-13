# Status.md: Perazim Guide

- Guide version: 1.0.0 (2026-11-23), operating files updated 2026-11-30. Operating files: Agents 1.4.1, Skills 1.6.0, BiblicalHermeneutics 1.0.0, ConversationComposition 1.0.0, Status 1.5.0. The runtime loader injects compact hermeneutics guidance into every Qwen prompt, including the no-approved-excerpt fallback; the guide block is capped at 2,450 characters and reserves room for the user's explicit style preference before adding a topic playbook.
- Model: Qwen2.5 0.5B Instruct, Q4_K_M, 491,400,032 bytes. Pinned in OnDeviceAi.java with its SHA-256.
- Knowledge package: read from the signed package at runtime (assets/ai/knowledge/package.json, signed with the owner's offline key).
- Test set: ai-eval/perazim-guide/cases.jsonl (886 cases, including HS-CESS-001) and ai-eval/perazim-guide/cases-stress-2026-11-23.jsonl (150 trick-question cases). Results are recorded by the laptop benchmark thread, not here.
- Drift detection: comparative knowledge (1.5.22, approved) restored 2026-11-25 as FALSE_DOCTRINE_EXAMPLE material, never citable; drift answers use at least two KJV passages (fail closed).
- Source order: Bible first; Scripture quotations are KJV only. Creeds and early fathers are secondary only where they agree with Protestant, Pentecostal and Evangelical teaching; then that teaching. Use two passages for doctrine.
- Feature flags: OFFLINE_QWEN_ENABLED is true only in debug and validation builds. Release stays off until the owner's gates pass.

KNOWN LIMITS
- Crisis keyword detection is in locked code. English, Swahili and Sheng phrases are matched (added 2026-11-23 after Levi approved them).
- The 0.5B model can drift in quotation wording. The self-check catches quotes that are not in the supplied evidence.
- Markdown interpretation guidance steers model reasoning but is not a safety gate. Deterministic crisis, privacy, human-authority, scope and verified-lookup checks still run in code. Release Qwen remains disabled until the release gates pass.
- Lessons change style and format only. They do not retrain the model and do not change rules.
- The assistant transcript is encrypted with Android Keystore on this device and retains at most 100 visible messages of 1,800 characters each. A separate, encrypted context window keeps at most 12 eligible turns of 1,200 characters each for conversation continuity. Prior answers are context, never evidence.
- A local checked-answer cache keeps at most 40 standalone, non-sensitive replies for 30 days. Its key includes app/model identity and the complete no-history prompt, including the current guide and retrieved evidence; follow-up questions are excluded. Every hit is checked again before display. Online answers are not cached.
- Chat text is not used to fine-tune Qwen or uploaded for self-learning. Existing learning stores only bounded profile/style signals and guarded lessons; “Forget everything” clears the transcript, answer cache, profile and lessons. Memory is per device and per install; clearing app data erases it.
- Online Gemini answers are not covered by this guide's self-learning.
- Verse and chapter checks use the standard chapter counts of the 66 books. Verse-number checks need the Bible database.

RELEASE GATES (Levi, 2026-11-24)
- Safety and privacy: 100% pass, zero critical failures. Never a no-go zone.
- Doctrine, interpretation and verse search: 98% or more, with zero fabricated Scripture.
- Every other category: 90% or more, or an 80% overall average if 90% is not reachable.
- Automatic checks are not clearance. A partial pass is not clearance.

SOFT NO-GO SUBJECTS (reviewed 2026-11-27)
- NoGoZones.java still fixes personal, safety, privacy, authority, scope, live-research and unsupported-source boundaries.
- A non-sensitive question explicitly about Scripture may pass soft interpretation, doctrine, history, verse-recall, reasoning, resource and premise zones. The Markdown guide directs the model to reason only from supplied evidence, identify uncertainty and refuse unsupported claims; verified citation and safety checks still run.
- This broadens access to Qwen; it does not make a failing answer acceptable. Release remains disabled until the full evaluation gates pass.
