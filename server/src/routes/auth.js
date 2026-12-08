const express = require('express');
const crypto = require('crypto');
const bcrypt = require('bcryptjs');
const { query, withTransaction, isPostgresActive } = require('../db');
const { requireAuth, signToken, revokeToken, hashToken } = require('../middleware/auth');

const REFRESH_TOKEN_DAYS = 30;
const REFRESH_REUSE_GRACE_MS = 60 * 1000;

// Issues a short access token and a rotating refresh token. In memory mode
// (no PostgreSQL) only the access token is issued, as before.
async function issueSession(user, now = Date.now()) {
  const token = signToken(user);
  if (!isPostgresActive()) return { token };
  const refreshToken = crypto.randomBytes(32).toString('base64url');
  await query('INSERT INTO refresh_tokens (id, user_id, token_hash, created_at, expires_at) VALUES ($1, $2, $3, $4, $5)',
    [crypto.randomUUID(), user.id, hashToken(refreshToken), now, now + REFRESH_TOKEN_DAYS * 86400000]);
  return { token, refresh_token: refreshToken };
}
const { checkLoginRateLimit, recordFailedLogin, clearFailedLogins } = require('../middleware/rateLimiter');
const { rateLimit } = require('express-rate-limit');

const AGE_POLICY_VERSION = '18-plus-2026-11';
// Used to keep login timing the same when the phone number is unknown.
const TIMING_DUMMY_HASH = bcrypt.hashSync('timing-only-not-a-pin', 12);

const registerIpLimiter = rateLimit({ windowMs: 60 * 60 * 1000, limit: 10, standardHeaders: 'draft-7', legacyHeaders: false, message: { error: 'Too many attempts. Please try again later.' } });
const registerPhoneLimiter = rateLimit({ windowMs: 60 * 60 * 1000, limit: 5, standardHeaders: 'draft-7', legacyHeaders: false, keyGenerator: req => `phone:${String(req.body && req.body.phone || '')}`, message: { error: 'Too many attempts. Please try again later.' } });
const changePinLimiter = rateLimit({ windowMs: 15 * 60 * 1000, limit: 10, standardHeaders: 'draft-7', legacyHeaders: false, keyGenerator: req => `user:${req.user ? req.user.id : req.ip}`, message: { error: 'Too many attempts. Please try again later.' } });
const { PhaseBError, phaseBDatabaseAllowed, phaseBTransaction, newId, requireAdminAuthority, writeAudit } = require('../phase-b/security');
const { getCurrentNotice, recordAcknowledgement } = require('../phase-b/privacyNotice');
const { createInvitation, isInvitationCode, redeemInvitation } = require('../pilotRegistration');

const router = express.Router();

function registrationErrorCategory(code) {
  if (typeof code !== 'string' || !/^\d{5}$/.test(code)) return 'INTERNAL';
  if (code.startsWith('08')) return 'STORAGE_UNAVAILABLE';
  if (code.startsWith('23')) return 'DATA_CONFLICT';
  if (code.startsWith('22')) return 'DATA_INVALID';
  return 'DATABASE_ERROR';
}

function logRegistrationFailure(event, error) {
  console.error(JSON.stringify({
    event,
    request_id: crypto.randomUUID(),
    category: registrationErrorCategory(error?.code)
  }));
}

/**
 * Validates and normalizes incoming Kenyan phone numbers.
 * Supported formats:
 * - 10-digit Kenyan format: 07XXXXXXXX or 01XXXXXXXX
 * - E.164 Kenyan format: +2547XXXXXXXX or +2541XXXXXXXX
 * - 12-digit format without leading plus: 2547XXXXXXXX or 2541XXXXXXXX
 * Returns normalized E.164 string (+254XXXXXXXXX) or null if invalid.
 */
function validateAndNormalizePhone(phone) {
  if (!phone || typeof phone !== 'string') return null;
  const cleaned = phone.trim().replace(/[\s\-()]/g, '');

  // 10-digit Kenyan format starting with 07 or 01
  if (/^0[17]\d{8}$/.test(cleaned)) {
    return '+254' + cleaned.substring(1);
  }

  // E.164 Kenyan format (+254 followed by 7 or 1, then 8 digits)
  if (/^\+254[17]\d{8}$/.test(cleaned)) {
    return cleaned;
  }

  // 12-digit format without leading + (254 followed by 7 or 1, then 8 digits)
  if (/^254[17]\d{8}$/.test(cleaned)) {
    return '+' + cleaned;
  }

  return null;
}

