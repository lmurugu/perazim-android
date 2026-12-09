'use strict';

const express = require('express');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { isPostgresActive, memoryStore, query, withTransaction } = require('../db');
const { requireAuth, optionalAuth } = require('../middleware/auth');
const { PhaseBError, newId, requireAdminAuthority, writeAudit } = require('../phase-b/security');
const { ACKNOWLEDGEMENT_TEXT, getCurrentNotice, publicationIsCurrent, recordAcknowledgement } = require('../phase-b/privacyNotice');
const { recordConsentChoice } = require('../phase-b/data01Governance');
const { eraseMemberData } = require('../privacy/erasure');
const { processPendingUploadCleanups } = require('../privacy/erasureUploadCleanup');

const router = express.Router();
const PROJECT_ROOT = path.resolve(__dirname, '../../..');
const PUBLIC_POLICY_ROOT = path.resolve(PROJECT_ROOT, 'docs/data-protection/public');
const POLICY_UNAVAILABLE = Object.freeze({ error: 'Published privacy document unavailable' });
const RECEIPT_TTL_MS = 10 * 60 * 1000;
const STATUS_TOKEN_PATTERN = /^[A-Za-z0-9_-]{43}$/;

function hashRequestStatusToken(value) {
  return crypto.createHash('sha256').update(value).digest('hex');
}

function validateCorrectionFields(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return null;
  const keys = Object.keys(value);
  if (!keys.length || keys.some(key => !['name', 'campus_id', 'bio'].includes(key))) return null;
  const fields = {};
  for (const key of keys) {
    if (typeof value[key] !== 'string') return null;
    const text = value[key].trim();
    if (key === 'name' && (!text || text.length > 128)) return null;
    if (key === 'campus_id' && (!/^[A-Za-z0-9_-]{1,64}$/.test(text))) return null;
    if (key === 'bio' && text.length > 2000) return null;
    fields[key] = text;
  }
  return Object.fromEntries(Object.entries(fields).sort(([left], [right]) => left.localeCompare(right)));
}

function validRequestId(value) {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value || '');
}

async function withPrivacyReviewer(req, callback) {
  const privilegedToken = req.get('X-Privileged-Session') || '';
  if (!privilegedToken) throw new PhaseBError(401, 'STEP_UP_REQUIRED', 'Fresh administrator authentication is required');
  return withTransaction(async client => {
    await requireAdminAuthority(client, {
      userId: req.user.id, authToken: req.token, privilegedToken,
      capability: 'privacy.requests.review', scope: 'global', lock: true
    });
    return callback(client);
  });
}

async function getReviewRequest(client, requestId) {
  if (!validRequestId(requestId)) throw new PhaseBError(404, 'REQUEST_NOT_FOUND', 'Request not found');
  const result = await client.query(
    `SELECT id,request_id,requester_id,request_type,status,assigned_to,verified_at,verified_by,
            completed_at,completed_by,fulfillment_scope,decision_reason_code
       FROM data_subject_requests WHERE request_id=$1 FOR UPDATE`, [requestId]
  );
  const row = result.rows[0];
  if (!row || !['ACCESS', 'CORRECTION'].includes(row.request_type)) {
    throw new PhaseBError(404, 'REQUEST_NOT_FOUND', 'Request not found');
  }
  return row;
}

async function addPrivacyWorkEvent(client, { requestInternalId, actorId, targetUserId = null, event, reasonCode, decisionReference = null, payloadHash = null, now }) {
  await client.query(
    `INSERT INTO privacy_request_work_events
      (id,request_id,actor_id,target_user_id,event,reason_code,decision_reference,payload_hash,created_at)
     VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9)`,
    [newId(), requestInternalId, actorId, targetUserId, event, reasonCode, decisionReference, payloadHash, now]
  );
}

function publicRequestStatus(status) {
  if (status === 'COMPLETED') return 'completed';
  if (status === 'CLEANUP_PENDING') return 'cleanup_pending';
  if (status === 'REJECTED') return 'rejected';
  return 'under_review';
}

function accountDisabledForRequest(row) {
  return row.request_type === 'ERASURE' && row.decision_reason_code !== 'ACTIVE_HOLD';
}

function verifiedPublicContent(document, content) {
  const digest = require('crypto').createHash('sha256').update(content, 'utf8').digest('hex');
  return publicationIsCurrent(document) && digest === String(document.content_hash || '').trim();
}

router.get('/notice/current', async (req, res) => {
  try {
    const notice = await getCurrentNotice();
    if (!publicationIsCurrent(notice)) {
      return res.status(503).json({ error: 'Published privacy document unavailable' });
    }
    return res.json({
      version: notice.version,
      sha256: notice.content_hash,
      content: notice.content,
      publication_status: notice.publication_status,
      effective_at: notice.effective_at,
      presented_at: notice.presented_at
    });
  } catch (_) {
    return res.status(503).json({ error: 'Published privacy document unavailable' });
  }
});

