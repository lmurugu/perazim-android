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
  const { retentionDryRun } = require('../src/phase-b/data01Governance');
  const {
    INVITATION_CLEANUP_INTERVAL_MS, createInvitation, redeemInvitation, startPilotInvitationCleanupWorker
  } = require('../src/pilotRegistration');
  const { hashToken, signToken } = require('../src/middleware/auth');
  await initDb();
  const identity = (await query(`SELECT current_database() AS database,
    inet_server_addr()::text AS address, inet_server_port() AS port`)).rows[0];
  const requestedDatabaseUrl = new URL(process.env.DATABASE_URL);
  const requestedDatabase = decodeURIComponent(requestedDatabaseUrl.pathname.slice(1));
  assert.equal(identity.database, requestedDatabase, 'the rehearsal uses only its explicitly selected database');
  assert.match(String(identity.address), /^(127\.|::1$)/, 'the rehearsal database is loopback-only');
  assert.equal(Number(identity.port), Number(requestedDatabaseUrl.port), 'the rehearsal uses the explicit local test port');
  assert.ok(identity.database.endsWith('_test'), 'the rehearsal database name is explicitly disposable');
  process.stdout.write(`TEST TARGET VERIFIED: ${identity.database} at ${identity.address}:${identity.port}\n`);
  const proposedRules = await query(`SELECT rule_key,status,duration_days,approval_reference
    FROM retention_rules WHERE policy_version='PILOT-RETENTION-2026-12-DRAFT-1' ORDER BY rule_key`);
  assert.equal(proposedRules.rows.length, 5, 'the proposed pilot schedule is stored as five configurable draft rules');
  assert.ok(proposedRules.rows.every(row => row.status === 'DRAFT' && row.approval_reference === null),
    'retention proposals remain explicitly unapproved');
  const targetByKey = new Map(proposedRules.rows.map(row => [row.rule_key, row]));
  assert.equal(targetByKey.get('PILOT_ACTIVE_ACCOUNT_CONTENT')?.duration_days, null,
    'active account content has no synthetic age-based deletion period');
  assert.equal(Number(targetByKey.get('PILOT_INVITATION_HASHES')?.duration_days), 15,
    'the invitation hash cleanup target reflects the fourteen-day maximum plus one-day cleanup window');
  assert.equal(Number(targetByKey.get('PILOT_OPERATIONAL_LOGS')?.duration_days), 30,
    'the thirty-day log target is used only in the synthetic rehearsal');
  assert.equal(Number(targetByKey.get('PILOT_PRIVACY_EVIDENCE')?.duration_days), 365,
    'the 365-day privacy-evidence target is used only in the synthetic rehearsal');
  assert.equal(Number(targetByKey.get('PILOT_BACKUPS')?.duration_days), 30,
    'the thirty-day backup target is used only in the synthetic rehearsal');
  const dryRun = retentionDryRun({
    fixtures: proposedRules.rows.map(row => ({
      subject_ref: 'synthetic:pilot-retention', rule_key: row.rule_key, trigger_at: 1
    })),
    rules: proposedRules.rows.map(row => ({ ...row, trigger_definition: 'SYNTHETIC_TRIGGER', review_due_at: null })),
    holds: [], now: Date.now()
  });
  assert.equal(dryRun.length, 5, 'all five retention targets are rehearsed with synthetic fixtures');
  assert.ok(dryRun.every(row => row.proposed_outcome === 'NOT_EXECUTABLE'),
    'draft retention proposals cannot authorize disposal, even for old synthetic fixtures');
  const noticeContent = fs.readFileSync(path.join(__dirname, '../privacy-notice-pilot-rehearsal.test-fixture.md'), 'utf8');
  const noticeHash = hashContent(noticeContent);
  const noticeVersion = 'TEST-PILOT-REHEARSAL-1';
  const noticeDocumentPath = 'privacy-notice-pilot-rehearsal.test-fixture.md';
  const active = { version: noticeVersion, content_hash: noticeHash };

  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const base = 'http://127.0.0.1:' + server.address().port;
  const call = async (method, route, body, headers = {}) => {
    const response = await fetch(base + route, {
      method,
      headers: { 'content-type': 'application/json', ...headers },
      body: body ? JSON.stringify(body) : undefined
    });
    return { status: response.status, headers: response.headers, body: await response.json().catch(() => ({})) };
  };
  const registration = (phone, inviteCode, includeNotice = true) => ({
    phone, pin: '654321', name: 'Synthetic Invite Test', campus_id: 'campus_embu',
    age_confirmed: true, invite_code: inviteCode,
    ...(includeNotice ? {
      privacy_notice_version: active.version,
      privacy_notice_hash: active.content_hash,
      privacy_notice_acknowledged: true
    } : {})
  });

  try {
    // The migrations seed only the immutable DRAFT v0.2 row. Exercise the
    // release routes against no active notice, then a test-only document.
    await query('UPDATE privacy_notice_versions SET is_active=FALSE WHERE is_active=TRUE');
    const noActiveNotice = await call('GET', '/api/privacy/notice/current');
    assert.equal(noActiveNotice.status, 503, 'a missing active notice is not served');
    const signupWithoutNotice = await call('POST', '/api/auth/register',
      registration('+254711000110', crypto.randomBytes(16).toString('hex')));
    assert.equal(signupWithoutNotice.status, 503, 'signup fails closed when no active notice exists');

    await query("UPDATE privacy_notice_versions SET is_active=TRUE WHERE version='0.2' AND publication_status='DRAFT'");
    const draftNotice = await call('GET', '/api/privacy/notice/current');
    assert.equal(draftNotice.status, 503, 'the pinned v0.2 DRAFT is not served as an approved notice');
    const signupWithDraftNotice = await call('POST', '/api/auth/register',
      registration('+254711000111', crypto.randomBytes(16).toString('hex')));
    assert.equal(signupWithDraftNotice.status, 503, 'signup fails closed while only the DRAFT notice is active');

    await query('UPDATE privacy_notice_versions SET is_active=FALSE WHERE is_active=TRUE');
    const now = Date.now();
    await query(`INSERT INTO privacy_notice_versions
      (version,content_hash,document_path,publication_status,effective_at,is_active,created_at)
      VALUES ($1,$2,$3,'PUBLISHED',$4,TRUE,$4)`,
    [noticeVersion, '0'.repeat(64), noticeDocumentPath, now - 1000]);
    const mismatchedNotice = await call('GET', '/api/privacy/notice/current');
    assert.equal(mismatchedNotice.status, 503, 'a published row with a mismatched document hash is not served');
    assert.ok(!JSON.stringify(mismatchedNotice.body).includes(noticeContent), 'mismatched notice content is not exposed');
    const signupWithMismatchedNotice = await call('POST', '/api/auth/register',
      registration('+254711000112', crypto.randomBytes(16).toString('hex')));
    assert.equal(signupWithMismatchedNotice.status, 503, 'signup fails closed when the active document hash mismatches');

    await query('UPDATE privacy_notice_versions SET content_hash=$2 WHERE version=$1', [noticeVersion, noticeHash]);
    const servedNotice = await call('GET', '/api/privacy/notice/current');
    assert.equal(servedNotice.status, 200, 'the matching synthetic test notice can be served');
    assert.equal(servedNotice.body.version, noticeVersion);
    assert.equal(servedNotice.body.sha256, noticeHash);
    assert.equal(servedNotice.body.content, noticeContent);

    const uninvited = await call('POST', '/api/auth/register',
      registration('+254711000113', crypto.randomBytes(16).toString('hex')));
    assert.equal(uninvited.status, 403, 'signup without an issued phone-bound invitation is refused');
    assert.equal(uninvited.body.code, 'INVITATION_REQUIRED');

    const adminId = 'synthetic_invite_admin';
    const adminPhone = '+254711000099';
    await query("INSERT INTO users (id, phone, pin_hash, name, campus_id, role, is_active, created_at, updated_at) " +
      "VALUES ($1, $2, 'synthetic-hash', 'Synthetic Invite Admin', 'campus_embu', 'ADMIN', TRUE, $3, $3)",
      [adminId, adminPhone, Date.now()]);
    await query("INSERT INTO privacy_notice_acknowledgements " +
      "(user_id, notice_version, content_hash, presented_at, acknowledged_at, acknowledgement_text, client_platform) " +
      "VALUES ($1, $2, $3, $4, $4, 'SYNTHETIC_TEST', 'android')",
      [adminId, active.version, active.content_hash, Date.now()]);
    await query("INSERT INTO admin_security (user_id, totp_secret_cipher, security_version, auth_not_before, created_at) " +
      "VALUES ($1, 'SYNTHETIC_TEST', 1, 0, $2)", [adminId, Date.now()]);
    await query("INSERT INTO pilot_bootstrap (singleton, user_id, approval_ref, created_at) " +
      "VALUES (TRUE, $1, 'SYNTHETIC_TEST', $2)", [adminId, Date.now()]);
    await query("INSERT INTO user_permissions (id, user_id, permission_code, scope, granted_by, granted_at, effective_at) " +
      "VALUES ($1, $2, 'registration.invite.issue', 'global', $2, $3, $3)",
      [crypto.randomUUID(), adminId, Date.now()]);
    const admin = { id: adminId, phone: adminPhone, name: 'Synthetic Invite Admin', role: 'ADMIN', campus_id: 'campus_embu' };
    const authToken = signToken(admin);
    const privilegedToken = crypto.randomBytes(32).toString('hex');
    await query("INSERT INTO privileged_sessions " +
      "(token_hash, user_id, security_version, auth_token_hash, expires_at, created_at) " +
      "VALUES ($1, $2, 1, $3, $4, $5)",
      [hashToken(privilegedToken), adminId, hashToken(authToken), Date.now() + 60000, Date.now()]);

    const issuedResponse = await call('POST', '/api/auth/invitations',
      { phone: '+254711000102', lifetime_days: 1 },
      { authorization: 'Bearer ' + authToken, 'X-Privileged-Session': privilegedToken });
    assert.equal(issuedResponse.status, 201, 'a synthetic stepped-up admin can issue an invitation');
    assert.match(issuedResponse.headers.get('cache-control') || '', /private.*no-store/);
    assert.equal(issuedResponse.headers.get('pragma'), 'no-cache', 'one-time invitation responses discourage intermediary caching');
    assert.match(issuedResponse.body.invitation_code, /^[0-9a-f]{32}$/);
    assert.ok(issuedResponse.body.expires_at > Date.now(), 'the invitation has a future expiry');
    const issued = { code: issuedResponse.body.invitation_code };
    const storedInvitation = await query('SELECT invitation_hash FROM pilot_registration_invites');
    assert.equal(storedInvitation.rows.length, 1, 'the synthetic invite is represented by one stored record');
    assert.match(storedInvitation.rows[0].invitation_hash, /^[0-9a-f]{64}$/,
      'the database stores a SHA-256 invitation hash');
    assert.notEqual(storedInvitation.rows[0].invitation_hash, issued.code,
      'the raw invitation code is not stored in the database');
    const wrongPhone = await call('POST', '/api/auth/register',
      registration('+254711000103', issued.code));
    assert.equal(wrongPhone.status, 403, 'an invitation cannot be used by another phone number');

    const noAcknowledgement = await call('POST', '/api/auth/register',
      registration('+254711000102', issued.code, false));
    assert.equal(noAcknowledgement.status, 428, 'the current notice acknowledgement remains required');

    const invited = await call('POST', '/api/auth/register',
      registration('+254711000102', issued.code));
    assert.equal(invited.status, 201, 'the invited synthetic account registers');
    assert.equal(invited.body.user.phone, '+254711000102');
    assert.equal(invited.body.user.role, 'MEMBER', 'invitation redemption does not grant an administrative role');
    assert.equal(invited.body.user.membership_status, 'REGISTERED', 'signup does not promote or verify church membership');
    assert.ok(invited.body.token, 'the server returns a session only after successful invitation redemption');
    const authenticatedMember = await call('GET', '/api/auth/me', undefined,
      { authorization: 'Bearer ' + invited.body.token });
    assert.equal(authenticatedMember.status, 200, 'the invited account can use its new session after signup');
    assert.equal(authenticatedMember.body.user.role, 'MEMBER');
    const noticeAcknowledgement = await query(`SELECT notice_version,content_hash,presented_at,acknowledged_at,acknowledgement_text
      FROM privacy_notice_acknowledgements WHERE user_id=$1`, [invited.body.user.id]);
    assert.equal(noticeAcknowledgement.rows.length, 1, 'the test notice acknowledgement is recorded at signup');
    assert.equal(noticeAcknowledgement.rows[0].notice_version, noticeVersion);
    assert.equal(noticeAcknowledgement.rows[0].content_hash, noticeHash);
    assert.equal(noticeAcknowledgement.rows[0].acknowledgement_text, ACKNOWLEDGEMENT_TEXT);
    assert.ok(Number(noticeAcknowledgement.rows[0].presented_at) <= Number(noticeAcknowledgement.rows[0].acknowledged_at),
      'the acknowledgement uses server presentation and acknowledgement times');

    const reused = await call('POST', '/api/auth/register',
      registration('+254711000102', issued.code));
    assert.equal(reused.status, 403, 'the same single-use invitation cannot be reused');

    const duplicateInvite = await withTransaction(client =>
      createInvitation(client, '+254711000102', Date.now() + 86400000));
    const duplicateAccount = await call('POST', '/api/auth/register',
      registration('+254711000102', duplicateInvite.code));
    assert.equal(duplicateAccount.status, 409, 'an invitation cannot create a duplicate account');
    assert.equal(await withTransaction(client => redeemInvitation(client, duplicateInvite.code, '+254711000102')),
      true, 'a failed duplicate-account transaction leaves its invitation unconsumed');

    const expired = await withTransaction(client =>
      createInvitation(client, '+254711000104', Date.now() - 1000));
    const expiredAttempt = await call('POST', '/api/auth/register',
      registration('+254711000104', expired.code));
    assert.equal(expiredAttempt.status, 403, 'expired invitations are refused');

    await withTransaction(client =>
      createInvitation(client, '+254711000107', Date.now() + 86400000));
    await withTransaction(client => createInvitation(client, '+254711000108', Date.now() - 1000));
    let scheduledCallback;
    let scheduledDelay = 0;
    let timerCancelled = false;
    const cleanupWorker = startPilotInvitationCleanupWorker({
      enabled: true,
      isPostgresActive: () => true,
      runQuery: query,
      intervalMs: INVITATION_CLEANUP_INTERVAL_MS,
      schedule(callback, delay) { scheduledCallback = callback; scheduledDelay = delay; return { unref() {} }; },
      cancel() { timerCancelled = true; }
    });
    assert.equal(await cleanupWorker.ready, 1, 'startup cleanup removes one expired invitation hash');
    assert.equal(scheduledDelay, 86400000, 'cleanup is scheduled daily while invitation mode is enabled');
    const invitationCounts = await query(`SELECT count(*) FILTER (WHERE expires_at <= $1)::int AS expired,
      count(*) FILTER (WHERE expires_at > $1)::int AS active FROM pilot_registration_invites`, [Date.now()]);
    assert.equal(invitationCounts.rows[0].expired, 0, 'expired invitation hashes are removed');
    assert.equal(invitationCounts.rows[0].active, 1, 'valid invitation hashes are preserved');
    assert.ok(typeof scheduledCallback === 'function', 'the daily cleanup callback is registered');
    await withTransaction(client => createInvitation(client, '+254711000109', Date.now() - 1000));
    assert.equal(await scheduledCallback(), 1, 'the scheduled daily pass removes newly expired invitation hashes');
    const afterScheduledPass = await query(`SELECT count(*) FILTER (WHERE expires_at <= $1)::int AS expired,
      count(*) FILTER (WHERE expires_at > $1)::int AS active FROM pilot_registration_invites`, [Date.now()]);
    assert.equal(afterScheduledPass.rows[0].expired, 0, 'scheduled cleanup leaves no expired invitation hashes');
    assert.equal(afterScheduledPass.rows[0].active, 1, 'scheduled cleanup does not remove a still-valid invitation');
    cleanupWorker.stop();
    assert.equal(timerCancelled, true, 'server shutdown can cancel the invitation cleanup timer');

    const disabledWorker = startPilotInvitationCleanupWorker({
      enabled: false,
      isPostgresActive: () => true,
      runQuery: async () => { throw new Error('disabled worker must not query'); },
      schedule: () => { throw new Error('disabled worker must not schedule'); }
    });
    assert.equal(disabledWorker.enabled, false, 'cleanup worker remains off while invitations are disabled');
    await disabledWorker.ready;

    const adminRouteWithoutSession = await call('POST', '/api/auth/invitations',
      { phone: '+254711000105' });
    assert.equal(adminRouteWithoutSession.status, 401, 'invitation issuance requires a stepped-up admin');

    // An existing member must still be able to authenticate while no approved
    // notice is active. This synthetic check covers the API sequence that the
    // Android client uses after a fresh login; it does not use a real account.
    const existingAccountLogin = await call('POST', '/api/auth/login',
      { phone: '+254711000102', pin: '654321' });
    assert.equal(existingAccountLogin.status, 200, 'an existing synthetic account can sign in');
    assert.ok(existingAccountLogin.body.token, 'successful login returns an authenticated session');
    await query('UPDATE privacy_notice_versions SET is_active=FALSE WHERE is_active=TRUE');
    const noNoticePresentation = await call('POST', '/api/privacy/presentation', {},
      { authorization: 'Bearer ' + existingAccountLogin.body.token });
    assert.equal(noNoticePresentation.status, 200, 'absence of a current notice does not block existing-account sign-in');
    assert.equal(noNoticePresentation.body.notice_required, false);
    assert.equal(noNoticePresentation.body.code, 'NO_CURRENT_PUBLISHED_NOTICE');

    const accountCount = await query("SELECT COUNT(*)::int AS count FROM users WHERE phone LIKE '+2547110001%'");
    assert.equal(accountCount.rows[0].count, 1, 'only the synthetic invitee account was created');
    process.stdout.write('PASS: private HTTP rehearsal served and acknowledged a matching synthetic notice; inactive, draft, and mismatched notices failed closed; invited signup succeeded and uninvited signup failed; phone binding, expiry, reuse, issuance authorization, role preservation, no-notice existing-account login, and non-executable retention targets passed.\n');

  } finally {
    await new Promise(resolve => server.close(resolve));
    await closeDb();
  }
}

main().catch(error => {
  console.error('FAIL: pilot registration invitation test:', error.message);
  process.exit(1);
});
