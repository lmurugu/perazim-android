# Follow device orientation
Editions: Main, Guest
Change: The shared app manifest no longer forces portrait on Main, Reflections, Sermons, Hymns, Riddles and Jokes. Full-user rotation respects Android's own rotation-lock preference.
Verification: Manifest-source checks confirmed only the six orientation values changed on both the GitHub and exact-build-89 source baselines. Rebuild both editions. On the Infinix and tablet, test portrait to landscape and back with Auto-rotate on, the Home and Bible layouts, a nested page or dialog, and retained screen state. Verify the exact APK, and restore device rotation settings after any scripted test. Device sign-off pending.