router.get('/public-policy', async (req, res) => {
  try {
    let policy;
    if (!isPostgresActive() && process.env.NODE_ENV === 'test') {
      policy = memoryStore.data01TestPublicPolicy || null;
    } else {
      const result = await query(
        `SELECT version,content_hash,document_path,publication_status,effective_at,withdrawn_at
           FROM privacy_policy_versions WHERE document_kind='PUBLIC_POLICY' AND is_active=TRUE LIMIT 1`
      );
      policy = result.rows[0] || null;
    }
    if (!publicationIsCurrent(policy)) {
      return res.status(503).json(POLICY_UNAVAILABLE);
    }
    let content;
    if (typeof policy.content === 'string') {
      content = policy.content;
    } else {
      const documentPath = path.resolve(PROJECT_ROOT, policy.document_path);
      const relative = path.relative(PUBLIC_POLICY_ROOT, documentPath);
      if (relative.startsWith('..') || path.isAbsolute(relative)) throw new Error('Published policy path is outside the public policy directory');
      content = fs.readFileSync(documentPath, 'utf8');
    }
    if (!verifiedPublicContent(policy, content)) {
      return res.status(503).json(POLICY_UNAVAILABLE);
    }
    return res.type('text/markdown; charset=utf-8').send(content);
  } catch (_) {
    return res.status(503).json(POLICY_UNAVAILABLE);
  }
});

router.post('/presentation', requireAuth, async (req, res) => {
  try {
    const notice = await getCurrentNotice();
    // Existing members may sign in when no current, published notice exists.
    // Public notice delivery and new registration remain fail-closed, while
    // database, path, and integrity errors still return the generic 503 below.
    if (!publicationIsCurrent(notice)) {
      return res.json({ notice_required: false, acknowledged: false, code: 'NO_CURRENT_PUBLISHED_NOTICE' });
    }
    const existingAck = isPostgresActive()
      ? await query(`SELECT 1 FROM privacy_notice_acknowledgements WHERE user_id=$1 AND notice_version=$2 AND content_hash=$3 LIMIT 1`, [req.user.id, notice.version, notice.content_hash])
      : { rows: memoryStore.privacy_notice_acknowledgements.filter(row => row.user_id === req.user.id && row.notice_version === notice.version && row.content_hash === notice.content_hash) };
    if (existingAck.rows.length) return res.json({ acknowledged: true, version: notice.version, sha256: notice.content_hash });
    const receipt = crypto.randomBytes(32).toString('base64url');
    const receiptHash = crypto.createHash('sha256').update(receipt).digest('hex');
    const presentedAt = Date.now();
    await withTransaction(client => client.query(
      `INSERT INTO privacy_presentation_receipts
        (receipt_hash,user_id,notice_version,content_hash,presented_at,expires_at)
       VALUES ($1,$2,$3,$4,$5,$6)`,
      [receiptHash, req.user.id, notice.version, notice.content_hash, presentedAt, presentedAt + RECEIPT_TTL_MS]
    ));
    return res.json({ version: notice.version, sha256: notice.content_hash, content: notice.content, presented_at: presentedAt, receipt });
  } catch (error) {
    if (error && error.code === 'NO_ACTIVE_PRIVACY_NOTICE') {
      return res.json({ notice_required: false, acknowledged: false, code: 'NO_CURRENT_PUBLISHED_NOTICE' });
    }
    return res.status(503).json({ error: 'Published privacy document unavailable' });
  }
});

router.post('/acknowledge', requireAuth, async (req, res) => {
  try {
    const receipt = typeof req.body?.receipt === 'string' ? req.body.receipt : '';
    if (receipt.length < 32 || receipt.length > 128) return res.status(428).json({ code: 'PRIVACY_NOTICE_ACK_REQUIRED' });
    const notice = await getCurrentNotice();
    if (!publicationIsCurrent(notice)) return res.status(428).json({ code: 'PRIVACY_NOTICE_ACK_REQUIRED' });
    const receiptHash = crypto.createHash('sha256').update(receipt).digest('hex');
    const acknowledgedAt = Date.now();
    await withTransaction(async client => {
      const found = await client.query(
        `SELECT receipt_hash,user_id,notice_version,content_hash,presented_at,expires_at
           FROM privacy_presentation_receipts
          WHERE receipt_hash=$1 AND user_id=$2 AND consumed_at IS NULL AND expires_at>$3 FOR UPDATE`,
        [receiptHash, req.user.id, acknowledgedAt]
      );
      const row = found.rows[0];
      if (!row || row.notice_version !== notice.version || row.content_hash !== notice.content_hash || Number(row.expires_at) <= acknowledgedAt) {
        const error = new Error('Invalid privacy presentation receipt'); error.code = 'INVALID_RECEIPT'; throw error;
      }
      const current = await client.query(
        `SELECT 1 FROM privacy_notice_versions
          WHERE version=$1 AND content_hash=$2 AND is_active=TRUE AND publication_status='PUBLISHED' AND withdrawn_at IS NULL AND effective_at <= $3 LIMIT 1`,
        [notice.version, notice.content_hash, acknowledgedAt]
      );
      if (!current.rows.length && isPostgresActive()) {
        const error = new Error('Notice no longer current'); error.code = 'INVALID_RECEIPT'; throw error;
      }
      const consumed = await client.query(
        `UPDATE privacy_presentation_receipts SET consumed_at=$1
          WHERE receipt_hash=$2 AND user_id=$3 AND consumed_at IS NULL RETURNING presented_at`,
        [acknowledgedAt, receiptHash, req.user.id]
      );
      if (!consumed.rows.length) { const error = new Error('Receipt already consumed'); error.code = 'INVALID_RECEIPT'; throw error; }
      await recordAcknowledgement(client, req.user.id, { ...notice, presented_at: Number(row.presented_at) }, acknowledgedAt);
    });
    return res.json({ success: true, version: notice.version, sha256: notice.content_hash });
  } catch (error) {
    if (error && error.code === 'INVALID_RECEIPT') return res.status(428).json({ code: 'PRIVACY_NOTICE_ACK_REQUIRED' });
    return res.status(503).json({ error: 'Privacy acknowledgement could not be recorded.' });
  }
});

