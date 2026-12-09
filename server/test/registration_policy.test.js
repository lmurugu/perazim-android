'use strict';

const assert = require('node:assert/strict');
const {
  hasDisposableLoopbackTestDatabase,
  syntheticOpenRegistrationAllowed
} = require('../src/registrationPolicy');

// These are configuration fixtures only; this test never opens a database connection.
const validLoopbackTestUrl = 'postgres://postgres:synthetic@127.0.0.1:5432/perazim_registration_policy_test';
assert.equal(hasDisposableLoopbackTestDatabase(validLoopbackTestUrl), true);
assert.equal(hasDisposableLoopbackTestDatabase('postgres://postgres@[::1]:5432/perazim_registration_policy_test'), true);

for (const invalidUrl of [
  undefined,
  '',
  'not-a-postgresql-url',
  'postgres://127.0.0.1:5432',
  'postgres://127.0.0.1:5432/perazim_registration_policy',
  'postgres://postgres@localhost/perazim_registration_policy_test',
  'postgres://db.example:5432/perazim_registration_policy_test',
  'postgres://127.0.0.1:5432/perazim_registration_policy_test?options=-csearch_path%3Dpublic',
  'postgres://127.0.0.1:5432/perazim%2Fproduction_test'
]) {
  assert.equal(hasDisposableLoopbackTestDatabase(invalidUrl), false, `rejects invalid database config: ${String(invalidUrl)}`);
}

assert.equal(syntheticOpenRegistrationAllowed({
  NODE_ENV: 'test',
  PERAZIM_PILOT_INVITES_ENABLED: 'false',
  DATABASE_URL: validLoopbackTestUrl
}, true), true, 'the explicit test opt-out works with an active disposable loopback _test database');
assert.equal(syntheticOpenRegistrationAllowed({
  NODE_ENV: 'test',
  PERAZIM_PILOT_INVITES_ENABLED: 'false',
  DATABASE_URL: validLoopbackTestUrl
}, false), false, 'an inactive or unavailable database cannot enable open registration');

for (const fixture of [
  { NODE_ENV: 'development', PERAZIM_PILOT_INVITES_ENABLED: 'false', DATABASE_URL: validLoopbackTestUrl },
  { NODE_ENV: 'production', PERAZIM_PILOT_INVITES_ENABLED: 'false', DATABASE_URL: validLoopbackTestUrl },
  { NODE_ENV: 'test', PERAZIM_PILOT_INVITES_ENABLED: 'true', DATABASE_URL: validLoopbackTestUrl },
  { NODE_ENV: 'test', DATABASE_URL: validLoopbackTestUrl },
  { NODE_ENV: 'test', PERAZIM_PILOT_INVITES_ENABLED: 'false' },
  { NODE_ENV: 'test', PERAZIM_PILOT_INVITES_ENABLED: 'false', DATABASE_URL: 'postgres://127.0.0.1:5432/perazim_production' },
  { NODE_ENV: 'test', PERAZIM_PILOT_INVITES_ENABLED: 'false', DATABASE_URL: 'malformed' }
]) {
  assert.equal(syntheticOpenRegistrationAllowed(fixture, true), false, 'fails closed unless every opt-out guard passes');
}

process.stdout.write('PASS: synthetic open registration requires test mode, explicit opt-out, and a valid loopback _test database URL.\n');
