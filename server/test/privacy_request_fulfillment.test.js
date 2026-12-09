'use strict';

// Synthetic-only rehearsal of the self-service request receipt and protected
// privacy-review/fulfillment routes. Requires a fresh local database ending _test.
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const { assertDisposableTestDatabase } = require('./test_database_safety');

process.env.NODE_ENV = 'test';
process.env.PHASE_B_SYNTHETIC = 'true';
process.env.JWT_SECRET = process.env.JWT_SECRET || crypto.randomBytes(32).toString('hex');
assertDisposableTestDatabase(process.env.DATABASE_URL);

const { initDb, query, closeDb } = require('../src/db');
const { app } = require('../src/index');
const { signToken } = require('../src/middleware/auth');

const suffix = crypto.randomBytes(6).toString('hex');
let server;
let baseUrl;

function tokenFor(user) {
  return signToken({ id: user.id, phone: user.phone, name: user.name, role: user.role, campus_id: user.campus_id });
}

async function insertUser(label, role = 'MEMBER') {
  const id = `privacy_fulfillment_${suffix}_${label}`;
  const phone = `+2547${crypto.randomInt(10_000_000, 99_999_999)}`;
  const name = `Synthetic ${label}`;
  const now = Date.now();
  await query(
    `INSERT INTO users (id,phone,pin_hash,name,campus_id,role,is_active,created_at,updated_at)
     VALUES ($1,$2,'synthetic-pin-never-export',$3,NULL,$4,TRUE,$5,$5)`, [id, phone, name, role, now]
  );
  const user = { id, phone, name, role, campus_id: null };
  user.token = tokenFor(user);
  return user;
}

async function send(method, route, token = null, body = null, privileged = null, statusToken = null) {
  const response = await fetch(baseUrl + route, {
    method,
    headers: {
      ...(token ? { authorization: `Bearer ${token}` } : {}),
      ...(body ? { 'content-type': 'application/json' } : {}),
      ...(privileged ? { 'x-privileged-session': privileged } : {}),
      ...(statusToken ? { 'x-request-status-token': statusToken } : {})
    },
    body: body ? JSON.stringify(body) : undefined
  });
  return { status: response.status, headers: response.headers,
    body: await response.json().catch(() => ({})) };
}

async function submit(subject, requestType, statusToken, correctionFields = undefined) {
  const requestId = crypto.randomUUID();
  const response = await send('POST', '/api/privacy/requests', subject.token, {
    request_id: requestId, request_type: requestType, status_token: statusToken,
    ...(correctionFields ? { correction_fields: correctionFields } : {})
  });
  return { requestId, statusToken, response };
}

