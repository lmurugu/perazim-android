# Match approved Home and Listen controls
Editions: Main shared UI, and matching controls where available in Guest; Guest restrictions unchanged.
Change: Use the approved Home hero crop/compact composition and an unboxed action, matching accessible state labels and existing Daily Journey entry. Remove old text pills and icon surrounds from Listen front-door controls, keep the selected section a single word, preserve recordings and click routes, and anchor the Listen archive as an app-colored bottom sheet capped at 78% of opening height.
Verification: Compared source with the local approved Perazim-App-Review board and the later plain-icon direction. Patch application verified. Rebuild and screenshot Home, Listen, Worship and the archive in both themes at phone and tablet widths. Test Home title/action, Listen selector, archive scroll and dismissal, and rotation with the sheet open. Sheet opening size is now capped; sizing on a live rotation remains unverified. This does not verify audio or complete the other pages/dialogs.

The three patch files in docs/recovery/main-home-listen apply in order: home-hero, listen-plain-icons, listen-archive-sheet. They are against the recovered build-89 source, not GitHub main. Keep them staged until Main/Guest source has been reconciled. The in-place candidate contains only the scoped Android source changes, the prior Listen measurement correction, and six verified rotation flags. None of this PR changes the app binary or authorizes distribution.

### Dec 15 follow-up on the regular Infinix Main app
- Installed in place over Wi-Fi using the existing signer, after matching package identity and verifying APK checksums. App UID and original install date did not change. Build remains 89 / 2.2.11.
- On the exact installed Main APK, Home, Listen and Bible rendered in portrait (720 × 1640), landscape (1640 × 720) and back in portrait. Restored prior system rotation preferences after the scripted orientation test.
- Candidate included the separately staged Home and Listen changes in PR #126 so the device needed only one successful update. No tablet actions during this follow-up. Per-screen nested dialog/playback, system sensor movement and full theme parity remain separate checks.

Phone captures show the Home hero uses an unboxed play action and the oversized blank Listen rows now show text and the expected shortcut cards. The header button surrounds and orange ambient glow are still present in the installed package; the proposed follow-up patch removes them and is not part of this package. Games, Community, Giving, Profile, onboard flow, other dialog families and all actual playback are not signed off by this check.

### Verified scope on installed Infinix Main
- Reviewed Home and Listen portraits in both dark and light and Listen in landscape. Home has an unboxed play action; Listen’s idle controls are glyphs and its shortcut names now render. Original theme and rotation preferences were restored.
- The archive layout was changed in source, but archive-open/resize, audio, other dialogs, other visual tabs and Guest were not verified in this follow-up. The header still has icon surrounds and the canvas still shows an orange ambient glow. Follow-up patch is staged on Fedora, not part of the phone build.