const requestsLimiter = require('express-rate-limit').rateLimit({ windowMs: 60 * 60 * 1000, limit: 10, standardHeaders: 'draft-7', legacyHeaders: false, keyGenerator: req => `user:${req.user ? req.user.id : req.ip}`, message: { error: 'Too many requests. Please try again later.' } });
router.post('/requests', requireAuth, requestsLimiter, async (req, res) => {
  const requestType = req.body?.request_type;
  const requestId = typeof req.body?.request_id === 'string' ? req.body.request_id : '';
  const correctionFields = requestType === 'CORRECTION'
    ? validateCorrectionFields(req.body?.correction_fields) : null;
  let statusToken = typeof req.body?.status_token === 'string' ? req.body.status_token : '';
  if (!['ACCESS', 'CORRECTION', 'ERASURE'].includes(requestType) || !validRequestId(requestId)) {
    return res.status(400).json({ error: 'A valid request type and request identifier are required.' });
  }
  if (requestType === 'CORRECTION' && !correctionFields) {
    return res.status(400).json({ error: 'A correction request must include supported profile fields.' });
  }
  if (statusToken && !STATUS_TOKEN_PATTERN.test(statusToken)) {
    return res.status(400).json({ error: 'A valid request status credential is required.' });
  }
  if (!statusToken) statusToken = crypto.randomBytes(32).toString('base64url');
  const statusTokenHash = hashRequestStatusToken(statusToken);
  const id = newId();
  const now = Date.now();
  try {
    if (requestType !== 'ERASURE' && !isPostgresActive()) {
      return res.status(503).json({ error: 'Privacy requests are temporarily unavailable. Please try again when the secure service is available.' });
    }
    if (requestType === 'ERASURE' && !isPostgresActive()) {
      return res.status(503).json({ error: 'Account deletion is temporarily unavailable. Please try again when the secure service is available.' });
    }
    let resultRecord;
    if (isPostgresActive()) {
      resultRecord = await withTransaction(async client => {
        const existing = await client.query(
          `SELECT id,request_type,status,status_token_hash,decision_reason_code FROM data_subject_requests
            WHERE request_id=$1 AND requester_id=$2 FOR UPDATE`, [requestId, req.user.id]
        );
        if (existing.rows.length) {
          const prior = existing.rows[0];
          if (prior.request_type !== requestType || prior.status_token_hash !== statusTokenHash) {
            const error = new Error('Request unavailable'); error.code = 'REQUEST_UNAVAILABLE'; throw error;
          }
          if (requestType === 'CORRECTION') {
            const priorProposal = await client.query(
              `SELECT proposed_fields FROM privacy_request_correction_proposals WHERE request_id=$1`, [prior.id]
            );
            if (!priorProposal.rows.length || JSON.stringify(priorProposal.rows[0].proposed_fields) !== JSON.stringify(correctionFields)) {
              const error = new Error('Request unavailable'); error.code = 'REQUEST_UNAVAILABLE'; throw error;
            }
          }
          return { id: prior.id, status: prior.status, request_type: prior.request_type,
            decision_reason_code: prior.decision_reason_code };
        }

        let status = 'PENDING';
        let reasonCode = null;
        if (requestType === 'ERASURE') {
          // Serialize the rare hold check with hold creation/release before any
          // member data is erased. A live legal hold leaves the account intact.
          await client.query('LOCK TABLE legal_holds IN SHARE MODE');
          const hold = await client.query(`SELECT 1 FROM legal_holds WHERE subject_ref=$1 AND status='ACTIVE' LIMIT 1`, [req.user.id]);
          if (hold.rows.length) { status = 'DEFERRED'; reasonCode = 'ACTIVE_HOLD'; }
        }
        await client.query(`INSERT INTO data_subject_requests (id,request_id,requester_id,request_type,status,decision_reason_code,submitted_at,updated_at,status_token_hash) VALUES ($1,$2,$3,$4,$5,$6,$7,$7,$8)`,
          [id, requestId, req.user.id, requestType, status, reasonCode, now, statusTokenHash]);
        await client.query(`INSERT INTO data_subject_request_events (id,request_id,actor_id,event,reason_code,created_at) VALUES ($1,$2,$3,$4,$5,$6)`,
          [newId(), id, req.user.id, status === 'DEFERRED' ? 'DEFERRED' : 'SUBMITTED', reasonCode || 'REQUEST_RECEIVED', now]);
        await client.query(`INSERT INTO data_subject_request_revisions (request_id,revision,request_type,actor_id,created_at) VALUES ($1,1,$2,$3,$4)`,
          [id, requestType, req.user.id, now]);
        if (requestType === 'CORRECTION') {
          if (Object.prototype.hasOwnProperty.call(correctionFields, 'campus_id')) {
            const campus = await client.query('SELECT 1 FROM campuses WHERE id=$1 AND is_active=TRUE', [correctionFields.campus_id]);
            if (!campus.rows.length) {
              const error = new Error('Unsupported correction'); error.code = 'INVALID_CORRECTION'; throw error;
            }
          }
          await client.query(
            `INSERT INTO privacy_request_correction_proposals (request_id,proposed_fields,submitted_by,submitted_at)
             VALUES ($1,$2::jsonb,$3,$4)`, [id, JSON.stringify(correctionFields), req.user.id, now]
          );
        }
        if (requestType === 'ERASURE' && status !== 'DEFERRED') {
          const { queuedUploadCount } = await eraseMemberData(client, req.user.id, now, id);
          status = queuedUploadCount ? 'CLEANUP_PENDING' : 'COMPLETED';
          reasonCode = queuedUploadCount ? 'UPLOAD_CLEANUP_PENDING' : 'ERASURE_COMPLETED';
          await client.query(`UPDATE data_subject_requests SET status=$2,decision_reason_code=$3,updated_at=$4 WHERE id=$1`, [id, status, reasonCode, now]);
          await client.query(`INSERT INTO data_subject_request_events (id,request_id,actor_id,event,reason_code,created_at) VALUES ($1,$2,$3,$4,$5,$6)`,
            [newId(), id, req.user.id, status === 'COMPLETED' ? 'COMPLETED' : 'CLEANUP_PENDING', reasonCode, now]);
        }
        return { id, status, request_type: requestType, decision_reason_code: reasonCode };
      });
      if (requestType === 'ERASURE' && resultRecord.status === 'CLEANUP_PENDING') {
        try { await processPendingUploadCleanups({ requestInternalId: resultRecord.id, limit: 50 }); }
        catch (_) { /* durable queue and request status remain pending for the worker retry */ }
      }
      if (requestType === 'ERASURE') {
        const current = await query(`SELECT status,decision_reason_code FROM data_subject_requests WHERE id=$1`, [resultRecord.id]);
        resultRecord.status = current.rows[0]?.status || resultRecord.status;
        resultRecord.decision_reason_code = current.rows[0]?.decision_reason_code || resultRecord.decision_reason_code;
      }
    } else {
      const status = 'PENDING';
      memoryStore.data_subject_requests.push({ id, request_id: requestId, requester_id: req.user.id, request_type: requestType, status, status_token_hash: statusTokenHash, decision_reason_code: null, submitted_at: now, updated_at: now });
      memoryStore.data_subject_request_events.push({ id: newId(), request_id: id, actor_id: req.user.id, event: 'SUBMITTED', reason_code: 'REQUEST_RECEIVED', created_at: now });
      memoryStore.data_subject_request_revisions.push({ request_id: id, revision: 1, request_type: requestType, actor_id: req.user.id, created_at: now });
      resultRecord = { id, status, request_type: requestType, decision_reason_code: null };
    }
    const publicStatus = publicRequestStatus(resultRecord.status);
    const statusCode = publicStatus === 'completed' ? 200 : 202;
    return res.status(statusCode).json({ received: true, request_id: requestId, status: publicStatus,
      account_disabled: accountDisabledForRequest(resultRecord), status_token: statusToken });
  } catch (error) {
    if (error && error.code === 'REQUEST_UNAVAILABLE') return res.status(404).json({ error: 'Request not found.' });
    if (error && error.code === 'INVALID_CORRECTION') return res.status(400).json({ error: 'The requested campus is unavailable.' });
    return res.status(503).json({ error: 'The request could not be recorded at this time.' });
  }
});

