# API invitation gate and migration integration handoff

**State:** isolated candidate only; not deployed, not pushed, and not applied to the live database.

**Worktree:** `/home/murugu/Android/worktrees/pilot-api-invite-closed-default-20261209`

**Branch:** `codex/pilot-api-invite-closed-default-20261209`

**Integration base:** API invite-gate handoff commit `7833ed83f456acbee814198cf26e87efff971b45`, including feature commit `6e7cb8228bd98d5b3d18e0ac89769e0fe00b4550`, based on API source `db31667e6d55e1643da7cc8139b9d20f39dcb26a`.

## Integrated changes

- Preserved the server-enforced invitation requirement: production registration is closed when PostgreSQL or `PERAZIM_PILOT_INVITES_ENABLED=true` is unavailable; when enabled, signup requires an active single-use invitation bound to the normalized phone. Notice publication and acknowledgement are checked again in the account-creation transaction.
- Reconciled the invite schema to the canonical ordered migration name `0026`; migration `0025` remains the durable erasure-upload cleanup schema. There is one invite migration, not a duplicate `0025`.
- Integrated the erasure cleanup queue/worker and privacy request review/fulfillment routes required by migrations `0025` and `0028`. Migration `0027` inserts configurable retention proposals as `DRAFT`; it does not authorize disposal.
- API startup defaults to `127.0.0.1` and accepts only that exact `BIND_ADDRESS`; non-loopback values fail startup. Keep this hardening in the eventual PR. Invitation and erasure cleanup workers stop with the HTTP server.
- No reviewer permission was granted to a real account. Issuing an invitation still requires the existing `registration.invite.issue` capability and a fresh privileged session.

## Migration fingerprints

These four files match the Pilot Invitation Rehearsal HANDOFF exactly:

| Order | File | SHA-256 |
| --- | --- | --- |
| 0025 | `0025_durable_erasure_upload_cleanup.sql` | `83e59e8f986e9bda8aded757e92797f52226d58c18d360b10f40be83a9f83e7f` |
| 0026 | `0026_pilot_registration_invites.sql` | `bce3c2252086f6b5050be57e404eb179b340b8dc706e6dd49847b09d31f17562` |
| 0027 | `0027_pilot_retention_proposals.sql` | `50a53a677585ee26feed978b3aad0745214963d364c7a72f380efd85661b6daf` |
| 0028 | `0028_privacy_request_fulfillment.sql` | `c2d386d2a7008f263cd7df36ae079ad1f8689a683a096bacee12f4b60574bbad` |

The loader verified one contiguous migration chain from `0001` through `0028`. The `0027` retention rows remain drafts. Do not rename, reorder, edit, or apply only a subset of this chain.

## Isolated verification

Dependencies were installed from the lockfile with `npm ci --offline --ignore-scripts --no-audit --no-fund` (101 packages; no network). JavaScript syntax checks and `git diff --check` passed.

All database tests ran on a fresh PostgreSQL 18.6 cluster under `/tmp`, bound only to `127.0.0.1`, with separately named `_test` databases. The test harness checked the connected database, port and data directory before migration. The cluster was stopped and its temporary directory removed afterward.

- `npm run test:migrations` passed baseline, ordered apply, no-op repeat, rollback, and dump/restore checks on three disposable databases: `perazim_phaseb_migration_source_71544_03f9750ae7_test`, `perazim_phaseb_migration_restore_71544_03f9750ae7_test`, and `perazim_phaseb_migration_rollback_71544_03f9750ae7_test`.
- `npm run test:migration-0007-guard` passed both preflight checks.
- `node test/pilot_registration_closed.test.js` passed with registration closed when PostgreSQL or the invite flag was unavailable.
- `node test/pilot_registration_default_closed.test.js` passed against a ready disposable database with a matching published **synthetic fixture** notice: production registration remained closed when the invite flag was unset.
- `node test/pilot_registration_invite.test.js` passed against a separate disposable database: missing, inactive, draft and hash-mismatched notices failed closed; a matching synthetic notice was served and acknowledged; uninvited, wrong-phone, expired and reused codes were refused; authorized synthetic issuance and invited signup succeeded; member role was preserved; existing-account login did not require notice acknowledgement when no current published notice existed; draft retention rows were non-executable.
- `node test/erasure_cascade.test.js`, `node test/erasure_upload_cleanup.test.js`, `node test/privacy_intake_rehearsal.test.js`, and `node test/privacy_request_fulfillment.test.js` passed on separate disposable databases.
- `node test/erasure_completeness.test.js` passed on a fresh disposable database: all **76 person-linked columns** were covered by the erasure policy; no synthetic member rows remained in the 32 deleted columns; the account was disabled and its tokens revoked.
- `node test/privacy_privacy_gate.test.js` passed the in-memory notice publication and acknowledgement checks. `node test/privacy_ack_contract.test.js` confirmed exact acknowledgement text alignment across Android, the API and the pinned v0.2 draft.
- Actual `startServer()` startup passed on a fresh synthetic database with `BIND_ADDRESS=0.0.0.0` deliberately supplied. The returned socket was `127.0.0.1:45277`; `GET /api/health` returned 200; all 28 migration rows were present and rows `0025`–`0028` matched the hashes above.

These are candidate/source and local synthetic proofs only. They do not establish notice approval, production deployment, live invite enforcement, real invite issuance rights, mobile sign-in, or pilot readiness.

## Migration and rollout plan for independent review

