# Perazim Android synchronization reference

Checkpoint UTC: 2026-12-08 11:15:40Z
Scope: published source references and the integration review. Host checkout locations, local dirty state, logs, release artifact identity, service details, and device identity remain in the local operational handoff.

## Canonical repository and source refs

Canonical repository: https://github.com/lmurugu/perazim-android

| Surface | Published identity | State |
| --- | --- | --- |
| GitHub default | `main` at `51a79527ab02756115fb6851da3ad4b8266f4180` | Verified by the GitHub connector. |
| Claude Code source | `claude/project-thread-1xz6lx` at `3e5f6b9ae8004c8b6a73e6dd9b1ce96d0fb8cab5` | Published ref verified; local checkout alignment stays in the private checkpoint. |
| Codex and Fedora integration source | `codex/community-integration` at `142fa767411e58d4faae49a70569a94af6fbf7a9` | Published ref verified. PR #91 remains open and draft. |
| Android validation source | `fix/privacy-signin-cloudflare-78` at `05d7c8ddee9166983a378db210e28b0f32e77100` | Published source ref verified. Its latest commit updates documentation; it is not an installed-artifact or release-parity claim. |
| Android phone | Device and artifact identity omitted | Not verified in this checkpoint; no phone-to-release parity claim. |

PR #91: https://github.com/lmurugu/perazim-android/pull/91. Its head is `codex/community-integration` at `142fa767411e58d4faae49a70569a94af6fbf7a9`; its base is `codex/assistant-dictation` at `2eb2c4058510f8c73965924f5c0137302a72cb93`. It remains pending normal review and merge.

## Test receipt and open work

The PR records that validation version 36 was built and installed, with the Community heading and actions visible. Its targeted test run was interrupted. Group permissions, Discover, prayer audiences, and full Bible Search acceptance remain open.

## Next action

Review PR #91 against those open acceptance items and verify the authorized device flow in the local operational lane. Compare published refs at the next synchronization checkpoint. Keep this handoff and PR #91 in draft until their normal review and evidence are complete. This synchronization reference does not authorize a merge, release, or production change.
