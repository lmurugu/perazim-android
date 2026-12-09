'use strict';

// Integration coverage for account-scoped active-upload erasure. This must run
// only against a disposable PostgreSQL database whose name ends in _test.
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { assertDisposableTestDatabase } = require('./test_database_safety');

process.env.NODE_ENV = 'test';
process.env.JWT_SECRET = process.env.JWT_SECRET || crypto.randomBytes(32).toString('hex');
assertDisposableTestDatabase(process.env.DATABASE_URL);

const { initDb, query, withTransaction, closeDb } = require('../src/db');
const { app } = require('../src/index');
const { signToken } = require('../src/middleware/auth');
const { processPendingUploadCleanups, startErasureUploadCleanupWorker, unlinkOwnedUpload } = require('../src/privacy/erasureUploadCleanup');

const suffix = crypto.randomBytes(5).toString('hex');
const tempRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'perazim-erasure-review-'));
const activeUploads = path.join(tempRoot, 'active-uploads');
const unavailableUploads = path.join(tempRoot, 'not-mounted');
const originalUploadsOverride = process.env.PERAZIM_UPLOADS_DIR;
process.env.PERAZIM_UPLOADS_DIR = activeUploads;
const actualCommunityUploads = activeUploads;
const createdRaceFiles = new Set();
const originalConsoleLog = console.log;
const originalConsoleError = console.error;
const capturedLogs = [];
let server;
let baseUrl;
let releaseHeldAccountLock;

async function insertAccount(label) {
  const id = `privacy_cleanup_${suffix}_${label}`;
  const phone = `+2547${crypto.randomInt(10_000_000, 99_999_999)}`;
  const now = Date.now();
  await query(
    `INSERT INTO users (id,phone,pin_hash,name,campus_id,role,is_active,created_at,updated_at)
     VALUES ($1,$2,'synthetic-pin-hash',$3,NULL,'MEMBER',TRUE,$4,$4)`,
    [id, phone, `Synthetic ${label}`, now]
  );
  return { id, phone, name: `Synthetic ${label}`, role: 'MEMBER', campus_id: null, token: signToken({ id, phone, name: `Synthetic ${label}`, role: 'MEMBER', campus_id: null }) };
}

async function addOwnedUpload(userId, filename, directory) {
  await query('INSERT INTO community_media (filename,owner_id,created_at) VALUES ($1,$2,$3)', [filename, userId, Date.now()]);
  fs.writeFileSync(path.join(directory, filename), `synthetic-upload-${filename}`, { flag: 'wx', mode: 0o600 });
}

async function send(method, route, token, body = null, statusToken = null) {
  const response = await fetch(baseUrl + route, {
    method,
    headers: {
      ...(token ? { authorization: `Bearer ${token}` } : {}),
      ...(body ? { 'content-type': 'application/json' } : {}),
      ...(statusToken ? { 'x-request-status-token': statusToken } : {})
    },
    body: body ? JSON.stringify(body) : undefined
  });
  return { status: response.status, headers: response.headers, body: await response.json().catch(() => ({})) };
}

async function requestErasure(user, filenameMarker) {
  const requestId = crypto.randomUUID();
  const statusToken = crypto.randomBytes(32).toString('base64url');
  const response = await send('POST', '/api/privacy/requests', user.token, {
    request_id: requestId, request_type: 'ERASURE', status_token: statusToken
  });
  assert.ok([200, 202].includes(response.status), `erasure request is accepted (${response.status})`);
  assert.equal(response.body.request_id, requestId);
  assert.equal(response.body.status_token, statusToken);
  assert.ok(!JSON.stringify(response.body).includes(filenameMarker), 'submission response does not expose stored filenames');
  const stored = await query('SELECT status_token_hash FROM data_subject_requests WHERE request_id=$1', [requestId]);
  assert.equal(stored.rows[0].status_token_hash, crypto.createHash('sha256').update(statusToken).digest('hex'));
  assert.notEqual(stored.rows[0].status_token_hash, statusToken, 'only the status-token hash is stored');
  return { requestId, statusToken, response };
}

