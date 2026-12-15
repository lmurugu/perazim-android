# Offline Guest build safety
Editions: Main, Guest
Change: Add an opt-in offline Guest build switch that removes INTERNET and stops the build if Guest is given a service endpoint, the content feed, Main release signing (keystore.properties) or the throwaway signing check; add a validation-only 89 / 2.2.11 QA label. Main's package ID, default version 5 / 2.2.3 and signing are unchanged.
Verification: Gradle configuration, merged-manifest and unit checks passed offline on Fedora (see PR 123). No APK was assembled, signed or installed and nothing was run on a device; Guest runtime without INTERNET and the separate Guest signing step are not verified.
