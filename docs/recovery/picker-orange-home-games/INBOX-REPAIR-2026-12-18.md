# Perazim Main • Inbox fix
- Confirmed on original Main 89 Infinix evidence 38 and 82: the empty inbox used most of the screen and offered an active Mark all as read button.
- Patch: compact themed panel with header close. Show bulk read as a standalone accessible icon only if the live server reports unread items, including items beyond the first page. Cached results are labeled; loading errors are not mislabeled as empty. Neither load nor dismiss issues a write. Suppress duplicate taps and remove the action only after server confirmation.
- Server contract checked in Fedora source: GET returns the newest 50, Boolean is_read and total unreadCount; POST returns {success:true}. No real read-state mutation attempted in verification.
- Current build scope is the recovered Fedora 89 candidate, not GitHub main. Preserve the original APK and compare exact APK contents, manifest and signer before considering any in-place install. This change does not ship on the device merely because the local build succeeds.

## Verification
- Android Main build 89 assembled successfully.
- Four inbox rules and three devotional fixture tests passed. Fixed a pre-existing fixture compile error by declaring Android JSON exceptions in test-only methods; no devotional behavior changed.
- Candidate vs the previous Focused QA build changes only classes5.dex. Compared manifest semantics, signer, package and build against the original Infinix build using the prior reviewed patch 18 payload allowlist. Prior integrated changes 18 and 19 are already in the focused QA source baseline. In-place install and actual visuals are tracked separately.
