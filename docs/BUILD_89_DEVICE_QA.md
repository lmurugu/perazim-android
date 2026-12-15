# Perazim build 89 physical-device QA

December 15, 2026. This is a verification record and handoff, not a release notice. Keep build 89 / 2.2.11 frozen during correction and review.

| Item | Evidence | Status |
|---|---|---|
| Main on Infinix | Fedora identified the separate Infinix HOT 10T Android 11 Wi-Fi target. Its currently installed Perazim is version 89 / 2.2.11. | Existing build; no new feature result. |
| Guest on tablet | Fedora still sees the separate Android tablet over Wi-Fi. Previous Guest 89 is the visual and functional baseline, not proof for the updated binary. | Wait for an exclusive tablet window from the other operator. |
| Updated Guest 89 | Exact private test APK SHA-256 `b067bb7c8f3c830475c592b952c7bb6f45dc9f278c2f2067dc40e7b53133168f`; passed offline package inspection. | Simulator signer only. The tablet package below uses the same validated unsigned payload, signed with the existing Guest pilot certificate. The distinct signatures change the APK hash, not the 763 non-signature package files. Do not install the simulator-signed APK over Guest. |
| Shared audio controls | Source changes add plain playback controls, five-second seeking in both directions, and 1.1×, 1.2× and 1.3× choices. Seven isolated episode tests passed. | Updated Android playback, sound, and screenshots pending. |
| Local reminders | Source rejects an obsolete scheduled reminder when its saved minute no longer matches the current preference. Four isolated reminder tests passed. | Updated Android delivery, resume route, and completed-task suppression pending. |
| Independent review | Claude was asked to coordinate exclusive tablet time and review non-destructive installation and isolated chat verification. | Both read-only reviews returned through the Perazim coordinator on Fedora, using separate clean worktrees. PR #120 passed its scoped backend review; PR #119 design review is blocked pending exact device screenshots in both themes. |

## Acceptance

- For a physical update, verify package, signer, intended edition, exact artifact hash, and target identity before any install. Preserve existing data. Never uninstall an app or clear its data to work around a signing mismatch.
- On both editions, record exact APK and hardware, visible dark/light states and dialogs, and expected versus observed behavior. Test the accepted design without using a build number alone as evidence.
- Guest remains deliberately offline; Community and member messaging must stay unavailable. Verify the access restriction. For two-way messaging, use an isolated Main test instance on each device and two synthetic member accounts on an isolated test server. Verify send, receive, reply, offline queue, reconnection, and no duplicate messages. Never use live congregation data as test material.
- For each significant approved change, update this record or the [change log](APP_CHANGELOG.md) beside the implementation and sync the review branch to GitHub. Clearly label source-only, artifact-only, installed, device-verified, and released evidence. Keep unpublished builds and test signers out of GitHub.

## Physical device and backend results, December 15

- Claude acknowledged exclusive tablet access. The existing Guest install was updated in place over Wi-Fi with the matching pilot certificate. All 763 non-signature package entries matched the inspected unsigned artifact. The installed APK matched SHA-256 `f78c8ac3b5dfea478a3f8a799972fceface62f711edfa2ddcc812b6cc57c7e86`; package UID, original installation timestamp, and version 89 / 2.2.11 were unchanged. Android launched MainActivity successfully. This verifies installation and activity launch, not the controls, visual parity, or a release.
- Main was checked on the Infinix, not upgraded. Its existing on-device build matched SHA-256 `af6517c0020d9d9ee32aa8b34ccf53aad50818f84cd17df17a5c9f808135471c`.
- The existing Community backend suite passed all 11 API integration tests in a fresh, disposable PostgreSQL instance on Fedora using synthetic accounts only. This covered private-message send, retrieval, read acknowledgements, retry idempotency and outsider isolation. Neither phone participated in this API suite. Two-device delivery, reply, reconnect, push and logs remain unverified.

- The reverse-reply assertion also passed on the isolated backend: both synthetic members sent, received, and acknowledged a private message. The test source is in [draft PR #120](https://github.com/lmurugu/perazim-android/pull/120). Physical chat and offline reconnection are still pending.

## Source provenance and Wi-Fi staging preflight

- The coordinator's P0 review traced installed Main 89 and the earlier Guest 89 to the original Fedora recovery candidate, while the updated Guest used the subsequent visual-QA source exported with only Guest build inputs. These are local source snapshots, not published GitHub build commits. The current source also changes audio, reminders, shell and other components that are not present in the older Main on the Infinix.
- The Android SDK APK verifier confirmed v2 and v3 for the earlier Guest and both updated signed copies. The older Guest and tablet candidate use the same certificate; the simulator uses a distinct test certificate. All 763 non-signature files in the unsigned, simulator-signed and tablet-signed APKs have identical content hashes. The earlier Main signer is retained as prior measured evidence, not a fresh signer measurement in this step.
- A temporary Wi-Fi debugging link successfully carried a loopback challenge/response between Fedora and each physical device. Both mappings were removed and the server stopped. No app was launched or installed, no cable was needed, and no pilot server or live account participated. This proves transport readiness, not chat through the Android app.
- The first source recovery PR, [#122](https://github.com/lmurugu/perazim-android/pull/122), contains exact pure Java audio/reminder logic and direct tests (11 passed). It does not wire these features into the older GitHub app.
