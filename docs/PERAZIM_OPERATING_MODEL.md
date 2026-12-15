# Perazim: one path from change to verified build

## Operating decision

Use `lmurugu/perazim-android` as the source of record. Keep **one Android codebase**, with Main and offline Guest as two explicitly verified outputs. Use GitHub pull requests to reconcile code, Fedora for connected-device checks, and the Claude project coordinator to arrange Claude's reviews. Codex and Claude may use isolated worktrees, but neither publishes from an agent's worktree. A worktree is disposable only after its work is accounted for.

Build both editions from the same identified source revision when ready. Keeping this one codebase does **not** mean the installed packages can safely replace one another. Preserve their existing package IDs, signing identities and data during consolidation. A temporary Main chat-test variant must have a unique package ID, a clear test label, and only the isolated test backend; it installs beside the real app on either device.

## What the audit found on December 15, 2026

| Evidence | Finding | Decision |
| --- | --- | --- |
| GitHub `main` | Before consolidation, `98c3a88` declared version code 5 / 2.2.3. The active local candidate declares 89 / 2.2.11. These are not interchangeable sources. | Keep the verified build 89 candidate and current installations intact; reconcile from its actual changes rather than rebuilding the installed apps blindly from `main`. |
| Installed Main / Guest | Both displayed 89 / 2.2.11, but the update on the tablet and the earlier Main on the Infinix are different artifacts. | The earlier Main comes from the Fedora recovery candidate, and the updated Guest was built from its separate reviewed source snapshot. Neither is a GitHub release commit. Use the edition, source record, APK SHA-256, signer fingerprint, and device result, not the build number alone. See [device QA](https://github.com/lmurugu/perazim-android/pull/119). |
| GitHub and Fedora | 131 remote branches before cleanup, multiple Git worktrees plus standalone checkouts; several old worktrees have changes not committed. | Do not bulk delete or force-remove. Inventory, classify, review, and retire one verified duplicate at a time. |
| CI and protection | GitHub reports protection for `main`; the branch-rule response showed deletion and forced-update restrictions. The Android and Backend workflows are present. | Audit the effective PR/required-check settings before changing them. Do not assume protection already requires approvals, and do not bypass it. |
| Online services | App and Worker configurations exist. A synthetic backend chat round-trip was proven. Neither that nor a health check establishes physical-device push, login, reconnect or logs. | Keep current services unchanged while tracing actual Main → Cloudflare → backend and backend → Firebase → phone separately. |

## Merge, recover, retain, retire

| Change | Disposition now |
| --- | --- |
| [#120: two-way chat test](https://github.com/lmurugu/perazim-android/pull/120) | Merged as `64e3197e` after all eleven GitHub checks passed. One test file only; no runtime, signing, deployment or app update. |
| [#119: build 89 device evidence](https://github.com/lmurugu/perazim-android/pull/119) | Keep as review evidence. The reported signing distinction is documented. Do not treat the review as design acceptance without exact light and dark screenshots. |
| [#116: Community tab](https://github.com/lmurugu/perazim-android/pull/116) | Recover the useful scoped UI changes into an integration branch after comparing to the active 89 source. Green CI does not prove parity on the phone. No blanket merge. |
| [#113: invite/privacy](https://github.com/lmurugu/perazim-android/pull/113) | Reconcile separately against current server and privacy policy; it is stacked on a different base and lacks checks on that target. Closed registration stays unchanged. |
| [#76: AI guide](https://github.com/lmurugu/perazim-android/pull/76) | Preserve as separate work; not part of the current Main/Guest stabilization. |
| [#31](https://github.com/lmurugu/perazim-android/pull/31) and [#35](https://github.com/lmurugu/perazim-android/pull/35) | Preserve history. Both conflict and have failed checks. Reuse specific missing changes only after comparing against current source; do not merge wholesale. |

1. Before starting, fetch `main` and record its full SHA, the active candidate's lineage, and any local patch hashes. Never reset, rebase or overwrite a working tree with unknown changes.
2. Run the read-only `python3 scripts/reconcile_inventory.py` in the **registered Git repository**. Repeat in standalone clones where relevant. The script does not see source copies outside Git at all; inventory their paths and fingerprint their inputs separately. It labels changes, ignored files and commits not contained in the fetched base separately. A clean row is a candidate for human review, not permission to delete.
3. Save unique approved changes to narrowly scoped recovery branches and PRs, leaving unrelated local edits alone. Inspect patches for member data, keys, private assets and unlicensed material before pushing. Do not stage an entire checkout.
4. Retire a checkout only when its Git history and local modifications are recoverable, ignored files are classified, no agent or process uses it, and the ledger records the replacement and recovery reference. Prefer regular `git worktree remove`, never force. Do not close or delete PRs or branches just because they are old.
5. Require separate review of small changes. Plan effective protection for PR reviews, required CI and owner-controlled release authorization. Keep existing integrity protections for policy files. Update the [change protocol](APP_CHANGE_PROTOCOL.md) and [change log](APP_CHANGELOG.md) rather than copying different instructions into each agent chat.

## Keep the roles of the services separate

| Component | Role and next proof |
| --- | --- |
| GitHub | Reviewed source, CI, change register and exact release record. CI tests/builds on a clean checkout. A green check is not permission to release. |
| Fedora | Local integration and hardware verification, plus the currently authorized backend role. One active build at a time; agent reviewers use separate worktrees. Keep enough disk and memory before building; do not make Claude and Codex rebuild the same thing. |
| Cloudflare | Network entry for Main, not the database or the source of record. Document the actual Worker/Tunnel route and backend identity; validate staging independently before touching pilot routes. |
| Backend / PostgreSQL | Authoritative member identity, permissions, chat and sync. Use a disposable test database or isolated staging with synthetic members. Verify send → receipt → reply → reconnect with one eventual delivery and no duplicates. Keep backups and test restore before moving live data. |
| Firebase | Push transport for Main, not chat storage or access control. Use separate Firebase projects for test and pilot when wiring push. Verify foreground, background and lock-screen behavior with test-only tokens, and keep notification content private by default. |
| Guest | Offline reading, approved content and local reminders. Require no Internet permission and no online account, chat, push, diagnostics or member data. Test denial as well as expected features. |

References: [Android build variants](https://developer.android.com/build/build-variants), [GitHub branch protection](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/about-protected-branches), [Cloudflare Worker environments](https://developers.cloudflare.com/workers/wrangler/environments/), [Firebase development environments](https://firebase.google.com/docs/projects/dev-workflows/overview-environments).

## Build 89 recovery order

1. Lock the artifact-to-source evidence for installed Main, the earlier Guest, and the updated Guest. Use the [signing and device ledger](https://github.com/lmurugu/perazim-android/pull/119); a matching version string is not provenance.
2. Recover the build wiring from the known candidate, preserving package IDs, signing, Offline Guest restrictions and existing data migrations. Patch in this order: shell/theme, Home and Bible reader, Daily Listen and local audio, Giving/Profile, Guest member gate, World Within onboarding, then games. Each change carries focused tests. Do not import a whole checkout.
3. Capture exact build screenshots in both modes. Prior Guest images exist, but they cannot sign off the updated APK if the exact fingerprint is unclear or the debug touch overlay is visible. Keep the approved Members Only bottom sheet in brand colors without the glow.
4. Build both editions from one reviewed GitHub commit and verify manifests, signer identity, storage migration, and behavior on real devices before any release.

A scoped comparison of Java, Gradle inputs, manifests and XML against GitHub main at `64e3197e` found 766 matching files, 78 changed files, 100 only in the updated candidate, and 15 only on main. The integration branch at `142fa767` is closer (784 matches, 62 changed and 98 only in the candidate) but is still not the build 89 source. These counts exclude binary assets and data; they do not establish a complete portable build.

## Release gate

Move work through **source → build → install → device validation → owner-authorized distribution**. Keep the existing build number while fixing the current candidate. Record, for each edition: source SHA, approved change IDs, APK hash, signing certificate fingerprint, package ID and version; device and Android version; dark and light screenshots; pass/fail for affected features; and rollback target. Test Main on the intended phone and in an isolated second test install for messaging. Test Guest on the tablet and at phone width, including offline operation. Preserve working data; do not claim release, deploy, increment the version, or replace the download based on a compile, a screenshot alone, or a different APK. Record the owner’s release approval and date beside the exact candidate; a PR being open or green does not supply that approval.

### Automatic handoff

- The `Perazim change record` PR check enforces a [change record](changes/README.md) for affected editions. Required-branch enforcement is separate: enable it only after the check exists on main, verify the effective rules, and preserve existing requirements.
- A GitHub merge refreshes Fedora's dedicated bare source cache and verifies the fetched SHA against GitHub. The daily register check is the fallback if Fedora is offline. This is fetch-only and cannot overwrite any Claude or Codex workspace. Start a new task from the verified canonical main SHA, or explicitly pin a reviewed recovery revision until build 89 is reconciled.
- After the edition build safeguards are available, require a paired receipt from one source revision and the same declared candidate version: two identified APKs, independent signers, Guest offline manifest, and device results. Build/test evidence and distribution remain separate.
