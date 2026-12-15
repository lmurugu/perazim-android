# Match Bible picker orange and simplify Daily Journey
Editions: Main implementation and verification first. The frozen offline Guest is unchanged.
Change: Use the actual selected Bible picker color #FF8A2B for active Listen/Home controls in both themes. Retain neutral inactive controls, no ambient page glow, and functional titles. Daily practice and Study tools are compact rows rather than nested buttons/cards. Keep existing routes and meaningful copy.
Verification: Pin the previous installed build-89 SHA, compare APK identity and scoped contents, verify both themes on the Infinix and use the original Bible translation picker as the color control. Tap Daily reflections, Reading plans, and Listen/My Audio; separately verify any game change. Guest Community device-auth is isolated and not assumed verified.

### Verified scope (Dec 15)
- Measured #FF8A2B in 29,950 exact Infinix screenshot pixels of the existing translation picker; no translation state changed.
- Main built successfully; Games regression tests passed. Installed APK SHA-256 2cbc40f4e645714f8cbfd998f54ddc778846b0683bbb8276c3e94ffbde15933f, proven unchanged Main signer, build 89, UID and first-install timestamp. Only two Games assets and three app-code DEX members changed; the exact manifest is unchanged. Visual verification of this new package did not complete while the phone was in use outside Perazim. Rotation preferences were restored.
- Guest Community lock remains unshipped. Pure policy suite passed 138 cases. OS prompt adapter compiled against Android SDKs 34 and 36; Android account/route/cache integration and hardware permission testing remain open. No changes to Guest or tablet.
