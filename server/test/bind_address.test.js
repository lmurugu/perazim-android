'use strict';

const assert = require('node:assert/strict');
process.env.NODE_ENV = 'test';
const { resolveBindAddress } = require('../src/index');

const original = process.env.BIND_ADDRESS;
try {
  delete process.env.BIND_ADDRESS;
  assert.equal(resolveBindAddress(), '127.0.0.1', 'default API bind is loopback');
  process.env.BIND_ADDRESS = '127.0.0.1';
  assert.equal(resolveBindAddress(), '127.0.0.1', 'the service loopback override is accepted');
  for (const address of ['0.0.0.0', '::', 'localhost', '192.168.1.10']) {
    process.env.BIND_ADDRESS = address;
    assert.throws(() => resolveBindAddress(), /BIND_ADDRESS must be 127\.0\.0\.1/);
  }
  process.stdout.write('PASS: API bind defaults to 127.0.0.1 and rejects non-loopback overrides.\n');
} finally {
  if (original === undefined) delete process.env.BIND_ADDRESS;
  else process.env.BIND_ADDRESS = original;
}