router.get('/requests/:requestId', optionalAuth, async (req, res) => {
  try {
    const requestId = req.params.requestId;
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(requestId || '')) {
      return res.status(404).json({ error: 'Request not found.' });
    }
    const statusToken = typeof req.get === 'function' ? req.get('X-Request-Status-Token') :
      req.headers?.['x-request-status-token'];
    const statusHash = typeof statusToken === 'string' && STATUS_TOKEN_PATTERN.test(statusToken)
      ? hashRequestStatusToken(statusToken) : null;
    let row;
    if (isPostgresActive()) {
      let result;
      if (statusHash) {
        result = await query(`SELECT request_id,status,request_type,submitted_at,decision_reason_code FROM data_subject_requests WHERE request_id=$1 AND status_token_hash=$2`, [requestId, statusHash]);
      } else if (req.user) {
        result = await query(`SELECT request_id,status,request_type,submitted_at,decision_reason_code FROM data_subject_requests WHERE request_id=$1 AND requester_id=$2`, [requestId, req.user.id]);
      } else {
        return res.status(404).json({ error: 'Request not found.' });
      }
      row = result.rows[0];
    } else {
      row = memoryStore.data_subject_requests.find(item => item.request_id === requestId &&
        (statusHash ? item.status_token_hash === statusHash : req.user && item.requester_id === req.user.id));
    }
    if (!row) return res.status(404).json({ error: 'Request not found.' });
    if (typeof res.set === 'function') res.set('Cache-Control', 'private, no-store');
    return res.json({ request_id: row.request_id, status: publicRequestStatus(row.status),
      request_type: row.request_type, account_disabled: accountDisabledForRequest(row), submitted_at: row.submitted_at });
  } catch (_) { return res.status(503).json({ error: 'Request status is temporarily unavailable.' }); }
});

router.get('/review/requests', requireAuth, async (req, res) => {
  res.set('Cache-Control', 'private, no-store');
  try {
    const requests = await withPrivacyReviewer(req, async client => {
      const result = await client.query(
        `SELECT request_id,request_type,status,submitted_at,updated_at,assigned_to,verified_at
           FROM data_subject_requests
          WHERE request_type IN ('ACCESS','CORRECTION') AND status IN ('PENDING','IN_REVIEW')
          ORDER BY submitted_at,request_id LIMIT 100`
      );
      await writeAudit(client, { actorId: req.user.id, action: 'privacy.request.queue.read',
        resourceType: 'DATA_SUBJECT_REQUEST_QUEUE', resourceId: '', reason: 'ADMIN_READ' });
      return result.rows;
    });
    return res.json({ requests });
  } catch (error) {
    if (error instanceof PhaseBError) return res.status(error.status).json({ code: error.code, error: error.message });
    return res.status(503).json({ error: 'The privacy request queue is unavailable.' });
  }
});

