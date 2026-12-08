# Pilot invitation gate — API implementation and review

**Date:** 8 December 2026 (Africa/Nairobi)  
**State:** Local feature branch; synthetic verification passed; not deployed or pushed.

## References and boundaries

- Live API source reference reported by the coordinator: `db31667e6d55e1643da7cc8139b9d20f39dcb26a` (`fix/privacy-sign-in-20261207`). This source does not enforce pilot invitations in registration.
- This implementation branch starts from that exact API SHA: `fix/pilot-invite-gate-20261208`.
- Feature implementation commit: `6e7cb8228bd98d5b3d18e0ac89769e0fe00b4550` (local only; not pushed).
- The separately maintained Release Readiness checkout is at `f3ceceec09e282cc618517044daf3d77fc7cfbe3` and has uncommitted API and Android candidate changes.
- The live API checkout and Release Readiness checkout were not edited. No live database, notice, environment flag, service, Cloudflare resource, phone, or production route was changed.

## API behavior added on this branch

- In production, registration returns `503 REGISTRATION_CLOSED` unless PostgreSQL is active and `PERAZIM_PILOT_INVITES_ENABLED` is exactly `true`. When invite mode is enabled, a well-formed invitation code is required; missing, expired, reused, or wrong-phone codes fail closed.
- Invitation codes contain 128 random bits. The database stores only a SHA-256 hash bound to the normalized phone number and an expiry time. Redemption is an atomic delete inside the same account-creation transaction, so downstream failures roll the redemption back.
- Issuing an invitation requires authentication, a fresh privileged session, and the explicit global capability `registration.invite.issue`. The code is returned once with `Cache-Control: private, no-store`; the audit resource identifier is a hash and does not include the phone number or code.
- Invitation lifetime is limited to 1–14 days. Expired hashes are pruned when another invitation is issued; a periodic cleanup worker is not included in this minimal patch.
- Invitation-mode signup still requires the current privacy notice to be `PUBLISHED`, effective, active, and not withdrawn. The transaction rechecks that same notice before inserting an account. Notice publication and invitation mode remain separate gates.
- Existing-account login is not gated by invitation mode. The app’s ordinary non-production memory contract remains unchanged.
- No account or admin permission was added to any real user. The migration creates the capability code only; an authorised operator must grant it through the existing permission governance path before issuance can work.

## Synthetic verification

All PostgreSQL tests used a fresh temporary PostgreSQL 18.6 cluster, a private Unix socket, and databases ending in `_test`. Test records and privacy notice text were synthetic. The cluster and its test databases were stopped and removed after each run.

| Check | Result |
|---|---|
| `node --check` for the route, invite module, and focused test; JSON parse; `git diff --check` | Pass |
| Migration-plan no-0007 guard and ordered migration load | Pass; 25 sequential migrations on this isolated branch |
| `node test/pilot_registration_invite.test.js` | Pass: production closed when DB or flag is unavailable; draft notice rejected; issuance requires step-up and capability; phone binding, expiry, single use, rollback on duplicate account, and existing synthetic-account login verified |
| `npm run test:migrations` with a disposable local admin URL | Pass: baseline, migration, rollback, dump/restore safety cases on three throwaway `_test` databases |
| `node test/api.test.js` with its own transient memory store | Pass: all 19 API contract checks, including non-production signup and login |

The memory API contract suite once returned `ECONNRESET` late in a combined run; an isolated rerun completed all 19 checks. The failure was not reproduced.

## Migration integration blocker

The candidate API checkout contains an uncommitted `0025_durable_erasure_upload_cleanup.sql`, followed by `0026_pilot_registration_invites.sql`. This clean branch was based on the live API SHA, which ends at `0024`; it therefore uses `0025_pilot_registration_invites.sql` solely to exercise the next sequential migration on that base. The invite migration SQL is byte-identical between the two names (SHA-256 `bce3c2252086f6b5050be57e404eb179b340b8dc706e6dd49847b09d31f17562`).

Do not merge this branch’s migration as `0025` into the Release Readiness branch. Once the canonical migration order is agreed, place the invite SQL at its final sequence (currently `0026` in that candidate), rerun the focused invite integration and migration suite from the consolidated tree, and record the resulting ledger checksum. No production ledger entry or migration was touched.

## Android handoff observation

The uncommitted Release Readiness candidate contains invitation parsing in `MainActivity`/`AuthDialog` and passes `invite_code` from `AuthRemoteSource`. This is source-level wiring only; it is not proof that an integrated signed APK was built or tested on the phone. The API branch does not contain those Android changes.

## Release status and safe next step

This patch is not a release approval. The coordinator’s latest evidence says the production privacy-notice endpoint is still unavailable and the invite gate is absent from the running API source. No notice was published and no signup was enabled. The production Worker/tunnel was left unchanged.

Read-only Fedora check on 8 December: `perazim-api.service` and the correctly named `perazim-cloudflared-vpc.service` were active; the API listened on loopback port 3000. `/api/health` returned `healthy`, version `1.0.0`; `/api/privacy/notice/current` returned HTTP 503. This confirms the local API and outbound tunnel service state, but it does not prove a fresh public Worker-to-Fedora request correlation or cellular app request. No service or route was changed.

Before any live update: resolve the canonical 0025/0026 sequence in the integration checkout; verify the approved, effective privacy notice and the live server’s fail-closed invite configuration; verify the intended administrator permission grant and rollback package; then run the integrated API and Android acceptance checks. Any eventual API deployment must keep new registration closed unless the approved invite mode is deliberately enabled. Existing sign-in and the Cloudflare route must remain intact.

Rollback for code is to restore the exact pre-update API release SHA and service artifact. The additive invite table and permission row must not be dropped during rollback; retain them for review and plan cleanup separately. No rollback was needed because this branch has not been deployed.