function normalizePhone(phone) {
  return validateAndNormalizePhone(phone) || '';
}

function isCurrentPublishedNotice(document, now = Date.now()) {
  const effectiveAt = Number(document?.effective_at);
  return document?.publication_status === 'PUBLISHED' &&
    Number.isSafeInteger(effectiveAt) && effectiveAt > 0 && effectiveAt <= now && !document.withdrawn_at;
}

router.post('/invitations', requireAuth, async (req, res) => {
  if (process.env.PERAZIM_PILOT_INVITES_ENABLED !== 'true' || !isPostgresActive()) {
    return res.status(503).json({ code: 'REGISTRATION_CLOSED', error: 'Pilot invitations are unavailable.' });
  }
  const phone = validateAndNormalizePhone(req.body?.phone);
  if (!phone) return res.status(400).json({ error: 'Enter a valid Kenyan mobile number.' });
  const lifetimeDays = req.body?.lifetime_days === undefined ? 7 : Number(req.body.lifetime_days);
  if (!Number.isInteger(lifetimeDays) || lifetimeDays < 1 || lifetimeDays > 14) {
    return res.status(400).json({ error: 'Invitation lifetime must be from 1 to 14 days.' });
  }
  const privilegedToken = req.get('X-Privileged-Session') || '';
  if (!privilegedToken) return res.status(401).json({ code: 'STEP_UP_REQUIRED', error: 'Fresh administrator authentication is required.' });
  const now = Date.now();
  try {
    const invitation = await withTransaction(async client => {
      await requireAdminAuthority(client, {
        userId: req.user.id, authToken: req.token, privilegedToken,
        capability: 'registration.invite.issue', scope: 'global', now, lock: true
      });
      const created = await createInvitation(client, phone, now + lifetimeDays * 86400000);
      await writeAudit(client, {
        actorId: req.user.id, action: 'pilot.registration_invite.issue',
        resourceType: 'PILOT_INVITATION',
        resourceId: crypto.createHash('sha256').update(created.code).digest('hex'),
        requestId: crypto.randomUUID(), createdAt: now
      });
      return created;
    });
    res.set('Cache-Control', 'private, no-store');
    res.set('Pragma', 'no-cache');
    return res.status(201).json({ invitation_code: invitation.code, expires_at: invitation.expiresAt });
  } catch (error) {
    if (error instanceof PhaseBError) return res.status(error.status).json({ code: error.code, error: error.message });
    logRegistrationFailure('pilot_invitation_issue_failed', error);
    return res.status(503).json({ error: 'The invitation could not be issued right now.' });
  }
});