router.post('/review/requests/:requestId/assign', requireAuth, async (req, res) => {
  const now = Date.now();
  try {
    const assigned = await withPrivacyReviewer(req, async client => {
      const request = await getReviewRequest(client, req.params.requestId);
      if (!['PENDING', 'IN_REVIEW'].includes(request.status)) throw new PhaseBError(409, 'REQUEST_STATE', 'Request is not awaiting review');
      if (request.assigned_to && request.assigned_to !== req.user.id) throw new PhaseBError(409, 'REQUEST_ASSIGNED', 'Request is assigned to another reviewer');
      await client.query('UPDATE data_subject_requests SET assigned_to=$2,updated_at=$3 WHERE id=$1',
        [request.id, req.user.id, now]);
      await addPrivacyWorkEvent(client, { requestInternalId: request.id, actorId: req.user.id,
        targetUserId: req.user.id, event: 'ASSIGNED', reasonCode: 'PRIVACY_TRIAGE', now });
      await writeAudit(client, { actorId: req.user.id, action: 'privacy.request.assign',
        resourceType: 'DATA_SUBJECT_REQUEST', resourceId: request.request_id,
        requestId: request.request_id, reason: 'PRIVACY_TRIAGE', createdAt: now });
      return { request_id: request.request_id, assigned: true };
    });
    return res.json(assigned);
  } catch (error) {
    if (error instanceof PhaseBError) return res.status(error.status).json({ code: error.code, error: error.message });
    return res.status(503).json({ error: 'The privacy request could not be assigned.' });
  }
});

router.post('/review/requests/:requestId/verify', requireAuth, async (req, res) => {
  const methodCode = typeof req.body?.method_code === 'string' ? req.body.method_code.trim() : '';
  const now = Date.now();
  if (!/^[A-Z][A-Z0-9_]{2,63}$/.test(methodCode)) return res.status(400).json({ error: 'An approved verification method is required.' });
  try {
    const verified = await withPrivacyReviewer(req, async client => {
      const request = await getReviewRequest(client, req.params.requestId);
      if (request.assigned_to !== req.user.id || !['PENDING', 'IN_REVIEW'].includes(request.status)) {
        throw new PhaseBError(409, 'REQUEST_STATE', 'Request is not assigned for verification');
      }
      if (request.verified_at) throw new PhaseBError(409, 'ALREADY_VERIFIED', 'Request identity has already been verified');
      const method = await client.query(
        `SELECT code FROM privacy_verification_methods
          WHERE code=$1 AND active=TRUE AND approval_reference IS NOT NULL`, [methodCode]
      );
      if (!method.rows.length) throw new PhaseBError(409, 'VERIFICATION_METHOD_UNAVAILABLE', 'Approved identity verification is unavailable');
      await client.query(
        `UPDATE data_subject_requests SET status='IN_REVIEW',verified_at=$2,verified_by=$3,
           verification_method=$4,updated_at=$2 WHERE id=$1`,
        [request.id, now, req.user.id, methodCode]
      );
      await addPrivacyWorkEvent(client, { requestInternalId: request.id, actorId: req.user.id,
        event: 'IDENTITY_VERIFIED', reasonCode: 'IDENTITY_CHECKED', now });
      await writeAudit(client, { actorId: req.user.id, action: 'privacy.request.identity_verified',
        resourceType: 'DATA_SUBJECT_REQUEST', resourceId: request.request_id,
        requestId: request.request_id, reason: 'IDENTITY_CHECKED', createdAt: now });
      return { request_id: request.request_id, verified: true, status: 'under_review' };
    });
    return res.json(verified);
  } catch (error) {
    if (error instanceof PhaseBError) return res.status(error.status).json({ code: error.code, error: error.message });
    return res.status(503).json({ error: 'The privacy request could not be verified.' });
  }
});

router.post('/review/requests/:requestId/access/complete', requireAuth, async (req, res) => {
  const decisionReference = typeof req.body?.decision_reference === 'string' ? req.body.decision_reference.trim() : '';
  const reasonCode = typeof req.body?.reason_code === 'string' ? req.body.reason_code.trim() : '';
  const now = Date.now();
  if (!/^[A-Za-z0-9._:/-]{3,128}$/.test(decisionReference) || !/^[A-Z][A-Z0-9_]{2,39}$/.test(reasonCode)) {
    return res.status(400).json({ error: 'A reviewed fulfillment reference and reason code are required.' });
  }
  try {
    const completed = await withPrivacyReviewer(req, async client => {
      const request = await getReviewRequest(client, req.params.requestId);
      if (request.request_type !== 'ACCESS' || request.status !== 'IN_REVIEW' ||
          request.assigned_to !== req.user.id || !request.verified_at) {
        throw new PhaseBError(409, 'REQUEST_STATE', 'Verified access request is not ready for fulfillment');
      }
      await client.query(
        `UPDATE data_subject_requests SET status='COMPLETED',completed_at=$2,completed_by=$3,
           fulfillment_scope='APP_ACCOUNT_FIRST_PARTY_V1',decision_reason_code=$4,updated_at=$2 WHERE id=$1`,
        [request.id, now, req.user.id, reasonCode]
      );
      await addPrivacyWorkEvent(client, { requestInternalId: request.id, actorId: req.user.id,
        event: 'ACCESS_FULFILLED', reasonCode, decisionReference, now });
      await writeAudit(client, { actorId: req.user.id, action: 'privacy.request.access_fulfilled',
        resourceType: 'DATA_SUBJECT_REQUEST', resourceId: request.request_id,
        requestId: request.request_id, reason: reasonCode, createdAt: now });
      return { request_id: request.request_id, status: 'completed',
        fulfillment_scope: 'APP_ACCOUNT_FIRST_PARTY_V1' };
    });
    return res.json(completed);
  } catch (error) {
    if (error instanceof PhaseBError) return res.status(error.status).json({ code: error.code, error: error.message });
    return res.status(503).json({ error: 'The access request could not be fulfilled.' });
  }
});

