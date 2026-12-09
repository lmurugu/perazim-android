'use strict';

const assert = require('node:assert/strict');
const crypto = require('node:crypto');

process.env.NODE_ENV = 'production';
process.env.PERAZIM_PILOT_INVITES_ENABLED = 'true';
process.env.JWT_SECRET = crypto.randomBytes(32).toString('hex');

async function main() {
  const { app } = require('../src/index');
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  const submit = async phone => {
    const response = await fetch(`${base}/api/auth/register`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ phone, pin: '654321', name: 'Synthetic Closed Test', age_confirmed: true,
        invite_code: crypto.randomBytes(16).toString('hex') })
    });
    return { status: response.status, body: await response.json() };
  };
  try {
    const noDatabase = await submit('+254711000098');
    assert.equal(noDatabase.status, 503, 'production registration fails closed while PostgreSQL is unavailable');
    assert.equal(noDatabase.body.code, 'REGISTRATION_CLOSED');

    delete process.env.PERAZIM_PILOT_INVITES_ENABLED;
    const disabled = await submit('+254711000097');
    assert.equal(disabled.status, 503, 'production registration stays closed when invitation mode is disabled');
    assert.equal(disabled.body.code, 'REGISTRATION_CLOSED');
    process.stdout.write('PASS: production registration fails closed with no database or disabled invitation mode.\n');
  } finally {
    await new Promise(resolve => server.close(resolve));
  }
}

main().catch(error => {
  console.error('FAIL: production registration closed-mode test:', error.message);
  process.exit(1);
});