async function run() {
  await initDb();
  const target = (await query(`SELECT current_database() AS database,
    inet_server_addr()::text AS address, inet_server_port() AS port`)).rows[0];
  const dbUrl = new URL(process.env.DATABASE_URL);
  assert.equal(target.database, decodeURIComponent(dbUrl.pathname.slice(1)));
  assert.match(String(target.address), /^(127\.|::1$)/);
  assert.equal(Number(target.port), Number(dbUrl.port));
  assert.ok(target.database.endsWith('_test'));
  process.stdout.write(`TEST TARGET VERIFIED: ${target.database} at ${target.address}:${target.port}\n`);

  const reviewer = await insertUser('reviewer', 'ADMIN');
  const subject = await insertUser('subject');
  const unrelated = await insertUser('unrelated');
  const stranger = await insertUser('stranger');
  const now = Date.now();
  const stepUpToken = `synthetic-step-up-${suffix}`;
  await query(`INSERT INTO admin_security (user_id,totp_secret_cipher,security_version,auth_not_before,created_at)
    VALUES ($1,'synthetic-ciphertext-never-used',7,0,$2)`, [reviewer.id, now]);
  await query(`INSERT INTO pilot_bootstrap (singleton,user_id,approval_ref,created_at)
    VALUES (TRUE,$1,$2,$3)`, [reviewer.id, `SYNTHETIC_PRIVACY_REVIEW_${suffix}`, now]);
  await query(`INSERT INTO user_permissions
    (id,user_id,permission_code,scope,granted_by,granted_at,effective_at)
    VALUES ($1,$2,'privacy.requests.review','global',$2,$3,$3)`, [crypto.randomUUID(), reviewer.id, now]);
  const hash = value => crypto.createHash('sha256').update(value).digest('hex');
  await query(`INSERT INTO privileged_sessions
    (token_hash,user_id,security_version,auth_token_hash,expires_at,created_at)
    VALUES ($1,$2,7,$3,$4,$5)`, [hash(stepUpToken), reviewer.id, hash(reviewer.token), now + 60_000, now]);

  server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  baseUrl = `http://127.0.0.1:${server.address().port}`;
  try {
    assert.equal((await send('GET', '/api/privacy/review/requests', reviewer.token)).status, 401,
      'privacy reviewer routes require fresh step-up');
    assert.equal((await send('GET', '/api/privacy/review/requests', stranger.token, null, stepUpToken)).status, 403,
      'ordinary users cannot use privacy reviewer routes');

    const accessToken = crypto.randomBytes(32).toString('base64url');
    const access = await submit(subject, 'ACCESS', accessToken);
    assert.equal(access.response.status, 202);
    assert.equal(access.response.body.status, 'under_review');
    assert.equal((await send('GET', '/api/privacy/requests/' + access.requestId + '/access-export', null, null, null, accessToken)).status, 404,
      'an export is unavailable before review is complete');

    const postId = `privacy_owned_${suffix}`;
    const otherPostId = `privacy_other_${suffix}`;
    await query(`INSERT INTO community_posts
      (id,author_id,author_name,type,title,content,created_at,updated_at)
      VALUES ($1,$2,$3,'GENERAL','Synthetic owned post','Synthetic owned content',$4,$4),
             ($5,$6,$7,'GENERAL','Synthetic other post','Unrelated private fixture',$4,$4)`,
      [postId, subject.id, subject.name, now, otherPostId, unrelated.id, unrelated.name]);
    await query(`INSERT INTO post_comments (id,post_id,author_id,author_name,content,created_at)
      VALUES ($1,$2,$3,$4,'Synthetic authored comment',$5)`, [`comment_${suffix}`, postId, subject.id, subject.name, now]);
    await query(`INSERT INTO prayers
      (id,title,content,author_id,author_name,is_anonymous,visibility,prayer_count,is_answered,testimony,created_at,updated_at)
      VALUES ($1,'Synthetic authored prayer','Synthetic prayer text',$2,$3,FALSE,'PRIVATE',0,FALSE,'',$4,$4),
             ($5,'Unrelated prayer','Other synthetic prayer',$6,$7,FALSE,'PRIVATE',0,FALSE,'',$4,$4)`,
      [`prayer_${suffix}`, subject.id, subject.name, now, `other_prayer_${suffix}`, unrelated.id, unrelated.name]);
    await query(`INSERT INTO messages (id,conversation_id,sender_id,receiver_id,content,status,created_at)
      VALUES ($1,$2,$3,$4,'Synthetic secret message excluded from export','DELIVERED',$5)`,
      [`message_${suffix}`, `conversation_${suffix}`, subject.id, unrelated.id, now]);

    assert.equal((await send('POST', `/api/privacy/review/requests/${access.requestId}/assign`, reviewer.token, null, stepUpToken)).status, 200);
    assert.equal((await send('POST', `/api/privacy/review/requests/${access.requestId}/verify`, reviewer.token,
      { method_code: 'SYNTHETIC_MINIMUM_ID_CHECK' }, stepUpToken)).body.code, 'VERIFICATION_METHOD_UNAVAILABLE',
      'an unapproved verification method fails closed');
    await query(`INSERT INTO privacy_verification_methods (code,description,approval_reference,active,created_at)
      VALUES ('SYNTHETIC_MINIMUM_ID_CHECK','Synthetic fixture only','SYNTHETIC_TEST_ONLY',TRUE,$1)`, [now]);
    const verifiedAccess = await send('POST', `/api/privacy/review/requests/${access.requestId}/verify`, reviewer.token,
      { method_code: 'SYNTHETIC_MINIMUM_ID_CHECK' }, stepUpToken);
    assert.equal(verifiedAccess.status, 200);
    const completedAccess = await send('POST', `/api/privacy/review/requests/${access.requestId}/access/complete`, reviewer.token,
      { decision_reference: `SYNTHETIC_ACCESS_${suffix}`, reason_code: 'ACCESS_SCOPE_REVIEWED' }, stepUpToken);
    assert.equal(completedAccess.status, 200);
    assert.equal(completedAccess.body.fulfillment_scope, 'APP_ACCOUNT_FIRST_PARTY_V1');

    const wrongToken = await send('GET', `/api/privacy/requests/${access.requestId}/access-export`, null, null, null,
      crypto.randomBytes(32).toString('base64url'));
    assert.equal(wrongToken.status, 404, 'unrelated status capabilities cannot read the export');
    const exported = await send('GET', `/api/privacy/requests/${access.requestId}/access-export`, null, null, null, accessToken);
    assert.equal(exported.status, 200);
    assert.equal(exported.headers.get('cache-control'), 'private, no-store');
    assert.equal(exported.body.complete_account_copy, false, 'the limited scope is not represented as a complete account copy');
    assert.equal(exported.body.account.id, subject.id);
    assert.equal(exported.body.account.phone, subject.phone);
    assert.equal('pin_hash' in exported.body.account, false);
    assert.deepEqual(exported.body.authored_posts.map(row => row.id), [postId]);
    assert.deepEqual(exported.body.authored_comments.map(row => row.content), ['Synthetic authored comment']);
    assert.deepEqual(exported.body.authored_prayers.map(row => row.id), [`prayer_${suffix}`]);
    assert.match(JSON.stringify(exported.body), /private messages/);
    assert.doesNotMatch(JSON.stringify(exported.body), /Synthetic secret message|Unrelated private fixture|other_prayer/);

    const correctionToken = crypto.randomBytes(32).toString('base64url');
    const invalidCorrection = await submit(subject, 'CORRECTION', crypto.randomBytes(32).toString('base64url'),
      { name: 'Unsafe field', role: 'ADMIN' });
    assert.equal(invalidCorrection.response.status, 400, 'role, phone, membership and other non-profile fields are not correctable here');
    const correction = await submit(subject, 'CORRECTION', correctionToken,
      { name: 'Synthetic Corrected Name', campus_id: 'campus_embu', bio: 'Synthetic corrected bio' });
    assert.equal(correction.response.status, 202);
    await assert.rejects(() => query(`UPDATE privacy_request_correction_proposals SET proposed_fields='{}'::jsonb
      WHERE request_id=(SELECT id FROM data_subject_requests WHERE request_id=$1)`, [correction.requestId]),
      /append-only privacy request evidence/, 'proposal content cannot be rewritten while under review');
    assert.equal((await send('POST', `/api/privacy/review/requests/${correction.requestId}/assign`, reviewer.token, null, stepUpToken)).status, 200);
    assert.equal((await send('POST', `/api/privacy/review/requests/${correction.requestId}/verify`, reviewer.token,
      { method_code: 'SYNTHETIC_MINIMUM_ID_CHECK' }, stepUpToken)).status, 200);
    const corrected = await send('POST', `/api/privacy/review/requests/${correction.requestId}/correction/complete`, reviewer.token,
      { decision_reference: `SYNTHETIC_QUALIFIED_REVIEW_${suffix}`, reason_code: 'CORRECTION_APPROVED' }, stepUpToken);
    assert.equal(corrected.status, 200);
    assert.deepEqual(corrected.body.fields_applied, ['bio', 'campus_id', 'name']);
    const accountAfterCorrection = (await query('SELECT name,campus_id,bio,role,phone,pin_hash FROM users WHERE id=$1', [subject.id])).rows[0];
    assert.equal(accountAfterCorrection.name, 'Synthetic Corrected Name');
    assert.equal(accountAfterCorrection.campus_id, 'campus_embu');
    assert.equal(accountAfterCorrection.bio, 'Synthetic corrected bio');
    assert.equal(accountAfterCorrection.role, 'MEMBER');
    assert.equal(accountAfterCorrection.phone, subject.phone);
    assert.equal(accountAfterCorrection.pin_hash, 'synthetic-pin-never-export');
    assert.equal((await query(`SELECT count(*)::int AS count FROM privacy_request_correction_proposals
      WHERE request_id=(SELECT id FROM data_subject_requests WHERE request_id=$1)`, [correction.requestId])).rows[0].count, 0,
      'approved proposal text is purged after the correction is applied');
    const appliedEvidence = (await query(`SELECT event,payload_hash FROM privacy_request_work_events
      WHERE request_id=(SELECT id FROM data_subject_requests WHERE request_id=$1) AND event='CORRECTION_APPLIED'`,
      [correction.requestId])).rows[0];
    assert.match(appliedEvidence.payload_hash, /^[0-9a-f]{64}$/,
      'append-only evidence retains a hash without retaining proposed profile text');

    const rejectedCorrection = await submit(subject, 'CORRECTION', crypto.randomBytes(32).toString('base64url'),
      { bio: 'Synthetic rejected proposal' });
    assert.equal(rejectedCorrection.response.status, 202);
    assert.equal((await send('POST', `/api/privacy/review/requests/${rejectedCorrection.requestId}/assign`, reviewer.token, null, stepUpToken)).status, 200);
    const rejected = await send('POST', `/api/privacy/review/requests/${rejectedCorrection.requestId}/reject`, reviewer.token,
      { decision_reference: `SYNTHETIC_REJECTED_REVIEW_${suffix}`, reason_code: 'CORRECTION_UNSUPPORTED' }, stepUpToken);
    assert.equal(rejected.status, 200);
    assert.equal(rejected.body.status, 'rejected');
    assert.equal((await query(`SELECT count(*)::int AS count FROM privacy_request_correction_proposals
      WHERE request_id=(SELECT id FROM data_subject_requests WHERE request_id=$1)`, [rejectedCorrection.requestId])).rows[0].count, 0,
      'rejected proposal text is purged after its decision');

    assert.equal((await query(`SELECT count(*)::int AS count FROM privacy_request_work_events
      WHERE request_id=(SELECT id FROM data_subject_requests WHERE request_id=$1)`, [access.requestId])).rows[0].count, 4,
      'assignment, identity verification, fulfillment and download are auditable');
    await assert.rejects(() => query(`DELETE FROM privacy_request_work_events
      WHERE request_id=(SELECT id FROM data_subject_requests WHERE request_id=$1)`, [access.requestId]),
      /append-only privacy request evidence/);
    assert.equal((await query('SELECT is_active FROM users WHERE id=$1', [unrelated.id])).rows[0].is_active, true);
    process.stdout.write('PASS: invitation-independent rights flow; reviewer step-up/capability; no-method fail-closed; scoped ACCESS export; allowlisted CORRECTION; append-only synthetic evidence.\n');
  } finally {
    await new Promise(resolve => server.close(resolve));
    await closeDb();
  }
}

run().catch(async error => {
  console.error('FAIL: synthetic privacy request fulfillment:', error.message);
  try { if (server) await new Promise(resolve => server.close(resolve)); } catch (_) {}
  try { await closeDb(); } catch (_) {}
  process.exit(1);
});