router.post('/review/requests/:requestId/correction/complete', requireAuth, async (req, res) => {
  const decisionReference = typeof req.body?.decision_reference === 'string' ? req.body.decision_reference.trim() : '';
  const reasonCode = typeof req.body?.reason_code === 'string' ? req.body.reason_code.trim() : '';
  const now = Date.now();
  if (!/^[A-Za-z0-9._:/-]{3,128}$/.test(decisionReference) || !/^[A-Z][A-Z0-9_]{2,39}$/.test(reasonCode)) {
    return res.status(400).json({ error: 'A qualified review reference and reason code are required.' });
  }
  try {
    const completed = await withPrivacyReviewer(req, async client => {
      const request = await getReviewRequest(client, req.params.requestId);
      if (request.request_type !== 'CORRECTION' || request.status !== 'IN_REVIEW' ||
          request.assigned_to !== req.user.id || !request.verified_at) {
        throw new PhaseBError(409, 'REQUEST_STATE', 'Verified correction request is not ready for review');
      }
      const proposal = await client.query(
        `SELECT proposed_fields FROM privacy_request_correction_proposals WHERE request_id=$1`, [request.id]
      );
      const fields = proposal.rows[0]?.proposed_fields;
      if (!fields || !Object.keys(fields).length || Object.keys(fields).some(key => !['name', 'campus_id', 'bio'].includes(key))) {
        throw new PhaseBError(409, 'CORRECTION_UNAVAILABLE', 'Correction proposal is unavailable');
      }
      if (Object.prototype.hasOwnProperty.call(fields, 'campus_id')) {
        const campus = await client.query('SELECT 1 FROM campuses WHERE id=$1 AND is_active=TRUE', [fields.campus_id]);
        if (!campus.rows.length) throw new PhaseBError(409, 'CORRECTION_UNAVAILABLE', 'Correction proposal is unavailable');
      }
      const assignments = [];
      const values = [request.requester_id];
      for (const key of ['name', 'campus_id', 'bio']) {
        if (!Object.prototype.hasOwnProperty.call(fields, key)) continue;
        values.push(fields[key]);
        assignments.push(`${key}=$${values.length}`);
      }
      values.push(now);
      await client.query(`UPDATE users SET ${assignments.join(',')},updated_at=$${values.length} WHERE id=$1`, values);
      await client.query(
        `UPDATE data_subject_requests SET status='COMPLETED',completed_at=$2,completed_by=$3,
           fulfillment_scope='PROFILE_FIELDS_V1',decision_reason_code=$4,updated_at=$2 WHERE id=$1`,
        [request.id, now, req.user.id, reasonCode]
      );
      const payloadHash = crypto.createHash('sha256').update(JSON.stringify(fields)).digest('hex');
      await addPrivacyWorkEvent(client, { requestInternalId: request.id, actorId: req.user.id,
        event: 'CORRECTION_APPLIED', reasonCode, decisionReference, payloadHash, now });
      await client.query('DELETE FROM privacy_request_correction_proposals WHERE request_id=$1', [request.id]);
      await writeAudit(client, { actorId: req.user.id, action: 'privacy.request.correction_applied',
        resourceType: 'DATA_SUBJECT_REQUEST', resourceId: request.request_id,
        requestId: request.request_id, reason: reasonCode, createdAt: now });
      return { request_id: request.request_id, status: 'completed',
        fields_applied: Object.keys(fields).sort(), fulfillment_scope: 'PROFILE_FIELDS_V1' };
    });
    return res.json(completed);
  } catch (error) {
    if (error instanceof PhaseBError) return res.status(error.status).json({ code: error.code, error: error.message });
    return res.status(503).json({ error: 'The correction request could not be completed.' });
  }
});

