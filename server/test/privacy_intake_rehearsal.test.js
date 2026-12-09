'use strict';

// Private synthetic rehearsal of the real privacy-request HTTP entry point.
// Requires a fresh disposable PostgreSQL database whose name ends in _test.
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const { assertDisposableTestDatabase } = require('./test_database_safety');

process.env.NODE_ENV = 'test';
process.env.JWT_SECRET = process.env.JWT_SECRET || crypto.randomBytes(32).toString('hex');
assertDisposableTestDatabase(process.env.DATABASE_URL);

const { initDb, query, closeDb } = require('../src/db');
const { app } = require('../src/index');
const { signToken } = require('../src/middleware/auth');

const suffix = crypto.randomBytes(6).toString('hex');
let server;
let baseUrl;

async function insertSyntheticMember(label) {
  const id = `privacy_rehearsal_${suffix}_${label}`;
  const phone = `+2547${crypto.randomInt(10_000_000, 99_999_999)}`;
  const name = `Synthetic Privacy ${label}`;
  const now = Date.now();
  await query(
    `INSERT INTO users (id,phone,pin_hash,name,campus_id,role,is_active,created_at,updated_at)
     VALUES ($1,$2,'synthetic-pin-hash',$3,NULL,'MEMBER',TRUE,$4,$4)`,
    [id, phone, name, now]
  );
  return { id, phone, name, role: 'MEMBER', campus_id: null,
    token: signToken({ id, phone, name, role: 'MEMBER', campus_id: null }) };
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
  return { status: response.status, headers: response.headers,
    body: await response.json().catch(() => ({})) };
}

async function submitRequest(member, requestType) {
  const requestId = crypto.randomUUID();
  const statusToken = crypto.randomBytes(32).toString('base64url');
  const response = await send('POST', '/api/privacy/requests', member.token, {
    request_id: requestId, request_type: requestType, status_token: statusToken,
    ...(requestType === 'CORRECTION' ? { correction_fields: { name: `Synthetic ${member.id}` } } : {})
  });
  return { requestId, statusToken, response };
}

async function verifyPendingRightsRequest(member, requestType) {
  const { requestId, statusToken, response } = await submitRequest(member, requestType);
  assert.equal(response.status, 202, `${requestType} is accepted for review`);
  assert.equal(response.body.received, true);
  assert.equal(response.body.status, 'under_review');
  assert.equal(response.body.account_disabled, false);
  assert.equal(response.body.status_token, statusToken);

  const stored = await query(
    `SELECT request_type,status,status_token_hash FROM data_subject_requests WHERE request_id=$1`,
    [requestId]
  );
  assert.equal(stored.rows.length, 1);
  assert.equal(stored.rows[0].request_type, requestType);
  assert.equal(stored.rows[0].status, 'PENDING');
  assert.equal(stored.rows[0].status_token_hash,
    crypto.createHash('sha256').update(statusToken).digest('hex'));
  assert.notEqual(stored.rows[0].status_token_hash, statusToken,
    'the database stores only the status credential hash');

  const event = await query(
    `SELECT event,reason_code FROM data_subject_request_events
      WHERE request_id=(SELECT id FROM data_subject_requests WHERE request_id=$1)`,
    [requestId]
  );
  assert.equal(event.rows.length, 1);
  assert.equal(event.rows[0].event, 'SUBMITTED');

  const status = await send('GET', `/api/privacy/requests/${requestId}`, null, null, statusToken);
  assert.equal(status.status, 200, 'the one-request credential can read its receipt');
  assert.equal(status.headers.get('cache-control'), 'private, no-store');
  assert.equal(status.body.status, 'under_review');
  assert.equal(status.body.request_type, requestType);
  assert.equal((await send('GET', `/api/privacy/requests/${requestId}`, null)).status, 404,
    'status is not disclosed without sign-in or the request credential');
}

