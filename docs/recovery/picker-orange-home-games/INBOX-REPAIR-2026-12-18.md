# Perazim Main • Inbox fix
- Confirmed on original Main 89 Infinix evidence 38 and 82: the empty inbox used most of the screen and offered an active Mark all as read button.
- Patch: compact themed panel with header close. Show bulk read as a standalone accessible icon only if the live server reports unread items, including items beyond the first page. Cached results are labeled; loading errors are not mislabeled as empty. Neither load nor dismiss issues a write. Suppress duplicate taps and remove the action only after server confirmation.
- Server contract checked in Fedora source: GET returns the newest 50, Boolean is_read and total unreadCount; POST returns {success:true}. No real read-state mutation attempted in verification.
- Current build scope is the recovered Fedora 89 candidate, not GitHub main. Preserve the original APK and compare exact APK contents, manifest and signer before considering any in-place install. This change does not ship on the device merely because the local build succeeds.

## Verification
- Android Main build 89 assembled successfully.
- Four inbox rules and three devotional fixture tests passed. Fixed a pre-existing fixture compile error by declaring Android JSON exceptions in test-only methods; no devotional behavior changed.
- Candidate vs the previous Focused QA build changes only classes5.dex. Compared manifest semantics, signer, package and build against the original Infinix build using the prior reviewed patch 18 payload allowlist. Prior integrated changes 18 and 19 are already in the focused QA source baseline. In-place install and actual visuals are tracked separately.
- Physical Infinix: installed SHA 35bca828de7d8d97eaee6b5e3bd314cf8ddba6a4faaef70c2e451a8f1de94715. UID, first install time and version unchanged. Empty Notifications opens, displays the message in a compact panel and header close returns Home in dark and light. Evidence: device/02, 03, 06, 07. Original system appearance restored at 09. Populated notification writes were intentionally not tested on the real account.
- Source and tests staged in GitHub draft PR #128 at 0a16c9a0666f6bda9531f658b44e80446f2f688a; no APK published, no merge.