router.post('/review/requests/:requestId/reject', requireAuth, async (req, res) => {
  const decisionReference = typeof req.body?.decision_reference === 'string' ? req.body.decision_reference.trim() : '';
  const reasonCode = typeof req.body?.reason_code === 'string' ? req.body.reason_code.trim() : '';
  const now = Date.now();
  if (!/^[A-Za-z0-9._:/-]{3,128}$/.test(decisionReference) || !/^[A-Z][A-Z0-9_]{2,39}$/.test(reasonCode)) {
    return res.status(400).json({ error: 'A reviewed decision reference and reason code are required.' });
  }
  try {
    const rejected = await withPrivacyReviewer(req, async client => {
      const request = await getReviewRequest(client, req.params.requestId);
      if (request.assigned_to !== req.user.id || !['PENDING', 'IN_REVIEW'].includes(request.status)) {
        throw new PhaseBError(409, 'REQUEST_STATE', 'Request is not assigned for review');
      }
      let payloadHash = null;
      if (request.request_type === 'CORRECTION') {
        const proposal = await client.query(
          'SELECT proposed_fields FROM privacy_request_correction_proposals WHERE request_id=$1', [request.id]
        );
        if (proposal.rows[0]) payloadHash = crypto.createHash('sha256')
          .update(JSON.stringify(proposal.rows[0].proposed_fields)).digest('hex');
      }
      await client.query(
        `UPDATE data_subject_requests SET status='REJECTED',decision_reason_code=$2,
           completed_at=$3,completed_by=$4,updated_at=$3 WHERE id=$1`,
        [request.id, reasonCode, now, req.user.id]
      );
      await addPrivacyWorkEvent(client, { requestInternalId: request.id, actorId: req.user.id,
        event: request.request_type === 'CORRECTION' ? 'CORRECTION_REJECTED' : 'REQUEST_REJECTED',
        reasonCode, decisionReference, payloadHash, now });
      if (request.request_type === 'CORRECTION') {
        await client.query('DELETE FROM privacy_request_correction_proposals WHERE request_id=$1', [request.id]);
      }
      await writeAudit(client, { actorId: req.user.id, action: 'privacy.request.reject',
        resourceType: 'DATA_SUBJECT_REQUEST', resourceId: request.request_id,
        requestId: request.request_id, reason: reasonCode, createdAt: now });
      return { request_id: request.request_id, status: 'rejected' };
    });
    return res.json(rejected);
  } catch (error) {
    if (error instanceof PhaseBError) return res.status(error.status).json({ code: error.code, error: error.message });
    return res.status(503).json({ error: 'The privacy request could not be rejected.' });
  }
});

router.get('/requests/:requestId/access-export', async (req, res) => {
  res.set('Cache-Control', 'private, no-store');
  res.set('Pragma', 'no-cache');
  const statusToken = typeof req.get === 'function' ? req.get('X-Request-Status-Token') : '';
  if (!validRequestId(req.params.requestId) || typeof statusToken !== 'string' || !STATUS_TOKEN_PATTERN.test(statusToken)) {
    return res.status(404).json({ error: 'Request not found.' });
  }
  const now = Date.now();
  try {
    const result = await withTransaction(async client => {
      const found = await client.query(
        `SELECT id,requester_id,status,request_type,fulfillment_scope
           FROM data_subject_requests WHERE request_id=$1 AND status_token_hash=$2 FOR UPDATE`,
        [req.params.requestId, hashRequestStatusToken(statusToken)]
      );
      const request = found.rows[0];
      if (!request || request.request_type !== 'ACCESS' || request.status !== 'COMPLETED' ||
          request.fulfillment_scope !== 'APP_ACCOUNT_FIRST_PARTY_V1') return null;
      const account = await client.query(
        `SELECT id,phone,name,campus_id,role,avatar_url,bio,xp,streak,is_active,created_at,updated_at
           FROM users WHERE id=$1`, [request.requester_id]
      );
      if (!account.rows.length) return null;
      const posts = await client.query(
        `SELECT id,type,title,content,group_id,created_at,updated_at,
                (media_url IS NOT NULL AND media_url <> '') AS has_attachment
           FROM community_posts WHERE author_id=$1 ORDER BY created_at,id`, [request.requester_id]);
      const comments = await client.query(
        `SELECT id,post_id,content,created_at FROM post_comments WHERE author_id=$1 ORDER BY created_at,id`, [request.requester_id]);
      const prayers = await client.query(
        `SELECT id,title,content,is_anonymous,visibility,is_answered,testimony,created_at,updated_at
           FROM prayers WHERE author_id=$1 ORDER BY created_at,id`, [request.requester_id]);
      const consent = await client.query(
        `SELECT purpose_key,wording_version,wording_hash,decision,channel,created_at
           FROM consent_events WHERE user_id=$1 ORDER BY created_at,id`, [request.requester_id]);
      const requestHistory = await client.query(
        `SELECT request_id,request_type,status,submitted_at,updated_at,decision_reason_code
           FROM data_subject_requests WHERE requester_id=$1 ORDER BY submitted_at,request_id`, [request.requester_id]);
      await addPrivacyWorkEvent(client, { requestInternalId: request.id, actorId: request.requester_id,
        event: 'ACCESS_EXPORTED', reasonCode: 'REQUESTER_DOWNLOAD', now });
      return {
        generated_at: now,
        scope: 'APP_ACCOUNT_FIRST_PARTY_V1',
        complete_account_copy: false,
        included: ['account profile fields', 'authored community posts and comments', 'authored prayer requests', 'recorded consent choices', 'privacy request history'],
        excluded_pending_inventory: ['private messages', 'photo or audio file contents', 'membership review files', 'third-party service records', 'server and network logs', 'backups'],
        account: account.rows[0],
        authored_posts: posts.rows,
        authored_comments: comments.rows,
        authored_prayers: prayers.rows,
        consent_choices: consent.rows,
        privacy_requests: requestHistory.rows
      };
    });
    if (!result) return res.status(404).json({ error: 'Request not found.' });
    return res.json(result);
  } catch (_) { return res.status(503).json({ error: 'The access export is temporarily unavailable.' }); }
});

router.post('/consent/:purposeKey', requireAuth, async (req, res) => {
  const decision = req.body?.decision;
  if (!['GRANTED', 'DECLINED', 'WITHDRAWN'].includes(decision)) return res.status(400).json({ error: 'A valid consent choice is required.' });
  try {
    const accepted = await withTransaction(client => recordConsentChoice(client, {
      userId: req.user.id, purposeKey: req.params.purposeKey, decision, channel: 'ANDROID', now: Date.now()
    }));
    if (!accepted) return res.status(404).json({ error: 'Consent purpose unavailable.' });
    return res.json({ success: true });
  } catch (_) { return res.status(503).json({ error: 'Consent choice is temporarily unavailable.' }); }
});

