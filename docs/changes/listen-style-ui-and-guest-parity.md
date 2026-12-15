# Apply the approved Listen interaction system across Perazim
Editions: Main first, then Guest with signed-out gating and no AI; any connected Guest is separate until verified.
Change: Record recovered build-89 Main Games, Bible, Listen, My Audio and shared header patches and Guest membership parity constraints. The GitHub files preserve the tested source deltas; this PR does not modify the older default branch application code, published packages or live services.
Verification: Local native-bridge and Games tests plus existing content-pack tests passed, and the inert Guest policy contract passed 32 cases. See the recovery README for the precise source prerequisites and missing runtime gates.

### Verified Main test candidate
The recovery Android build succeeded after the Fedora session returned. Test APK SHA-256: 296caa44b872d13b18fa6f719a7d043d00ca27d1b7fde3ba43042808ecbe830f. Exact package, existing Main signing certificate, identical manifest, and build 89 / 2.2.11 confirmed. Notification/widget XML still references the same named resources after generated IDs shifted. Changes are scoped to app code, two offline Games assets, and five My Audio vectors. No public release. Phone installation and visual runtime verification are separate checks.

### In-place Infinix installation
Dec 15, exact Main APK above confirmed installed over Wi-Fi, with version 89, UID and first-install time unchanged. Six numbered recovery patches reverse and replay byte-identically across 18 touched source files. Tablet stayed untouched. These are package/installation facts, not release, overall visual parity, or feature verification.

### Verified physical UI scope
The exact installed Main APK on the Infinix rendered docked Games, Bible icon controls and the My Audio screen in light and dark. Confirmed that the Bible Search glyph opened the search panel and the Listen headphone route opened My Audio; Play is present and labeled. No search results, local/cloud audio playback, scores or all game actions were verified. Phone was left on Home in dark appearance; Android rotation preferences were restored. Community, Giving, Profile and remaining dialogs still need parity checks. Guest was not changed or tested.
