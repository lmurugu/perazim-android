'use strict';

const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const { assertDisposableTestDatabase } = require('./test_database_safety');
const { ACKNOWLEDGEMENT_TEXT, hashContent } = require('../src/phase-b/privacyNotice');

process.env.NODE_ENV = 'test';
process.env.PERAZIM_PILOT_INVITES_ENABLED = 'true';
process.env.JWT_SECRET = process.env.JWT_SECRET || crypto.randomBytes(32).toString('hex');

async function main() {
  assertDisposableTestDatabase(process.env.DATABASE_URL);
  const { app } = require('../src/index');
  const { initDb, query, closeDb, withTransaction } = require('../src/db');
  const { createInvitation, redeemInvitation } = require('../src/pilotRegistration');
  const { hashToken, signToken } = require('../src/middleware/auth');

  process.env.NODE_ENV = 'production';
  process.env.PERAZIM_PILOT_INVITES_ENABLED = 'true';
  const noDatabaseServer = app.listen(0, '127.0.0.1');
  await new Promise(resolve => noDatabaseServer.once('listening', resolve));
  const noDatabaseResponse = await fetch(`http://127.0.0.1:${noDatabaseServer.address().port}/api/auth/register`, {
    method: 'POST', headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ phone: '+254711000098', pin: '654321', name: 'Synthetic Closed Test',
      age_confirmed: true, invite_code: crypto.randomBytes(16).toString('hex') })
  });
  const noDatabaseBody = await noDatabaseResponse.json();
  await new Promise(resolve => noDatabaseServer.close(resolve));
  assert.equal(noDatabaseResponse.status, 503, 'production registration remains closed when PostgreSQL is unavailable');
  assert.equal(noDatabaseBody.code, 'REGISTRATION_CLOSED');
  process.stdout.write('PASS: production signup fails closed when PostgreSQL is unavailable.\n');

  process.env.NODE_ENV = 'test';
  process.env.PERAZIM_PILOT_INVITES_ENABLED = 'true';
  await initDb();
  const identity = (await query(`SELECT current_database() AS database,
    inet_server_addr()::text AS address, inet_server_port() AS port`)).rows[0];
  const target = new URL(process.env.DATABASE_URL);
  assert.equal(identity.database, decodeURIComponent(target.pathname.slice(1)));
  assert.ok(identity.database.endsWith('_test'));
  const socketHost = target.searchParams.get('host');
  if (socketHost) {
    assert.ok(path.resolve(socketHost).startsWith('/tmp/perazim-invite-'), 'Unix socket must be inside the owned disposable test directory');
    assert.equal(identity.address, null, 'test database connection uses its private Unix socket');
    assert.equal(identity.port, null, 'Unix socket connection has no TCP port');
  } else {
    assert.match(target.hostname, /^(127\.|\[?::1\]?$)/, 'test database URL must use loopback');
    assert.match(String(identity.address), /^(127\.|::1$)/);
    assert.equal(Number(identity.port), Number(target.port));
  }
  process.stdout.write(`SYNTHETIC TEST TARGET VERIFIED: ${identity.database} local-only\n`);

  const fixtureName = 'privacy-notice-pilot-rehearsal.test-fixture.md';
  const fixtureContent = fs.readFileSync(path.join(__dirname, '..', fixtureName), 'utf8');
  const fixtureHash = hashContent(fixtureContent);
  const fixtureVersion = 'TEST-PILOT-REHEARSAL-1';
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  const call = async (method, route, body, headers = {}) => {
    const response = await fetch(base + route, {
      method,
      headers: { 'content-type': 'application/json', ...headers },
      body: body ? JSON.stringify(body) : undefined
    });
    return { status: response.status, body: await response.json().catch(() => ({})), headers: response.headers };
  };
  const bodyFor = (phone, code, acknowledged = true) => ({
    phone, pin: '654321', name: 'Synthetic Invite Test', campus_id: 'campus_embu',
    age_confirmed: true, invite_code: code,
    ...(acknowledged ? {
      privacy_notice_version: fixtureVersion,
      privacy_notice_hash: fixtureHash,
      privacy_notice_acknowledged: true
    } : {})
  });

  try {
    process.env.NODE_ENV = 'production';
    delete process.env.PERAZIM_PILOT_INVITES_ENABLED;
    const closed = await call('POST', '/api/auth/register', bodyFor('+254711000100', crypto.randomBytes(16).toString('hex')));
    assert.equal(closed.status, 503, 'production signup remains closed unless invite mode is explicitly enabled');
    assert.equal(closed.body.code, 'REGISTRATION_CLOSED');
    process.env.NODE_ENV = 'test';
    process.env.PERAZIM_PILOT_INVITES_ENABLED = 'true';

    await query('UPDATE privacy_notice_versions SET is_active=FALSE WHERE is_active=TRUE');
    await query("UPDATE privacy_notice_versions SET is_active=TRUE WHERE version='0.2' AND publication_status='DRAFT'");
    const draftNotice = await call('POST', '/api/auth/register', bodyFor('+254711000102', crypto.randomBytes(16).toString('hex')));
    assert.equal(draftNotice.status, 503, 'an active draft notice cannot authorize registration');

    await query('UPDATE privacy_notice_versions SET is_active=FALSE WHERE is_active=TRUE');
    const now = Date.now();
    await query(`INSERT INTO privacy_notice_versions
      (version,content_hash,document_path,publication_status,effective_at,is_active,created_at)
      VALUES ($1,$2,$3,'PUBLISHED',$4,TRUE,$4)`,
    [fixtureVersion, fixtureHash, fixtureName, now - 1000]);

    const uninvited = await call('POST', '/api/auth/register', bodyFor('+254711000103', crypto.randomBytes(16).toString('hex')));
    assert.equal(uninvited.status, 403, 'an unissued code cannot register');
    assert.equal(uninvited.body.code, 'INVITATION_REQUIRED');

    const adminId = 'synthetic_invite_admin';
    const admin = { id: adminId, phone: '+254711000099', name: 'Synthetic Invite Admin', role: 'ADMIN', campus_id: 'campus_embu' };
    await query(`INSERT INTO users (id,phone,pin_hash,name,campus_id,role,is_active,created_at,updated_at)
      VALUES ($1,$2,'synthetic-hash',$3,'campus_embu','ADMIN',TRUE,$4,$4)`, [adminId, admin.phone, admin.name, Date.now()]);
    await query(`INSERT INTO privacy_notice_acknowledgements
      (user_id,notice_version,content_hash,presented_at,acknowledged_at,acknowledgement_text,client_platform)
      VALUES ($1,$2,$3,$4,$4,'SYNTHETIC_TEST','android')`, [adminId, fixtureVersion, fixtureHash, Date.now()]);
    await query(`INSERT INTO admin_security (user_id,totp_secret_cipher,security_version,auth_not_before,created_at)
      VALUES ($1,'SYNTHETIC_TEST',1,0,$2)`, [adminId, Date.now()]);
    await query(`INSERT INTO pilot_bootstrap (singleton,user_id,approval_ref,created_at)
      VALUES (TRUE,$1,'SYNTHETIC_TEST',$2)`, [adminId, Date.now()]);
    const authToken = signToken(admin);
    const privilegedToken = crypto.randomBytes(32).toString('hex');
    await query(`INSERT INTO privileged_sessions (token_hash,user_id,security_version,auth_token_hash,expires_at,created_at)
      VALUES ($1,$2,1,$3,$4,$5)`, [hashToken(privilegedToken), adminId, hashToken(authToken), Date.now() + 60000, Date.now()]);

    const noStepUp = await call('POST', '/api/auth/invitations', { phone: '+254711000104' }, { authorization: `Bearer ${authToken}` });
    assert.equal(noStepUp.status, 401, 'invitation issuance requires a fresh privileged session');
    const noPermission = await call('POST', '/api/auth/invitations', { phone: '+254711000104' }, {
      authorization: `Bearer ${authToken}`, 'X-Privileged-Session': privilegedToken
    });
    assert.equal(noPermission.status, 403, 'invitation issuance requires its specific admin capability');
    await query(`INSERT INTO user_permissions
      (id,user_id,permission_code,scope,granted_by,granted_at,effective_at)
      VALUES ($1,$2,'registration.invite.issue','global',$2,$3,$3)`, [crypto.randomUUID(), adminId, Date.now()]);
    const issued = await call('POST', '/api/auth/invitations', { phone: '+254711000105', lifetime_days: 7 }, {
      authorization: `Bearer ${authToken}`, 'X-Privileged-Session': privilegedToken
    });
    assert.equal(issued.status, 201, 'a permitted stepped-up synthetic admin can issue a phone-bound invitation');
    assert.equal(issued.headers.get('cache-control'), 'private, no-store');
    assert.match(issued.body.invitation_code, /^[0-9a-f]{32}$/);

    const wrongPhone = await call('POST', '/api/auth/register', bodyFor('+254711000106', issued.body.invitation_code));
    assert.equal(wrongPhone.status, 403, 'an invitation cannot be used by another phone');
    const missingAck = await call('POST', '/api/auth/register', bodyFor('+254711000105', issued.body.invitation_code, false));
    assert.equal(missingAck.status, 428, 'the published-notice acknowledgement remains required');
    const invited = await call('POST', '/api/auth/register', bodyFor('+254711000105', issued.body.invitation_code));
    assert.equal(invited.status, 201, 'the invited synthetic account can register after acknowledging the test notice');

    const reuse = await call('POST', '/api/auth/register', bodyFor('+254711000105', issued.body.invitation_code));
    assert.equal(reuse.status, 403, 'the invitation is single-use');
    const expired = await withTransaction(client => createInvitation(client, '+254711000107', Date.now() - 1000));
    const expiredAttempt = await call('POST', '/api/auth/register', bodyFor('+254711000107', expired.code));
    assert.equal(expiredAttempt.status, 403, 'expired invitations are refused');

    const duplicateInvite = await withTransaction(client => createInvitation(client, '+254711000105', Date.now() + 86400000));
    const duplicateAccount = await call('POST', '/api/auth/register', bodyFor('+254711000105', duplicateInvite.code));
    assert.equal(duplicateAccount.status, 409, 'an invitation cannot create a duplicate account');
    assert.equal(await withTransaction(client => redeemInvitation(client, duplicateInvite.code, '+254711000105')),
      true, 'a failed duplicate-account transaction does not consume its invitation');

    process.env.NODE_ENV = 'production';
    delete process.env.PERAZIM_PILOT_INVITES_ENABLED;
    const existingLogin = await call('POST', '/api/auth/login', { phone: '+254711000105', pin: '654321' });
    assert.equal(existingLogin.status, 200, 'existing synthetic account login remains available while new signup is closed');
    assert.ok(existingLogin.body.token);
    const recordedAck = await query(`SELECT notice_version,content_hash,acknowledgement_text
      FROM privacy_notice_acknowledgements WHERE user_id=$1`, [invited.body.user.id]);
    assert.equal(recordedAck.rows.length, 1);
    assert.equal(recordedAck.rows[0].notice_version, fixtureVersion);
    assert.equal(recordedAck.rows[0].content_hash, fixtureHash);
    assert.equal(recordedAck.rows[0].acknowledgement_text, ACKNOWLEDGEMENT_TEXT);
    process.stdout.write('PASS: default-closed production signup; published-notice gate; stepped-up, permissioned invite issuance; phone binding, one-use and expiry; duplicate rollback; existing-account login. Synthetic data only.\n');
  } finally {
    await new Promise(resolve => server.close(resolve));
    await closeDb();
  }
}

main().catch(error => {
  console.error('FAIL: synthetic pilot registration invite test:', error.message);
  process.exit(1);
});
