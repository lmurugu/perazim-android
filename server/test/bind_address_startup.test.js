'use strict';

const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const { assertDisposableTestDatabase } = require('./test_database_safety');

process.env.NODE_ENV = 'test';
process.env.JWT_SECRET = crypto.randomBytes(32).toString('hex');
process.env.PORT = '0';
assertDisposableTestDatabase(process.env.DATABASE_URL);

async function main() {
  const { startServer } = require('../src/index');
  const { closeDb, isPostgresActive } = require('../src/db');
  process.env.BIND_ADDRESS = '0.0.0.0';
  await assert.rejects(startServer(), /BIND_ADDRESS must be 127\.0\.0\.1/);
  assert.equal(isPostgresActive(), false, 'an invalid bind is rejected before database startup');

  process.env.BIND_ADDRESS = '127.0.0.1';
  const server = await startServer();
  try {
    assert.equal(server.address().address, '127.0.0.1', 'the actual API socket is loopback-only');
    const response = await fetch(`http://127.0.0.1:${server.address().port}/api/health`);
    assert.equal(response.status, 200, 'the loopback listener serves the health endpoint');
    const body = await response.json();
    assert.equal(body.status, 'healthy');
    process.stdout.write('PASS: actual API startup rejects non-loopback binds and serves health only on 127.0.0.1.\n');
  } finally {
    await new Promise(resolve => server.close(resolve));
    await closeDb();
  }
}

main().catch(error => {
  process.stderr.write(`FAIL: actual loopback bind test: ${error.message}\n`);
  process.exitCode = 1;
});
