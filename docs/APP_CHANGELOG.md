# Perazim app change log

This log separates approvals, source changes, build output, installation, device verification, and distribution. It includes relevant pilot handoff evidence; an entry does not imply the changes are on GitHub main or publicly released.

## December 14, 2026 | Main build 88 and Guest work in progress

- **Approved scope:** World Within landmark onboarding with no settlements; dark/light app redesign, icon-led controls and refreshed sheets; retain the separately approved December 12 Members Only design. Keep access gates and offline behavior intact.
- **Main 88:** installed in place on the pilot Infinix around 17:54 EAT. Package identity, installed UID, and initial install timestamp were retained. This verifies replacement, not all approved screens or functionality. The offline entry route can bypass the Members Only design; do not cite that route as visual proof of the gate. Phone music playback remains unverified at this checkpoint.
- **Guest 88:** build/signing work in progress against the established Guest signing identity. No completed Guest installation, rollout, or website replacement verified at this checkpoint.
- **Download:** the existing website delivery remains Guest build 84, not Main 88 or Guest 88. Build 84 does not include the approved Members Only artwork. Do not confuse the source reference with the current downloadable app.
- **Design evidence:** approved mockups exist separately from application screenshots. The reviewed native shell and shared alert changes do not establish pixel parity or every modal route. Remaining checks include screen-level dark/light comparisons, protected routes, and the intended Guest experience.
- **Source:** local candidate work is not reconciled to GitHub main. Remote main observed at `de8dcf04137d48febc233900dff43fbb22060065` during documentation preflight. This is the remote baseline for review, not the source claim for Main 88. Record exact release artifact hashes and source commits in the next entry once verified.

### Device finding and follow-up

- **Main 88 music:** the pilot phone opened a third-party chooser instead of a local file picker. This is a failed device test, not a fixed feature. The follow-up routes unsupported devices to an in-app list of indexed audio and tests user selection, first-track playback, and the next track.
- **Guest 88:** the exact offline package was built and signed with the certificate that matches the previous Guest download. Its contents were verified unchanged by signing. Do not publish this candidate: the approved Members Only illustration is bypassed and the phone-specific local picking issue needs the follow-up.
- **Build 89 scope:** preserve the earlier approved Member-only artwork and blur in offline Guest with a working Keep browsing action and no offline sign-in button. Fix on-device audio selection; offer explicit file sharing to Guest without adding broad storage or network access. Rebuild, test actual handset routes, and verify Guest separately.


### Review rejected and release held

- **Main 89:** installed in place before the design hold. The local audio list opened on the pilot phone. Auto-play and advancing tracks are still not verified. Some icons, cards and dialogs do not match the approved designs.
- **Guest 89:** built and signed using the previous Guest certificate. Installer bytes and signature verified, but the exact Guest device upgrade and visuals are not signed off. No download was replaced.
- **Release decision:** the owner rejected the current redesign. Freeze version numbers and installs while correcting the current candidate. Require a separate reviewer and screen-by-screen comparison in both themes, then recheck the exact accepted artifacts. No Android source release has been merged on GitHub.

## December 15, 2026 | Build 89 device verification

See the [build 89 physical-device QA record](BUILD_89_DEVICE_QA.md) for the signed test artifact, source fixes, device readiness, and outstanding verification. No install, release, or download promotion is recorded at this checkpoint.
