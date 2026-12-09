'use strict';

const net = require('node:net');

function hasDisposableLoopbackTestDatabase(connectionString) {
  if (typeof connectionString !== 'string' || connectionString.length === 0) return false;

  let url;
  try {
    url = new URL(connectionString);
  } catch (_) {
    return false;
  }

  if (!['postgres:', 'postgresql:'].includes(url.protocol) || url.search || url.hash) return false;
  const host = url.hostname.toLowerCase().replace(/^\[|\]$/g, '');
  const loopback = host === '::1' ||
    (net.isIP(host) === 4 && host.startsWith('127.'));
  if (!loopback) return false;

  const databasePath = /^\/([^/]+)$/.exec(url.pathname);
  if (!databasePath) return false;
  let database;
  try {
    database = decodeURIComponent(databasePath[1]);
  } catch (_) {
    return false;
  }
  return /^[a-z0-9_]+_test$/i.test(database);
}

function syntheticOpenRegistrationAllowed(env = process.env, postgresActive = false) {
  if (postgresActive !== true) return false;
  return env.NODE_ENV === 'test' &&
    env.PERAZIM_PILOT_INVITES_ENABLED === 'false' &&
    hasDisposableLoopbackTestDatabase(env.DATABASE_URL);
}

module.exports = {
  hasDisposableLoopbackTestDatabase,
  syntheticOpenRegistrationAllowed
};
