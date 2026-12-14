# Perazim app change protocol

This is the shared handoff for anyone working in Android, Fedora, GitHub, Codex, Claude, or the web. It supplements repository instructions. It never replaces security, privacy, release, approval, or protected-file rules.

## Before changing anything

1. Read this protocol, the [app changelog](APP_CHANGELOG.md), and applicable repository instructions in your workspace. Web-only sessions should read the GitHub copy at the relevant commit rather than assuming the published APK matches it.
2. Identify the exact source ref and SHA, workspace, target variant (Main or Guest), and intended feature. Note any dirty changes or difference from GitHub. Do not overwrite another agent’s work or treat a newer version number as evidence of a newer feature.
3. For a visual change, identify the exact approved reference and list the screens, dialogs, empty/error states, and light/dark modes touched. Confirm which parts are real content or system UI and must not be replaced with demo data.
4. Check that the current variant preserves its access and offline rules. Do not open public signup, expose member content, or switch release channels as a side effect.

## Implementation and evidence

- Keep changes scoped; preserve existing routes, locally stored progress, package identity, and accepted signing continuity. Run signing and package checks before replacing an installed app. Never publish keys, device identifiers, private chat links, raw personal screenshots, or account records.
- Prove the actual behavior in the intended variant. Distinguish **approved design**, **implemented**, **build verified**, **installed**, **observed on device**, **published**, and **source reconciled to GitHub**. Each is a separate state. Tag the exact APK by SHA-256 when available. A pass for Main is not proof for Guest.
- For UI tests, record entry route, appearance, screen size/device class, expected versus observed, and what was not tested. Capture useful screenshots only after checking the new build. Share redacted evidence; preserve approved references and proof before deleting clearly superseded generated captures.
- For playback, check actual audio output, pause/resume, and background or route transitions within scope. A visible player or a successful install does not prove sound.
- Before closing a meaningful change, append to [the app changelog](APP_CHANGELOG.md) in the same source branch when practical. Include date, approved scope, exact source/artifact evidence, each variant’s state, and the next blocker. Keep local handoffs and web-facing files aligned through a reviewed PR; never present documentation sync as application-code sync.
- Recheck the authorized rollout independently: upload the intended signed artifact, verify a full download and an authorized install, and only then update the website when requested. Do not replace a working download with an unsigned or unverified build.

## Changelog entry template

`Date | change | source SHA/ref | Main | Guest | device evidence | distribution | blocker`

Use “not verified” instead of borrowing evidence from a different version, device, or variant. Store sensitive supporting material in the approved private workspace, not in GitHub.