async function readStatus(requestId, statusToken, filenameMarker) {
  const response = await send('GET', `/api/privacy/requests/${requestId}`, null, null, statusToken);
  assert.equal(response.status, 200, 'status capability works without an authenticated account session');
  assert.equal(response.headers.get('cache-control'), 'private, no-store');
  assert.ok(!JSON.stringify(response.body).includes(filenameMarker), 'status response does not expose stored filenames');
  return response.body;
}

async function run() {
  console.log = (...values) => capturedLogs.push(values.join(' '));
  console.error = (...values) => capturedLogs.push(values.join(' '));
  fs.mkdirSync(activeUploads, { recursive: true });
  process.env.PERAZIM_UPLOADS_DIR = activeUploads;
  await initDb();
  server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  baseUrl = `http://127.0.0.1:${server.address().port}`;

  try {
    // A legal hold present before intake preserves the account and its file.
    const held = await insertAccount('held_before');
    const heldFile = `att_${suffix}_held_before.jpg`;
    await addOwnedUpload(held.id, heldFile, activeUploads);
    await query(
      `INSERT INTO legal_holds (id,subject_ref,data_category,status,reason_reference,created_at)
       VALUES ($1,$2,'ACCOUNT','ACTIVE','SYNTHETIC_TEST',$3)`,
      [crypto.randomUUID(), held.id, Date.now()]
    );
    const heldRequest = await requestErasure(held, heldFile);
    assert.equal(heldRequest.response.body.status, 'under_review');
    assert.equal(heldRequest.response.body.account_disabled, false);
    assert.equal((await query('SELECT is_active FROM users WHERE id=$1', [held.id])).rows[0].is_active, true);
    assert.ok(fs.existsSync(path.join(activeUploads, heldFile)), 'a pre-existing hold prevents active file deletion');
    const heldStatus = await readStatus(heldRequest.requestId, heldRequest.statusToken, heldFile);
    assert.equal(heldStatus.status, 'under_review');

    // Successful cleanup removes only the requester's owned file.
    const owner = await insertAccount('successful');
    const unrelated = await insertAccount('unrelated');
    const ownerFile = `att_${suffix}_owner.jpg`;
    const unrelatedFile = `att_${suffix}_unrelated.jpg`;
    await addOwnedUpload(owner.id, ownerFile, activeUploads);
    await addOwnedUpload(unrelated.id, unrelatedFile, activeUploads);
    const completed = await requestErasure(owner, ownerFile);
    assert.equal(completed.response.status, 200);
    assert.equal(completed.response.body.status, 'completed', 'complete is returned only after active upload bytes are absent');
    assert.equal(completed.response.body.account_disabled, true);
    assert.ok(!fs.existsSync(path.join(activeUploads, ownerFile)));
    assert.ok(fs.existsSync(path.join(activeUploads, unrelatedFile)), 'another account upload is untouched');
    assert.equal((await query('SELECT COUNT(*)::int AS n FROM community_media WHERE filename=$1', [unrelatedFile])).rows[0].n, 1);
    assert.equal((await query('SELECT is_active FROM users WHERE id=$1', [owner.id])).rows[0].is_active, false);
    const completedStatus = await readStatus(completed.requestId, completed.statusToken, ownerFile);
    assert.equal(completedStatus.status, 'completed');
    assert.equal((await send('GET', `/api/privacy/requests/${completed.requestId}`, null)).status, 404,
      'a status request without sign-in or the per-request credential is not disclosed');
    assert.equal((await send('GET', '/api/auth/me', owner.token)).status, 401, 'erasure revokes sign-in');

    // No owned upload bytes remain to clean, so erasure may complete in the
    // same transaction without waiting for a worker that has no queue row.
    const noUploads = await insertAccount('no_uploads');
    const noUploadErasure = await requestErasure(noUploads, 'no-upload-marker');
    assert.equal(noUploadErasure.response.body.status, 'completed');
    assert.equal(noUploadErasure.response.body.account_disabled, true);

    // A newly started worker recovers a durable queue row after the storage
    // directory becomes available again, as it would after a server restart.
    const restart = await insertAccount('restart_recovery');
    const restartFile = `att_${suffix}_restart.jpg`;
    await addOwnedUpload(restart.id, restartFile, activeUploads);
    process.env.PERAZIM_UPLOADS_DIR = unavailableUploads;
    const restartRequest = await requestErasure(restart, restartFile);
    assert.equal(restartRequest.response.body.status, 'cleanup_pending');
    assert.ok(fs.existsSync(path.join(activeUploads, restartFile)));
    process.env.PERAZIM_UPLOADS_DIR = activeUploads;
    await query('UPDATE privacy_erasure_upload_cleanup SET next_attempt_at=0 WHERE request_id=(SELECT id FROM data_subject_requests WHERE request_id=$1)',
      [restartRequest.requestId]);
    const recoveryWorker = startErasureUploadCleanupWorker({ intervalMs: 60_000, logger: { error: (...args) => capturedLogs.push(args.join(' ')) } });
    try {
      let recoveredStatus = 'cleanup_pending';
      for (let attempt = 0; attempt < 30 && recoveredStatus !== 'completed'; attempt++) {
        await new Promise(resolve => setTimeout(resolve, 100));
        recoveredStatus = (await readStatus(restartRequest.requestId, restartRequest.statusToken, restartFile)).status;
      }
      assert.equal(recoveredStatus, 'completed', 'a newly started worker recovers the persistent cleanup queue');
      assert.ok(!fs.existsSync(path.join(activeUploads, restartFile)), 'startup recovery removes the owned file before completion');
    } finally { recoveryWorker.stop(); }

    // A storage outage leaves a durable pending row; a later worker invocation
    // recovers it. A hold added after erasure pauses byte deletion until release.
    const heldAfter = await insertAccount('held_after');
    const heldAfterFile = `att_${suffix}_held_after.jpg`;
    await addOwnedUpload(heldAfter.id, heldAfterFile, activeUploads);
    process.env.PERAZIM_UPLOADS_DIR = unavailableUploads;
    const pending = await requestErasure(heldAfter, heldAfterFile);
    assert.equal(pending.response.body.status, 'cleanup_pending');
    assert.equal(pending.response.body.account_disabled, true);
    assert.ok(fs.existsSync(path.join(activeUploads, heldAfterFile)));
    await query(
      `INSERT INTO legal_holds (id,subject_ref,data_category,status,reason_reference,created_at)
       VALUES ($1,$2,'ACCOUNT','ACTIVE','SYNTHETIC_TEST',$3)`,
      [crypto.randomUUID(), heldAfter.id, Date.now()]
    );
    const future = Date.now() + 48 * 60 * 60 * 1000;
    await processPendingUploadCleanups({ now: future });
    const pausedStatus = await readStatus(pending.requestId, pending.statusToken, heldAfterFile);
    assert.equal(pausedStatus.status, 'under_review');
    assert.equal(pausedStatus.account_disabled, true, 'a hold added after erasure does not restore sign-in');
    assert.ok(fs.existsSync(path.join(activeUploads, heldAfterFile)), 'an active hold pauses physical file deletion');

    await query(
      `UPDATE legal_holds SET status='RELEASED',released_at=$2 WHERE subject_ref=$1 AND status='ACTIVE'`,
      [heldAfter.id, future]
    );
    process.env.PERAZIM_UPLOADS_DIR = activeUploads;
    await processPendingUploadCleanups({ now: future + 60 * 60 * 1000 });
    assert.ok(!fs.existsSync(path.join(activeUploads, heldAfterFile)), 'a fresh worker pass resumes cleanup after hold release');
    const afterReleaseStatus = await readStatus(pending.requestId, pending.statusToken, heldAfterFile);
    assert.equal(afterReleaseStatus.status, 'completed');

    // The upload and erasure paths share the account row lock. Whichever wins,
    // the result is either a queued-and-removed owned file or a refused upload.
    const racing = await insertAccount('upload_race');
    const uploadRequest = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==';
    let signalLockReady;
    const lockReady = new Promise(resolve => { signalLockReady = resolve; });
    const releaseBarrier = new Promise(resolve => { releaseHeldAccountLock = resolve; });
    const accountLock = withTransaction(async client => {
      await client.query('SELECT id FROM users WHERE id=$1 FOR UPDATE', [racing.id]);
      signalLockReady();
      await releaseBarrier;
    });
    await lockReady;
    process.env.PERAZIM_UPLOADS_DIR = actualCommunityUploads;
    const uploadPromise = send('POST', '/api/community/media/upload', racing.token, { base64Data: uploadRequest });
    await new Promise(resolve => setTimeout(resolve, 150));
    const raceErasurePromise = requestErasure(racing, 'race-marker-not-a-file');
    await new Promise(resolve => setTimeout(resolve, 150));
    releaseHeldAccountLock();
    const [uploadResult, raceErasure] = await Promise.all([uploadPromise, raceErasurePromise]);
    await accountLock;
    assert.ok([201, 401].includes(uploadResult.status), `racing upload either commits first or is refused (${uploadResult.status})`);
    assert.equal((await query('SELECT COUNT(*)::int AS n FROM community_media WHERE owner_id=$1', [racing.id])).rows[0].n, 0,
      'no owned media row can be added after erasure finishes');
    assert.equal(raceErasure.response.body.status, 'completed');
    if (uploadResult.status === 201) {
      const racedFilename = path.basename(uploadResult.body.mediaUrl);
      createdRaceFiles.add(racedFilename);
      assert.ok(!fs.existsSync(path.join(actualCommunityUploads, racedFilename)), 'an upload that wins the lock is queued and removed');
    }
    assert.ok(!JSON.stringify(raceErasure.response.body).includes('att_'), 'race erasure response does not expose upload filenames');

    // Invalid references and symlinks fail closed without unlinking their target.
    await assert.rejects(() => unlinkOwnedUpload('../outside.jpg', activeUploads), { cleanupCode: 'UNSAFE_FILE_REFERENCE' });
    const target = path.join(activeUploads, `att_${suffix}_symlink_target.jpg`);
    const link = path.join(activeUploads, `att_${suffix}_symlink.jpg`);
    fs.writeFileSync(target, 'synthetic-target', { flag: 'wx', mode: 0o600 });
    fs.symlinkSync(target, link);
    await assert.rejects(() => unlinkOwnedUpload(path.basename(link), activeUploads), { cleanupCode: 'UNSAFE_FILE_REFERENCE' });
    assert.ok(fs.existsSync(target), 'a symlink target is not deleted');

    for (const value of [heldFile, ownerFile, unrelatedFile, heldAfterFile, held.id, owner.phone, owner.name]) {
      assert.ok(!capturedLogs.join('\n').includes(value), `server logs omit private value ${value}`);
    }

    process.stdout.write('PASS: synthetic erasure tests cover legal holds, disabled-session status checks, retry/recovery, scoped file deletion, upload/erasure locking, and safe path handling.\n');
  } finally {
    if (releaseHeldAccountLock) releaseHeldAccountLock();
    if (server) await new Promise(resolve => server.close(resolve));
    await closeDb();
    for (const file of createdRaceFiles) try { fs.unlinkSync(path.join(actualCommunityUploads, file)); } catch (_) {}
    fs.rmSync(tempRoot, { recursive: true, force: true });
    console.log = originalConsoleLog;
    console.error = originalConsoleError;
    if (originalUploadsOverride === undefined) delete process.env.PERAZIM_UPLOADS_DIR;
    else process.env.PERAZIM_UPLOADS_DIR = originalUploadsOverride;
  }
}

run().catch(async error => {
  console.log = originalConsoleLog;
  console.error = originalConsoleError;
  console.error('FAIL: erasure upload cleanup integration test:', error.message);
  try { if (server) await new Promise(resolve => server.close(resolve)); } catch (_) {}
  try { await closeDb(); } catch (_) {}
  for (const file of createdRaceFiles) try { fs.unlinkSync(path.join(actualCommunityUploads, file)); } catch (_) {}
  try { fs.rmSync(tempRoot, { recursive: true, force: true }); } catch (_) {}
  console.log = originalConsoleLog;
  console.error = originalConsoleError;
  if (originalUploadsOverride === undefined) delete process.env.PERAZIM_UPLOADS_DIR;
  else process.env.PERAZIM_UPLOADS_DIR = originalUploadsOverride;
  process.exitCode = 1;
});