// POST /api/auth/register
router.post('/register', registerIpLimiter, registerPhoneLimiter, async (req, res) => {
  try {
    const production = process.env.NODE_ENV === 'production';
    const inviteRequired = production || process.env.PERAZIM_PILOT_INVITES_ENABLED === 'true';
    if (inviteRequired && (process.env.PERAZIM_PILOT_INVITES_ENABLED !== 'true' || !isPostgresActive())) {
      return res.status(503).json({ code: 'REGISTRATION_CLOSED', error: 'Pilot registration is closed.' });
    }
    const inviteCode = req.body?.invite_code;
    if (inviteRequired && !isInvitationCode(inviteCode)) {
      return res.status(403).json({ code: 'INVITATION_REQUIRED', error: 'An active invitation for this phone number is required.' });
    }
    let { phone, pin, name, campus_id } = req.body;
    if (!phone || !pin || !name) {
      return res.status(400).json({ error: 'Phone number, PIN, and full name are required' });
    }
    if (req.body.age_confirmed !== true) {
      return res.status(400).json({ error: 'You must confirm that you are 18 or over to create an account.' });
    }

    const normPhone = validateAndNormalizePhone(phone);
    if (!normPhone) {
      return res.status(400).json({
        error: 'Please enter a valid Kenyan phone number (e.g. 07XXXXXXXX, 01XXXXXXXX, or +254XXXXXXXXX)'
      });
    }

    const { privacy_notice_version: noticeVersion, privacy_notice_hash: noticeHash,
      privacy_notice_acknowledged: noticeAcknowledged } = req.body || {};
    let currentNotice;
    try {
      currentNotice = await getCurrentNotice();
    } catch (_) {
      return res.status(503).json({ error: 'Registration is temporarily unavailable. Please try again later.' });
    }
    if (inviteRequired && !isCurrentPublishedNotice(currentNotice)) {
      return res.status(503).json({ error: 'Registration is temporarily unavailable until the privacy notice is approved and published.' });
    }
    if (noticeAcknowledged !== true || noticeVersion !== currentNotice.version ||
        typeof noticeHash !== 'string' || noticeHash !== currentNotice.content_hash) {
      return res.status(428).json({ error: 'Please review and acknowledge the current Perazim App Privacy Notice before registering.' });
    }

    if (typeof pin !== 'string' || !/^\d{6,12}$/.test(pin)) {
      return res.status(400).json({ error: 'PIN must be 6 to 12 digits' });
    }

    const userId = 'user_' + crypto.randomUUID();
    let now;
    const campus = campus_id || 'campus_embu';
    // Starting allowance is server-owned; clients cannot grant themselves points.
    const initialGracePoints = 0;

    await withTransaction(async client => {
      if (inviteRequired && !await redeemInvitation(client, inviteCode, normPhone)) {
        throw Object.assign(new Error('Invitation unavailable'), { code: 'INVITATION_REQUIRED' });
      }
      const existing = await client.query('SELECT 1 FROM users WHERE phone = $1', [normPhone]);
      if (existing.rows.length) {
        throw Object.assign(new Error('Account already exists'), { code: 'ACCOUNT_EXISTS' });
      }
      const pinHash = await bcrypt.hash(pin, 12);
      now = Date.now();
      if (inviteRequired) {
        const current = await client.query(
          `SELECT 1 FROM privacy_notice_versions WHERE version=$1 AND content_hash=$2 AND is_active=TRUE
            AND publication_status='PUBLISHED' AND withdrawn_at IS NULL AND effective_at <= $3 FOR SHARE`,
          [currentNotice.version, currentNotice.content_hash, now]);
        if (!current.rowCount) {
          throw Object.assign(new Error('Notice no longer available'), { code: 'NOTICE_UNAVAILABLE' });
        }
      }
      await client.query(
        'INSERT INTO users (id, phone, pin_hash, name, campus_id, role, avatar_url, xp, streak, grace_points, is_active, created_at, updated_at, age_confirmed_at, age_policy_version) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14, $15)',
        [userId, normPhone, pinHash, name.trim(), campus, 'MEMBER', '', 0, 0, initialGracePoints, true, now, now, now, AGE_POLICY_VERSION]
      );
      await recordAcknowledgement(client, userId, currentNotice, now);
    });

    // Account creation never verifies church membership or examines the private register.
    const membershipStatus = 'REGISTERED';
    if (phaseBDatabaseAllowed()) {
      try {
        await phaseBTransaction(async client => {
          await client.query(
            `INSERT INTO membership_verifications (user_id,membership_record_id,status,verification_source,revision,updated_at)
             VALUES ($1,NULL,$2,$3,1,$4)
             ON CONFLICT (user_id) DO UPDATE SET membership_record_id=NULL,status=EXCLUDED.status,
               verification_source=EXCLUDED.verification_source,revision=membership_verifications.revision+1,updated_at=EXCLUDED.updated_at`,
            [userId, membershipStatus, 'MANUAL', now]
          );
          await client.query(
            `INSERT INTO membership_verification_history (id,user_id,claim_id,previous_status,new_status,actor_id,reason,created_at)
             VALUES ($1,$2,NULL,NULL,$3,$2,$4,$5)`,
            [newId(), userId, membershipStatus, 'ACCOUNT_REGISTERED', now]
          );
        });
      } catch (verificationError) {
        logRegistrationFailure('registration_membership_status_persist_failed', verificationError);
      }
    }

    const userObj = {
      id: userId,
      phone: normPhone,
      name: name.trim(),
      campus_id: campus,
      role: 'MEMBER',
      avatar_url: '',
      xp: 0,
      streak: 0,
      grace_points: (initialGracePoints !== undefined && initialGracePoints !== null) ? Number(initialGracePoints) : 0,
      membership_status: membershipStatus,
      privacy_notice_version: currentNotice.version
    };

    const session = await issueSession(userObj);
    return res.status(201).json({ ...session, user: userObj });
  } catch (err) {
    if (err.code === 'INVITATION_REQUIRED') {
      return res.status(403).json({ code: 'INVITATION_REQUIRED', error: 'An active invitation for this phone number is required.' });
    }
    if (err.code === 'ACCOUNT_EXISTS') {
      return res.status(409).json({ error: 'An account with this phone number already exists. Please log in.' });
    }
    if (err.code === 'NOTICE_UNAVAILABLE') {
      return res.status(503).json({ error: 'Registration is temporarily unavailable. Reopen the signup form to load the current privacy notice.' });
    }
    logRegistrationFailure('registration_failed', err);
    return res.status(500).json({ error: 'Server error during registration' });
  }
});

