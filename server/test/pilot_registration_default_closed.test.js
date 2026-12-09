'use strict';

const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const { assertDisposableTestDatabase } = require('./test_database_safety');

process.env.NODE_ENV = 'test';
process.env.PERAZIM_PILOT_INVITES_ENABLED = 'true';
process.env.JWT_SECRET = process.env.JWT_SECRET || crypto.randomBytes(32).toString('hex');
assertDisposableTestDatabase(process.env.DATABASE_URL);

async function main() {
  const { app } = require('../src/index');
  const { initDb, query, closeDb, isPostgresActive } = require('../src/db');
  const { hashContent } = require('../src/phase-b/privacyNotice');
  await initDb();
  assert.equal(isPostgresActive(), true, 'the test requires its verified disposable PostgreSQL database');

  const content = fs.readFileSync(path.join(__dirname, '../privacy-notice-pilot-rehearsal.test-fixture.md'), 'utf8');
  const version = 'TEST-PILOT-DEFAULT-CLOSED-1';
  const hash = hashContent(content);
  const documentPath = 'privacy-notice-pilot-rehearsal.test-fixture.md';
  await query('UPDATE privacy_notice_versions SET is_active=FALSE WHERE is_active=TRUE');
  const now = Date.now();
  await query(`INSERT INTO privacy_notice_versions
    (version,content_hash,document_path,publication_status,effective_at,is_active,created_at)
    VALUES ($1,$2,$3,'PUBLISHED',$4,TRUE,$4)`, [version, hash, documentPath, now - 1000]);

  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  try {
    // Test, development and production all start closed when the flag is
    // unset, even with a ready database, current published fixture notice,
    // acknowledgement, and a syntactically valid but unissued invite.
    for (const [index, nodeEnv] of ['test', 'development', 'production'].entries()) {
      process.env.NODE_ENV = nodeEnv;
      delete process.env.PERAZIM_PILOT_INVITES_ENABLED;
      const response = await fetch(`http://127.0.0.1:${server.address().port}/api/auth/register`, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ phone: `+25471100010${6 + index}`, pin: '654321', name: 'Synthetic Closed Test',
          age_confirmed: true, invite_code: crypto.randomBytes(16).toString('hex'),
          privacy_notice_version: version, privacy_notice_hash: hash, privacy_notice_acknowledged: true })
      });
      const body = await response.json();
      assert.equal(response.status, 503, `${nodeEnv} registration is closed by default`);
      assert.equal(body.code, 'REGISTRATION_CLOSED');
    }
    // The test-only compatibility opt-out must not open a development server.
    process.env.NODE_ENV = 'development';
    process.env.PERAZIM_PILOT_INVITES_ENABLED = 'false';
    const developmentOptOut = await fetch(`http://127.0.0.1:${server.address().port}/api/auth/register`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ phone: '+254711000109', pin: '654321', name: 'Synthetic Closed Test',
        age_confirmed: true, invite_code: crypto.randomBytes(16).toString('hex'),
        privacy_notice_version: version, privacy_notice_hash: hash, privacy_notice_acknowledged: true })
    });
    const developmentBody = await developmentOptOut.json();
    assert.equal(developmentOptOut.status, 503, 'the explicit synthetic opt-out cannot open development registration');
    assert.equal(developmentBody.code, 'REGISTRATION_CLOSED');
    process.stdout.write('PASS: registration stays closed by default in test, development and production; the explicit open-registration opt-out is test-only.\n');
  } finally {
    await new Promise(resolve => server.close(resolve));
    await closeDb();
  }
}

main().catch(error => {
  console.error('FAIL: pilot production default-closed test:', error.message);
  process.exit(1);
});
