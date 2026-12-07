# Incident note: sign-in and Cloudflare route

- **Issue ID:** PERAZIM-2026-12-07-SIGNIN-01
- **Scope:** Existing-account sign-in through the installed Perazim Android app; Cloudflare `workers.dev` API origin to the Fedora API. No member records or credentials were read or used.
- **Candidate:** v77 source `f3ceceec09e282cc618517044daf3d77fc7cfbe3`; fix branch `fix/privacy-signin-cloudflare-78`, commit `0fe4b529`.
- **API service:** `/home/murugu/Android/worktrees/pilot-api-community-tab-2/server`; fix branch `fix/privacy-sign-in-20261207`, commit `db31667`.

## Acceptance and observed behavior

An existing member with valid credentials should be able to sign in when the backend has no current published notice, matching the backend's privacy gate. When a published notice exists, the app must still present it and record acknowledgement before completing sign-in. New registration must remain unavailable until the notice and admission flow are approved and ready.

The phone showed “The current privacy notice could not be acknowledged. You have been signed out.” The auth dialog source confirmed that any failure from `/api/privacy/presentation` explicitly logged out the user. Fedora's public notice endpoint returned 503 because no current published notice was served. The server auth gate returned no acknowledgement requirement when there was no current published notice; this contradicted the Android client's unconditional presentation requirement.

## Fix

The presentation endpoint now returns `notice_required:false` and `NO_CURRENT_PUBLISHED_NOTICE` when the notice is absent, draft, withdrawn, or not yet effective. It does not return draft content or record an acknowledgement. Database, file, and content-integrity failures remain 503. Android v78 completes sign-in only for the explicit `notice_required:false` response; published notices still use the prior receipt and acknowledgement flow. Registration and notice publication were not changed.

## Safe checks and evidence

1. Read the screenshot symptom and traced the `AuthDialog` login callback.
2. Confirmed `POST /api/privacy/presentation` returned generic 503 for a missing/currently unpublished notice.
3. Read `privacyAcknowledgementGate`: no current published notice does not impose an acknowledgement gate; new registration separately checks for a published notice.
4. Ran `node test/privacy_privacy_gate.test.js` on synthetic in-memory notice fixtures in both candidate and API service worktrees; exit 0. Absent, draft, and published receipt/acknowledgement paths passed.
5. Built the validation APK with `./gradlew --no-daemon --offline -PperazimPilotApiBaseUrl=https://perazim-api.perazim-mission.workers.dev assembleValidation`; exit 0.
6. Verified the APK is `org.perazimchurch.app`, versionCode 78 / versionName 2.2.4, archive-valid, contains the stable API origin, and has the same signer digest as the installed v77 APK.
7. Installed with `adb install -r`; install succeeded, app process launched, and versionCode 78 was confirmed. No uninstall or data clear occurred.
8. Restarted `perazim-api.service`; it returned healthy JSON on `127.0.0.1:3000`. The current-notice endpoint remains 503; no notice was published.
9. Confirmed the Fedora API binds only `127.0.0.1:3000`; the Cloudflare connector service reports active/running. Local Worker source binds one VPC service and targets the API origin on port 3000.
10. Opened the public workers.dev `/api/health` URL on the Infinix over Wi-Fi: returned Perazim `healthy` JSON, version `1.0.0`. Restored Wi-Fi to its prior state afterward.
11. With Wi-Fi temporarily off and mobile data enabled, the phone browser reported `NS_ERROR_OFFLINE`; cellular reachability was not verified. Wi-Fi was restored.
12. Cloudflare MCP read-only inspection found no Perazim Worker or VPC service in the single account exposed to this session. The configured public URL nevertheless returned health JSON on the phone. The local shell resolver and web-fetch tool could not independently reach that hostname. The current computer-use browser inventory was empty.
13. No unique request ID is recorded by the health handler, so the public health request could not be correlated to an individual Fedora log entry. No API shutdown was attempted to test origin-unavailable behavior.
14. The owner later supplied a phone screenshot showing the v78 app at the signed-in account home (16:00 EAT); no personal account details were copied into this note. Recent Fedora logs contained successful GET/POST responses, but the logger records method/status/duration only, so those entries cannot be uniquely attributed to this sign-in.

## Result and remaining checks

- **Fixed and installed:** Android's erroneous sign-out for the no-current-notice state; the app is v78 on the connected Infinix.
- **Verified:** local API healthy after restart; public health JSON returned on the phone over Wi-Fi; published-notice acknowledgement test path remains intact in synthetic tests; no notice was published and registration remains closed.
- **Verified on device:** the owner-provided screenshot confirms v78 completed sign-in and displayed the account home. The app build contains the stable workers.dev API origin; public health also returned Perazim JSON from the phone over Wi-Fi.
- **Not yet verified:** sign-in over cellular; the deployed Cloudflare Worker/VPC binding and exact connector-to-Fedora request correlation, because the Cloudflare integration exposed a different account with no matching Worker/service and the API logger has no per-request correlation ID.

## Short repeatable procedure

1. Check `GET /api/privacy/notice/current` separately from API health; never infer publication from health.
2. For the no-current-notice case, test `/api/privacy/presentation` with synthetic auth: expect explicit `notice_required:false`; keep registration closed.
3. For a published synthetic notice, verify a receipt is issued, acknowledgement is recorded, and subsequent protected access passes.
4. Confirm local Fedora health, then public health from the phone over Wi-Fi and cellular separately; restore the phone's original connectivity after each temporary test.
5. Verify the Cloudflare account and VPC service that own the public Worker, and correlate a request only if the API has an approved non-sensitive request ID.
6. The owner-provided screenshot verifies this sign-in run. For a future reproduction, have the owner enter credentials privately; do not put credentials in logs, reports, tests, or chat.