// POST /api/auth/login
router.post('/login', checkLoginRateLimit, async (req, res) => {
  try {
    let { phone, pin } = req.body;
    if (!phone || !pin) {
      return res.status(400).json({ error: 'Phone number and PIN are required' });
    }

    const normPhone = validateAndNormalizePhone(phone);
    if (!normPhone) {
      return res.status(400).json({
        error: 'Please enter a valid Kenyan phone number (e.g. 07XXXXXXXX, 01XXXXXXXX, or +254XXXXXXXXX)'
      });
    }

    const ip = req.ip || req.connection.remoteAddress;
    const result = await query('SELECT * FROM users WHERE phone = $1', [normPhone]);
    const user = result.rows && result.rows[0];
    const active = Boolean(user) && user.is_active !== false;

    // One answer for unknown numbers, disabled accounts and wrong PINs, so the
    // response does not reveal which phone numbers are registered (audit item 20).
    const isValid = await bcrypt.compare(pin, active ? user.pin_hash : TIMING_DUMMY_HASH);
    if (!active || !isValid) {
      recordFailedLogin(normPhone, ip);
      return res.status(401).json({ error: 'Phone number or PIN is incorrect.' });
    }

    // Reset failed attempt counter on successful login
    clearFailedLogins(normPhone, ip);

    const userObj = {
      id: user.id,
      phone: user.phone,
      name: user.name,
      campus_id: user.campus_id,
      role: user.role,
      avatar_url: user.avatar_url || '',
      xp: (user.xp !== undefined && user.xp !== null) ? Number(user.xp) : 0,
      streak: (user.streak !== undefined && user.streak !== null) ? Number(user.streak) : 0,
      grace_points: (user.grace_points !== undefined && user.grace_points !== null) ? Number(user.grace_points) : 0
    };

    const session = await issueSession(userObj);
    return res.json({ ...session, user: userObj });
  } catch (err) {
    console.error(JSON.stringify({ event: 'login_failed', category: registrationErrorCategory(err?.code) }));
    return res.status(500).json({ error: 'Server error during login' });
  }
});

// POST /api/auth/logout (Token Revocation)
router.post('/logout', requireAuth, async (req, res) => {
  try {
    const token = req.token;
    const tokenHash = await revokeToken(token, req.user ? req.user.id : null);
    // The device's refresh token ends with the session. Only a matching token for this account is revoked.
    const presented = typeof req.body?.refresh_token === 'string' ? req.body.refresh_token : '';
    if (presented && isPostgresActive()) {
      await query('UPDATE refresh_tokens SET revoked_at = $3 WHERE token_hash = $1 AND user_id = $2 AND revoked_at IS NULL', [hashToken(presented), req.user.id, Date.now()]);
    }
    return res.json({
      success: true,
      message: 'Logged out successfully. Token revoked.',
      revokedTokenHash: tokenHash
    });
  } catch (err) {
    console.error(JSON.stringify({ event: 'logout_failed', category: registrationErrorCategory(err?.code) }));
    return res.status(500).json({ error: 'Server error during logout' });
  }
});

// GET /api/auth/me
router.get('/me', requireAuth, async (req, res) => {
  try {
    const result = await query('SELECT * FROM users WHERE id = $1', [req.user.id]);
    const user = result.rows && result.rows[0];
    if (!user) {
      return res.status(404).json({ error: 'User not found' });
    }

    return res.json({
      user: {
        id: user.id,
        phone: user.phone,
        name: user.name,
        campus_id: user.campus_id,
        role: user.role,
        avatar_url: user.avatar_url || '',
        xp: (user.xp !== undefined && user.xp !== null) ? Number(user.xp) : 0,
        streak: (user.streak !== undefined && user.streak !== null) ? Number(user.streak) : 0,
        grace_points: (user.grace_points !== undefined && user.grace_points !== null) ? Number(user.grace_points) : 0
      }
    });
  } catch (err) {
    console.error(JSON.stringify({ event: 'account_fetch_failed', category: registrationErrorCategory(err?.code) }));
    return res.status(500).json({ error: 'Server error' });
  }
});

router.post('/phone-change', requireAuth, (req, res) => {
  return res.status(501).json({ code: 'PHONE_CHANGE_UNAVAILABLE', error: 'Phone number changes are currently unavailable.' });
});