1. **Keep production unchanged now.** No live database connection, migration, API service restart, Worker change, or registration toggle was used for this integration. The active notice and production invite gate must be checked by their operator; the prior handoff reported the active notice unavailable and live invite enforcement absent.
2. **Before any future live maintenance, re-check the live migration ledger read-only.** Do not assume it still ends at `0024`. Confirm the current database identity, applied names and checksums, and that the exact `0025`–`0028` files produce a gap-free plan with no checksum drift. Take a fresh approved backup and rehearse restore/rollback before any write.
3. **Resolve the privacy prerequisite first.** A qualified church/privacy reviewer must approve the exact successor notice, effective date and policy URL after the hosting, database, media, backup, logging, processing-location, lawful-basis, rights and retention facts are verified. The synthetic notice fixture in these tests is not the church notice.
4. **Keep registration closed through preparation.** Do not enable invitation mode or issue real invitations before the notice is active and the server-side gate is verified. After the approved notice is active, the operator should first prove the deployed API specifically refuses an uninvited synthetic signup; refusal caused only by a missing notice is not proof. Then test one authorized synthetic invitation and confirm phone binding, single use and member-role preservation.
5. **Apply the complete chain only after those prerequisites pass.** Use the reviewed migration runner to apply `0025`, `0026`, `0027`, `0028` in order under an approved maintenance plan. Verify every recorded checksum and preserve the additive schema on code rollback; do not drop the invite, erasure or privacy-review tables as a rollback shortcut. Keep `0027` rows in `DRAFT` unless a separately approved retention policy is implemented.
6. **Restart only after successful migration review.** The candidate hard-binds to `127.0.0.1`; confirm the existing tunnel still targets that loopback origin. Verify notice serving/acknowledgement, closed/uninvited refusal, and the authorized synthetic invite flow before any real pilot invitation. Roll back code to the exact pre-update API release if needed while retaining the additive schema; use a reviewed database restore only under the operator's recovery plan.

### Rollback preflight (mandatory before any future deployment)

- Preserve the `BIND_ADDRESS` hardening in the reviewed commit: the upgraded API defaults to `127.0.0.1` and rejects any other value. Verify the actual listener remains loopback-only after any service rehearsal.
- The old API source at `db31667e6d55e1643da7cc8139b9d20f39dcb26a` must be given an explicit `BIND_ADDRESS=127.0.0.1`; it does not provide the candidate's enforced default. Do not point that old code at a database upgraded through migration `0028`.
- Before any migration, retain a verified backup of the pre-update `0024` database and rehearse restoring it to a separate recovery database. If code rollback requires the old API/schema pairing, use that separately restored `0024` backup only under an approved recovery plan. Never downgrade or restore a live upgraded database in place.
- A code rollback after migration is not permission to remove additive tables or rewrite the live migration ledger. Preserve the upgraded database unless the approved recovery plan explicitly selects a separate restored target.

### Claude review follow-up

The review correction adds a pure registration-policy predicate: synthetic open registration requires `NODE_ENV=test`, the explicit `PERAZIM_PILOT_INVITES_ENABLED=false` opt-out, a valid loopback PostgreSQL URL whose decoded database name ends in `_test`, and an already active PostgreSQL connection. Missing, malformed, non-test, remote-host, query-override, fragment, or inactive-database cases remain closed. The regression test uses URL/configuration fixtures only and opens no database connection.

The `npm test` chain and backend workflow run the registration-policy, bind-address, bind-startup, closed-mode, default-closed, and invite suites. Each database-backed suite receives a newly created unique `_test` database; the runner terminates remaining test connections and drops each database in `finally`. Pure policy, bind-address, and no-database closed-mode tests run without a database. These are candidate checks only and do not change deployment, device, or production gates.

No live step in this plan has been authorized or executed by this handoff. The independent reviewer should inspect the exact integration commit and rerun the disposable verification before any operator considers deployment.

### Final review correction verification — 2026-12-09

- On the corrected source, the pure policy test rejects missing, malformed, remote, query-bearing, and non-`_test` database URLs; it also requires test mode, the explicit false flag, and an active PostgreSQL connection. The API memory suite and privacy publication contract keep registration closed when no confirmed disposable PostgreSQL target is active; invitation/notice acknowledgement behavior remains exercised in the DB-backed invite suite.
- `npm test` passed (exit 0) against a temporary PostgreSQL 18.6 cluster bound only to `127.0.0.1`. The runner completed all 20 backend suites. Each DB-backed test used a fresh, uniquely named `_test` database and the runner removed it after the suite. The cluster and temporary files were removed.
- `npm run test:migrations` passed (exit 0) on the same isolated cluster: migration apply, repeat, rollback, and custom-format dump/restore checks completed on three disposable databases. No live database was used.
- `git diff --check`, JavaScript syntax checks, and the actual startup bind test passed. Startup rejects `BIND_ADDRESS=0.0.0.0` before opening PostgreSQL; with `127.0.0.1`, the socket bound only to loopback and `/api/health` returned 200.
- Separate known failure, not part of this candidate's `npm test`: the clean `codex/pilot-api-invite-integrated-20261209` worktree at `984172e6eb669666c71e572e582f272c9e299c1e` has a `phase_b_workflow.test.js` fixture failure. It activates notice version `0.1` without deactivating the migration's existing active notice, violating `idx_privacy_notice_one_active`. Keep this result separate; no change was made to that worktree.
- Migration identities remain the HANDOFF-verified SHA-256 values in the table above. Keep `0025` durable erasure cleanup, `0026` invitations, `0027` draft retention proposals, and `0028` privacy-request fulfillment in that exact order. Before any separately approved live rollout, recheck the live ledger, take and restore-test a pilot-specific `0024` backup, and follow the rollback preflight above. The old `db31667` server must retain explicit `BIND_ADDRESS=127.0.0.1` and must never be restarted against a database already migrated through `0028`; recover only by switching to a separately restored `0024` database under an approved plan, never by downgrading/restoring the upgraded database in place.
