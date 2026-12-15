# Follow device orientation
Editions: Main, Guest
Change: The shared app manifest no longer forces portrait on Main, Reflections, Sermons, Hymns, Riddles and Jokes. Full-user rotation respects Android's own rotation-lock preference.
Verification: Manifest-source checks confirmed only the six orientation values changed on both the GitHub and exact-build-89 source baselines. Rebuild both editions. On the Infinix and tablet, test portrait to landscape and back with Auto-rotate on, the Home and Bible layouts, a nested page or dialog, and retained screen state. Verify the exact APK, and restore device rotation settings after any scripted test. Device sign-off pending.

### Physical-device results (2026-12-15)

- Guest build 89 (2.2.11), tablet: in-place update. The only changed APK payload member was AndroidManifest.xml. Home rendered at 800 × 1280, 1280 × 800, and 800 × 1280 again. The app had to be reopened once during the landscape check; uninterrupted state retention was not proven.
- Main build 89 (2.2.11), Infinix HOT 10: a separately signed, isolated QA copy rendered Home at 720 × 1640, 1640 × 720, and 720 × 1640 again. The QA copy was removed; the regular Main app was not replaced.
- Android rotation preferences were restored on both devices. These are controlled display rotation and Home layout checks, not hands-on sensor tests or verification of every tab, dialog, or playback across rotation. Main still needs an in-place test with the regular release configuration. No build or version bump.

### Dec 15 follow-up on the regular Infinix Main app
- Installed in place over Wi-Fi using the existing signer, after matching package identity and verifying APK checksums. App UID and original install date did not change. Build remains 89 / 2.2.11.
- On the exact installed Main APK, Home, Listen and Bible rendered in portrait (720 × 1640), landscape (1640 × 720) and back in portrait. Restored prior system rotation preferences after the scripted orientation test.
- Candidate included the separately staged Home and Listen changes in PR #126 so the device needed only one successful update. No tablet actions during this follow-up. Per-screen nested dialog/playback, system sensor movement and full theme parity remain separate checks.
