'use strict';

const { createHash, randomBytes } = require('crypto');

function invitationHash(code, phone) {
  return createHash('sha256').update(code).update(':').update(phone).digest('hex');
}

function isInvitationCode(code) {
  return typeof code === 'string' && /^[0-9a-f]{32}$/.test(code);
}

async function pruneExpiredInvitations(client, now = Date.now()) {
  const result = await client.query('DELETE FROM pilot_registration_invites WHERE expires_at <= $1', [now]);
  return Number(result.rowCount) || 0;
}

async function createInvitation(client, phone, expiresAt, now = Date.now()) {
  await pruneExpiredInvitations(client, now);
  const code = randomBytes(16).toString('hex');
  await client.query('INSERT INTO pilot_registration_invites (invitation_hash, expires_at) VALUES ($1, $2)',
    [invitationHash(code, phone), expiresAt]);
  return { code, expiresAt };
}

async function redeemInvitation(client, code, phone, now = Date.now()) {
  const result = await client.query(
    'DELETE FROM pilot_registration_invites WHERE invitation_hash=$1 AND expires_at>$2 RETURNING invitation_hash',
    [invitationHash(code, phone), now]);
  return result.rowCount === 1;
}

module.exports = { createInvitation, isInvitationCode, pruneExpiredInvitations, redeemInvitation };