router.validateAndNormalizePhone = validateAndNormalizePhone;
// POST /api/auth/refresh: exchange a refresh token for a new access token and a new refresh token.
// A refresh token is single use. Reusing one shortly after it was rotated (a race between two
// requests on the same device) is refused. Reusing one after the grace period revokes all sessions.
router.post('/refresh', async (req, res) => {
  try {
    const presented = typeof req.body?.refresh_token === 'string' ? req.body.refresh_token : '';
    if (!presented || presented.length > 200) return res.status(401).json({ error: 'Please sign in again.' });
    const found = await query('SELECT id, user_id, expires_at, revoked_at FROM refresh_tokens WHERE token_hash = $1', [hashToken(presented)]);
    const row = found.rows && found.rows[0];
    const now = Date.now();
    if (!row) return res.status(401).json({ error: 'Please sign in again.' });
    if (row.revoked_at) {
      if (now - Number(row.revoked_at) > REFRESH_REUSE_GRACE_MS) {
        await query('UPDATE refresh_tokens SET revoked_at = $2 WHERE user_id = $1 AND revoked_at IS NULL', [row.user_id, now]);
      }
      return res.status(401).json({ error: 'Please sign in again.' });
    }
    if (Number(row.expires_at) < now) return res.status(401).json({ error: 'Please sign in again.' });
    const account = (await query('SELECT id, phone, name, role, campus_id, is_active FROM users WHERE id = $1', [row.user_id])).rows[0];
    if (!account || account.is_active === false) return res.status(401).json({ error: 'Please sign in again.' });

    const next = crypto.randomBytes(32).toString('base64url');
    const nextId = crypto.randomUUID();
    await withTransaction(async client => {
      const rotated = await client.query('UPDATE refresh_tokens SET revoked_at = $2, replaced_by = $3 WHERE id = $1 AND revoked_at IS NULL', [row.id, now, nextId]);
      if (rotated.rowCount !== 1) throw new Error('refresh token already used');
      await client.query('INSERT INTO refresh_tokens (id, user_id, token_hash, created_at, expires_at) VALUES ($1, $2, $3, $4, $5)',
        [nextId, account.id, hashToken(next), now, now + REFRESH_TOKEN_DAYS * 86400000]);
    });
    return res.json({ token: signToken(account), refresh_token: next });
  } catch (err) {
    return res.status(401).json({ error: 'Please sign in again.' });
  }
});

// POST /api/auth/change-pin: change the PIN (review item 1).
// Requires the current PIN. Every token issued before this moment stops working.
router.post('/change-pin', requireAuth, changePinLimiter, async (req, res) => {
  try {
    const current = typeof req.body?.current_pin === 'string' ? req.body.current_pin : '';
    const next = typeof req.body?.new_pin === 'string' ? req.body.new_pin : '';
    if (!/^\d{4,12}$/.test(current)) return res.status(400).json({ error: 'Current PIN is required.' });
    if (!/^\d{6,12}$/.test(next)) return res.status(400).json({ error: 'New PIN must be 6 to 12 digits.' });
    if (next === current) return res.status(400).json({ error: 'Choose a PIN different from your current one.' });

    const row = await query('SELECT pin_hash FROM users WHERE id = $1 AND is_active = TRUE', [req.user.id]);
    const user = row.rows && row.rows[0];
    if (!user || !(await bcrypt.compare(current, user.pin_hash))) {
      return res.status(401).json({ error: 'Current PIN is incorrect.' });
    }

    const now = Date.now();
    const nowSeconds = Math.floor(now / 1000);
    const newHash = await bcrypt.hash(next, 12);
    await query('UPDATE users SET pin_hash = $2, auth_valid_after_seconds = $3, updated_at = $4 WHERE id = $1', [req.user.id, newHash, nowSeconds, now]);
    const fresh = (await query('SELECT id, phone, name, role, campus_id FROM users WHERE id = $1', [req.user.id])).rows[0];
    // Revoke every refresh token first: a PIN change ends all other sessions.
    await query('UPDATE refresh_tokens SET revoked_at = $2 WHERE user_id = $1 AND revoked_at IS NULL', [req.user.id, now]).catch(() => {});
    return res.json(await issueSession(fresh, now));
  } catch (err) {
    console.error('change-pin failed');
    return res.status(503).json({ error: 'The PIN could not be changed right now.' });
  }
});

module.exports = router;
