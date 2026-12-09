'use strict';

const { randomBytes } = require('node:crypto');
const { spawnSync } = require('node:child_process');
const { Client } = require('pg');
const net = require('node:net');

const serverRoot = require('node:path').resolve(__dirname, '..');
const suites = [
  { name: 'api', file: 'test/api.test.js' },
  { name: 'postgres', file: 'test/postgres.test.js', database: 'postgres' },
  { name: 'migration_sync_receipts_existing_data', file: 'test/migration_sync_receipts_existing_data.test.js', database: 'migsync' },
  { name: 'logging_privacy_scan', file: 'test/logging_privacy_scan.test.js' },
  { name: 'community_api', file: 'test/community_api.test.js', database: 'community' },
  { name: 'community_group_roles', file: 'test/community_group_roles.test.js', database: 'grouproles' },
  { name: 'community_profiles_friends', file: 'test/community_profiles_friends.test.js', database: 'profiles' },
  { name: 'prayer_visibility', file: 'test/prayer_visibility.test.js', database: 'prayers' },
  { name: 'privacy_privacy_gate', file: 'test/privacy_privacy_gate.test.js', database: 'privacygate' },
  { name: 'privacy_ack_contract', file: 'test/privacy_ack_contract.test.js', database: 'privacyack' },
  { name: 'erasure_cascade', file: 'test/erasure_cascade.test.js', database: 'erasecascade' },
  { name: 'erasure_completeness', file: 'test/erasure_completeness.test.js', database: 'erasecomplete' },
  { name: 'auth_pin_age_cutoff', file: 'test/auth_pin_age_cutoff.test.js', database: 'authage' },
  { name: 'migration_0007_guard', file: 'test/migration_0007_guard.test.js', database: 'migration7' },
  { name: 'registration_policy', file: 'test/registration_policy.test.js', registrationGate: true },
  { name: 'bind_address', file: 'test/bind_address.test.js', registrationGate: true },
  { name: 'bind_address_startup', file: 'test/bind_address_startup.test.js', database: 'bindstartup', registrationGate: true },
  { name: 'pilot_registration_closed', file: 'test/pilot_registration_closed.test.js', registrationGate: true },
  { name: 'pilot_registration_default_closed', file: 'test/pilot_registration_default_closed.test.js', database: 'defaultclosed', registrationGate: true },
  { name: 'pilot_registration_invite', file: 'test/pilot_registration_invite.test.js', database: 'invite', registrationGate: true }
];

function parseAdminUrl(value) {
  let url;
  try {
    url = new URL(value || '');
  } catch (_) {
    throw new Error('TEST_DATABASE_ADMIN_URL must be a valid local PostgreSQL URL targeting /postgres.');
  }
  const host = url.hostname.toLowerCase().replace(/^\[|\]$/g, '');
  const loopback = host === '::1' || (net.isIP(host) === 4 && host.startsWith('127.'));
  if (!['postgres:', 'postgresql:'].includes(url.protocol) || url.pathname !== '/postgres' ||
      url.search || url.hash || !loopback || !url.port) {
    throw new Error('SAFETY ABORT: TEST_DATABASE_ADMIN_URL must use an explicit loopback PostgreSQL endpoint and the postgres maintenance database.');
  }
  return url;
}

function childEnvironment(databaseUrl) {
  const env = { ...process.env, NODE_ENV: 'test' };
  for (const name of [
    'DATABASE_URL', 'TEST_DATABASE_ADMIN_URL', 'MIGRATIONS_TEST_ADMIN_URL', 'PHASE_B_TEST_ADMIN_URL',
    'PGHOST', 'PGPORT', 'PGUSER', 'PGPASSWORD', 'PGDATABASE', 'PGSSLMODE', 'PGOPTIONS', 'PGSERVICE',
    'PGSERVICEFILE', 'PHASE_B_SYNTHETIC', 'PHASE_B_TEST_EXPECTED_PORT', 'PHASE_B_TEST_EXPECTED_DATA_DIR',
    'PERAZIM_PILOT_INVITES_ENABLED', 'ALLOW_MEMORY_STORE', 'BIND_ADDRESS'
  ]) delete env[name];
  env.JWT_SECRET = randomBytes(32).toString('hex');
  if (databaseUrl) env.DATABASE_URL = databaseUrl;
  return env;
}

function runSuite(suite, databaseUrl) {
  process.stdout.write(`\n=== ${suite.name}${databaseUrl ? ' (fresh disposable _test database)' : ''} ===\n`);
  const result = spawnSync(process.execPath, [require('node:path').join(serverRoot, suite.file)], {
    cwd: serverRoot,
    env: childEnvironment(databaseUrl),
    stdio: 'inherit',
    timeout: 300000,
    maxBuffer: 16 * 1024 * 1024
  });
  if (result.error) throw new Error(`${suite.name} could not run: ${result.error.message}`);
  if (result.signal) throw new Error(`${suite.name} stopped by ${result.signal}`);
  if (result.status !== 0) throw new Error(`${suite.name} failed with exit code ${result.status}`);
}

async function main() {
  const selectedSuites = process.argv.includes('--registration-gates')
    ? suites.filter(suite => suite.registrationGate)
    : suites;
  const adminUrl = parseAdminUrl(process.env.TEST_DATABASE_ADMIN_URL);
  const admin = new Client({ connectionString: adminUrl.toString() });
  await admin.connect();
  try {
    for (const suite of selectedSuites) {
      if (!suite.database) {
        runSuite(suite);
        continue;
      }

      const databaseName = `perazim_gate_${suite.database}_${randomBytes(6).toString('hex')}_test`;
      if (!/^perazim_gate_[a-z0-9]+_[a-f0-9]{12}_test$/.test(databaseName) || databaseName.length > 63) {
        throw new Error('SAFETY ABORT: generated test database name failed validation.');
      }
      let created = false;
      try {
        await admin.query(`CREATE DATABASE "${databaseName}"`);
        created = true;
        const testUrl = new URL(adminUrl.toString());
        testUrl.pathname = `/${databaseName}`;
        process.stdout.write(`Using ${databaseName}\n`);
        runSuite(suite, testUrl.toString());
      } finally {
        if (created) {
          await admin.query(
            'SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = $1 AND pid <> pg_backend_pid()',
            [databaseName]
          );
          await admin.query(`DROP DATABASE IF EXISTS "${databaseName}" WITH (FORCE)`);
          process.stdout.write(`Removed ${databaseName}\n`);
        }
      }
    }
    process.stdout.write('\nPASS: selected backend suites completed with isolated disposable databases.\n');
  } finally {
    await admin.end();
  }
}

main().catch(error => {
  process.stderr.write(`FAIL: registration gate test runner: ${error.message}\n`);
  process.exitCode = 1;
});