async function run() {
  await initDb();
  const identity = (await query(`SELECT current_database() AS database,
    inet_server_addr()::text AS address, inet_server_port() AS port`)).rows[0];
  const dbUrl = new URL(process.env.DATABASE_URL);
  assert.equal(identity.database, decodeURIComponent(dbUrl.pathname.slice(1)));
  assert.match(String(identity.address), /^(127\.|::1$)/,
    'the test database must be local loopback');
  assert.equal(Number(identity.port), Number(dbUrl.port));
  assert.ok(identity.database.endsWith('_test'));
  process.stdout.write(`TEST TARGET VERIFIED: ${identity.database} at ${identity.address}:${identity.port}\n`);

  const accessMember = await insertSyntheticMember('access');
  const correctionMember = await insertSyntheticMember('correction');
  const erasureMember = await insertSyntheticMember('erasure');
  const unrelatedMember = await insertSyntheticMember('unrelated');
  server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  baseUrl = `http://127.0.0.1:${server.address().port}`;

  try {
    await verifyPendingRightsRequest(accessMember, 'ACCESS');
    await verifyPendingRightsRequest(correctionMember, 'CORRECTION');
    for (const member of [accessMember, correctionMember, unrelatedMember]) {
      assert.equal((await query('SELECT is_active FROM users WHERE id=$1', [member.id])).rows[0].is_active,
        true, 'ACCESS and CORRECTION intake does not disable an account');
    }

    await query(
      `INSERT INTO prayers (id,title,content,author_id,author_name,is_anonymous,visibility,
       prayer_count,is_answered,testimony,created_at,updated_at)
       VALUES ($1,'Synthetic request fixture','synthetic content',$2,$3,FALSE,'PRIVATE',0,FALSE,'',$4,$4)`,
      [`privacy_prayer_${suffix}`, erasureMember.id, erasureMember.name, Date.now()]
    );
    const pendingCorrection = await submitRequest(erasureMember, 'CORRECTION');
    assert.equal(pendingCorrection.response.status, 202);
    const { requestId, statusToken, response } = await submitRequest(erasureMember, 'ERASURE');
    assert.equal(response.status, 200, 'erasure without owned uploads completes in the request transaction');
    assert.equal(response.body.status, 'completed');
    assert.equal(response.body.account_disabled, true);
    assert.equal((await query('SELECT COUNT(*)::int AS n FROM prayers WHERE author_id=$1',
      [erasureMember.id])).rows[0].n, 0, 'the synthetic member prayer is removed');
    const erased = (await query('SELECT name,phone,is_active,pin_hash FROM users WHERE id=$1',
      [erasureMember.id])).rows[0];
    assert.equal(erased.name, 'Erased member');
    assert.match(erased.phone, /^erased-/);
    assert.equal(erased.is_active, false);
    assert.notEqual(erased.pin_hash, 'synthetic-pin-hash');
    assert.equal((await query('SELECT COUNT(*)::int AS n FROM privacy_request_correction_proposals WHERE submitted_by=$1',
      [erasureMember.id])).rows[0].n, 0, 'pending correction text is deleted during synthetic account erasure');
    assert.equal((await query('SELECT COUNT(*)::int AS n FROM data_subject_requests WHERE requester_id=$1',
      [erasureMember.id])).rows[0].n, 2, 'request type/status history remains without proposal text');
    assert.equal((await send('GET', '/api/auth/me', erasureMember.token)).status, 401,
      'the erased synthetic account can no longer authenticate');
    const finalStatus = await send('GET', `/api/privacy/requests/${requestId}`, null, null, statusToken);
    assert.equal(finalStatus.status, 200);
    assert.equal(finalStatus.body.status, 'completed');
    assert.equal((await query('SELECT is_active FROM users WHERE id=$1',
      [unrelatedMember.id])).rows[0].is_active, true, 'an unrelated synthetic account remains untouched');

    process.stdout.write('PASS: ACCESS/CORRECTION intake and status receipts; synthetic ERASURE fulfillment and account disablement.\n');
  } finally {
    await new Promise(resolve => server.close(resolve));
    await closeDb();
  }
}

run().catch(async error => {
  console.error('FAIL: synthetic privacy intake rehearsal:', error.message);
  try { if (server) await new Promise(resolve => server.close(resolve)); } catch (_) {}
  try { await closeDb(); } catch (_) {}
  process.exit(1);
});
