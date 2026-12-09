'use strict';

const { createHash, randomBytes } = require('crypto');
const database = require('./db');
const INVITATION_CLEANUP_INTERVAL_MS = 24 * 60 * 60 * 1000;

function invitationHash(code, phone) {
  return createHash('sha256').update(code).update(':').update(phone).digest('hex');
}

function isInvitationCode(code) {
  return typeof code === 'string' && /^[0-9a-f]{32}$/.test(code);
}

async function createInvitation(client, phone, expiresAt) {
  await pruneExpiredInvitations(client);
  const code = randomBytes(16).toString('hex');
  await client.query('INSERT INTO pilot_registration_invites (invitation_hash, expires_at) VALUES ($1, $2)',
    [invitationHash(code, phone), expiresAt]);
  return { code, expiresAt };
}

async function pruneExpiredInvitations(client, now = Date.now()) {
  const result = await client.query('DELETE FROM pilot_registration_invites WHERE expires_at <= $1', [now]);
  return Number(result.rowCount) || 0;
}

async function redeemInvitation(client, code, phone) {
  const result = await client.query(
    'DELETE FROM pilot_registration_invites WHERE invitation_hash=$1 AND expires_at>$2 RETURNING invitation_hash',
    [invitationHash(code, phone), Date.now()]);
  return result.rowCount === 1;
}

function startPilotInvitationCleanupWorker({
  enabled = process.env.PERAZIM_PILOT_INVITES_ENABLED === 'true',
  isPostgresActive = database.isPostgresActive,
  runQuery = database.query,
  intervalMs = INVITATION_CLEANUP_INTERVAL_MS,
  schedule = setInterval,
  cancel = clearInterval,
  now = Date.now
} = {}) {
  if (enabled !== true || !isPostgresActive()) {
    return { enabled: false, ready: Promise.resolve(0), runNow: async () => 0, stop() {} };
  }

  let stopped = false;
  let running = false;
  const runNow = async () => {
    if (stopped || running) return 0;
    running = true;
    try {
      const result = await runQuery('DELETE FROM pilot_registration_invites WHERE expires_at <= $1', [now()]);
      return Number(result.rowCount) || 0;
    } catch (_) {
      // Keep logs free of SQL details, connection strings, invite hashes, and phones.
      console.error('pilot_invitation_cleanup_failed');
      return null;
    } finally {
      running = false;
    }
  };
  const ready = runNow();
  const timer = schedule(runNow, intervalMs);
  if (timer && typeof timer.unref === 'function') timer.unref();
  return {
    enabled: true,
    ready,
    runNow,
    stop() { stopped = true; cancel(timer); }
  };
}

module.exports = {
  INVITATION_CLEANUP_INTERVAL_MS,
  createInvitation,
  isInvitationCode,
  pruneExpiredInvitations,
  redeemInvitation,
  startPilotInvitationCleanupWorker
};