router.post('/public-policy/:version/publish', requireAuth, async (req, res) => {
  const { approval_reference: approvalReference, reason_code: reasonCode } = req.body || {};
  if (typeof reasonCode !== 'string' || !/^[A-Z0-9_]{2,64}$/.test(reasonCode)) {
    return res.status(400).json({ error: 'A reason code is required.' });
  }
  try {
    const privilegedToken = req.get('X-Privileged-Session') || '';
    const now = Date.now();
    await withTransaction(async client => {
      if (!privilegedToken) throw new PhaseBError(401, 'STEP_UP_REQUIRED', 'Fresh administrator authentication is required');
      await requireAdminAuthority(client, { userId: req.user.id, authToken: req.token, privilegedToken, capability: 'privacy.document.publish', scope: 'global', lock: true });
      const selected = await client.query(`SELECT * FROM privacy_policy_versions WHERE version=$1 AND document_kind='PUBLIC_POLICY' FOR UPDATE`, [req.params.version]);
      const document = selected.rows[0];
      if (!document || document.publication_status !== 'DRAFT') throw new PhaseBError(409, 'PUBLICATION_UNAVAILABLE', 'Privacy document publication is unavailable');
      const documentPath = path.resolve(PROJECT_ROOT, document.document_path);
      const relative = path.relative(PUBLIC_POLICY_ROOT, documentPath);
      if (relative.startsWith('..') || path.isAbsolute(relative)) throw new PhaseBError(409, 'PUBLICATION_UNAVAILABLE', 'Privacy document publication is unavailable');
      const content = fs.readFileSync(documentPath, 'utf8');
      if (crypto.createHash('sha256').update(content, 'utf8').digest('hex') !== String(document.content_hash).trim()) {
        throw new PhaseBError(409, 'PUBLICATION_UNAVAILABLE', 'Privacy document publication is unavailable');
      }
      if (typeof approvalReference !== 'string' || !approvalReference.trim()) {
        throw new PhaseBError(400, 'APPROVAL_REFERENCE_REQUIRED', 'A supplied approval reference is required');
      }
      await client.query(`UPDATE privacy_policy_versions SET publication_status='SUPERSEDED',is_active=FALSE WHERE document_kind='PUBLIC_POLICY' AND publication_status='PUBLISHED' AND is_active=TRUE`);
      await client.query(`UPDATE privacy_policy_versions SET publication_status='PUBLISHED',effective_at=$2,is_active=TRUE,approval_reference=$3 WHERE version=$1`, [document.version, now, approvalReference.trim()]);
      await client.query(`INSERT INTO privacy_publication_events (id,document_version,event,actor_id,actor_role,decision_reference,reason_code,created_at) VALUES ($1,$2,'PUBLISHED',$3,$4,$5,$6,$7)`, [newId(), document.version, req.user.id, req.user.role || 'USER', approvalReference.trim(), reasonCode, now]);
    });
    return res.json({ success: true, version: req.params.version, effective_at: now });
  } catch (error) {
    if (error && error.code === 'PUBLICATION_UNAVAILABLE') return res.status(409).json({ error: 'Privacy document publication is unavailable.' });
    if (error instanceof PhaseBError) return res.status(error.status).json({ code: error.code, error: error.message });
    return res.status(503).json({ error: 'Privacy document publication is unavailable.' });
  }
});

router.post('/public-policy/:version/withdraw', requireAuth, async (req, res) => {
  const { reason_code: reasonCode, decision_reference: decisionReference } = req.body || {};
  if (typeof reasonCode !== 'string' || !/^[A-Z0-9_]{2,64}$/.test(reasonCode)) return res.status(400).json({ error: 'A reason code is required.' });
  try {
    const privilegedToken = req.get('X-Privileged-Session') || '';
    const now = Date.now();
    await withTransaction(async client => {
      if (!privilegedToken) throw new PhaseBError(401, 'STEP_UP_REQUIRED', 'Fresh administrator authentication is required');
      await requireAdminAuthority(client, { userId: req.user.id, authToken: req.token, privilegedToken, capability: 'privacy.document.publish', scope: 'global', lock: true });
      const selected = await client.query(`SELECT version FROM privacy_policy_versions WHERE version=$1 AND document_kind='PUBLIC_POLICY' AND publication_status='PUBLISHED' AND is_active=TRUE FOR UPDATE`, [req.params.version]);
      if (!selected.rows.length) throw new PhaseBError(409, 'PUBLICATION_UNAVAILABLE', 'Privacy document publication is unavailable');
      await client.query(`UPDATE privacy_policy_versions SET publication_status='WITHDRAWN',withdrawn_at=$2,is_active=FALSE WHERE version=$1`, [req.params.version, now]);
      await client.query(`INSERT INTO privacy_publication_events (id,document_version,event,actor_id,actor_role,decision_reference,reason_code,created_at) VALUES ($1,$2,'WITHDRAWN',$3,$4,$5,$6,$7)`, [newId(), req.params.version, req.user.id, req.user.role || 'USER', typeof decisionReference === 'string' ? decisionReference : null, reasonCode, now]);
    });
    return res.json({ success: true, version: req.params.version, withdrawn_at: now });
  } catch (error) {
    if (error instanceof PhaseBError) return res.status(error.status).json({ code: error.code, error: error.message });
    return res.status(503).json({ error: 'Privacy document publication is unavailable.' });
  }
});

module.exports = router;
