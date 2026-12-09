# Perazim Android synchronization reference

Checkpoint UTC: 2026-12-09 05:44:45Z
Canonical repository: https://github.com/lmurugu/perazim-android

This sanitized source and readiness handoff does not authorize a merge, production change, signup opening, phone-data change, or release.

## Published source refs

| Surface | Published identity | Current evidence |
| --- | --- | --- |
| GitHub default | `main` at `51a79527ab02756115fb6851da3ad4b8266f4180` | Live ref checked through GitHub. |
| Claude Code | `claude/project-thread-1xz6lx` at `3e5f6b9ae8004c8b6a73e6dd9b1ce96d0fb8cab5` | Live ref checked. Its local checkout is behind; details remain in the private handoff. |
| Codex and Fedora integration | `codex/community-integration` at `142fa767411e58d4faae49a70569a94af6fbf7a9` | Live ref checked. Clean Fedora baseline matches; active Codex checkout contains uncommitted work. |
| API runtime source | `fix/privacy-sign-in-20261207` at `db31667e6d55e1643da7cc8139b9d20f39dcb26a` | Live source ref checked; deployment was not independently verified from the owning Cloudflare account. |
| Android validation source | `fix/privacy-signin-cloudflare-78` at `05d7c8ddee9166983a378db210e28b0f32e77100` | Live source ref checked. This does not prove the installed APK or device state. |

PR #91 remains open and draft: https://github.com/lmurugu/perazim-android/pull/91. Its head is `codex/community-integration` at `142fa767411e58d4faae49a70569a94af6fbf7a9`; base is `codex/assistant-dictation` at `2eb2c4058510f8c73965924f5c0137302a72cb93`. It is not merged to `main`.

This synchronization note is carried by open draft PR #112: https://github.com/lmurugu/perazim-android/pull/112.

## Integration test receipt and open work

PR #91 records validation version 36 built and installed, with the Community heading and actions visible. Its targeted test run was interrupted. Group permissions, Discover, prayer audiences, and full Bible Search acceptance remain open. The separate Release Readiness candidate's full suite is still reported red on stale authentication expectations; targeted synthetic checks do not clear that result.

## Service and release status

The current Cloudflare connector exposes an account with zero Worker scripts and this CUA session has no browser surface, so production configuration was not independently verified. A coordinator report says public and Fedora loopback health returned HTTP 200 and the current privacy notice endpoint returned HTTP 503. Those response pairs do not uniquely correlate a public request to an origin log.

The active privacy notice, owner approval, invite enforcement, migration and recovery readiness, and exact-device authenticated app flow remain unverified. Coordinator ADB evidence reports no attached Android device. Keep signup closed; this handoff does not authorize release.

## Artifact cleanup review

A read-only inventory found 24 Perazim APK outputs across the app build, worktrees, release folder, and game-redesign folder; Android SDK images were excluded. One pair of debug APKs is byte-identical. No local Gradle build process or open APK handle was found, but external worktree, agent, deployment, release dependencies, and rebuildability are not proven. All outputs remain preserved; no cleanup occurred and 0 bytes were reclaimed. The release/pilot artifact, v78 validation artifact, and unique outputs remain untouched. Exact private paths and hashes stay in the local operational handoff.

## Next actions

1. Preserve dirty or divergent checkouts and compare exact live refs at the next checkpoint.
2. Resume phone checks after the authorized Android device is physically connected and listed by ADB; use package/build metadata first.
3. Resume live API or migration work only after a qualified owner approves and publishes the exact notice and provides explicit reversible rollout scope. Obtain access to the Cloudflare account that owns the Worker if its configuration needs review or change.
4. Keep invite, migration, recovery, and user-flow gates with Release Readiness.
5. Keep this PR in draft until normal review and evidence are complete.
