'use strict';

const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { isPostgresActive, query, withTransaction } = require('../db');

const DEFAULT_BATCH_SIZE = 8;
const RETRY_BASE_MS = 60 * 1000;
const RETRY_MAX_MS = 24 * 60 * 60 * 1000;
const HOLD_RETRY_MS = 5 * 60 * 1000;
const FILE_NAME = /^att_[A-Za-z0-9_.-]{1,123}$/;

function uploadsDirectory() {
  return path.resolve(process.env.PERAZIM_UPLOADS_DIR || path.join(__dirname, '../../uploads'));
}

function retryDelay(attemptCount) {
  const exponent = Math.max(0, Math.min(10, Number(attemptCount) - 1));
  return Math.min(RETRY_MAX_MS, RETRY_BASE_MS * (2 ** exponent));
}

function cleanupCode(error) {
  if (error && ['UNSAFE_FILE_REFERENCE', 'SHARED_REFERENCE', 'ACTIVE_LEGAL_HOLD'].includes(error.cleanupCode)) {
    return error.cleanupCode;
  }
  return 'STORAGE_UNAVAILABLE';
}

function cleanupError(code) {
  const error = new Error('Upload cleanup could not safely complete');
  error.cleanupCode = code;
  return error;
}

async function unlinkOwnedUpload(filename, directory = uploadsDirectory(), fsApi = fs.promises) {
  if (typeof filename !== 'string' || !FILE_NAME.test(filename) || path.basename(filename) !== filename) {
    throw cleanupError('UNSAFE_FILE_REFERENCE');
  }

  const root = path.resolve(directory);
  let rootStat;
  try { rootStat = await fsApi.lstat(root); } catch (_) { throw cleanupError('STORAGE_UNAVAILABLE'); }
  if (!rootStat.isDirectory() || rootStat.isSymbolicLink()) throw cleanupError('UNSAFE_FILE_REFERENCE');

  let realRoot;
  try { realRoot = await fsApi.realpath(root); } catch (_) { throw cleanupError('STORAGE_UNAVAILABLE'); }
  const filePath = path.resolve(realRoot, filename);
  if (path.dirname(filePath) !== realRoot) throw cleanupError('UNSAFE_FILE_REFERENCE');

  let fileStat;
  try { fileStat = await fsApi.lstat(filePath); } catch (error) {
    if (error && error.code === 'ENOENT') return; // A prior attempt removed it before the DB commit.
    throw cleanupError('STORAGE_UNAVAILABLE');
  }
  if (fileStat.isSymbolicLink() || !fileStat.isFile()) throw cleanupError('UNSAFE_FILE_REFERENCE');
  try { await fsApi.unlink(filePath); } catch (error) {
    if (error && error.code === 'ENOENT') return;
    throw cleanupError('STORAGE_UNAVAILABLE');
  }
}

async function setRequestState(client, requestId, status, reasonCode, now) {
  const updated = await client.query(
    `UPDATE data_subject_requests SET status=$2,decision_reason_code=$3,updated_at=$4
      WHERE id=$1 AND status IS DISTINCT FROM $2 RETURNING requester_id`,
    [requestId, status, reasonCode, now]
  );
  if (!updated.rows.length) return;
  const event = status === 'COMPLETED' ? 'COMPLETED' : status === 'DEFERRED' ? 'DEFERRED' : 'CLEANUP_PENDING';
  await client.query(
    `INSERT INTO data_subject_request_events (id,request_id,actor_id,event,reason_code,created_at)
     VALUES ($1,$2,$3,$4,$5,$6)`,
    [crypto.randomUUID(), requestId, updated.rows[0].requester_id, event, reasonCode, now]
  );
}

async function processPendingUploadCleanups({
  requestInternalId = null,
  limit = DEFAULT_BATCH_SIZE,
  directory = uploadsDirectory(),
  fsApi = fs.promises,
  now = Date.now,
  db = { query, withTransaction, isPostgresActive }
} = {}) {
  if (!db.isPostgresActive()) return { attempted: 0, completed: 0, pending: 0 };
  const batchLimit = Math.max(1, Math.min(50, Math.floor(Number(limit) || DEFAULT_BATCH_SIZE)));
  const instant = typeof now === 'function' ? now() : Number(now);

  return db.withTransaction(async client => {
    // Prevent a new hold from racing between the check and byte removal. This
    // rare path holds a read lock only for the bounded cleanup batch.
    await client.query('LOCK TABLE legal_holds IN SHARE MODE');
    const jobs = await client.query(
      `SELECT j.id,j.request_id,j.filename,j.attempt_count,r.requester_id
         FROM privacy_erasure_upload_cleanup j
         JOIN data_subject_requests r ON r.id=j.request_id
        WHERE j.status='PENDING' AND j.next_attempt_at <= $1
          AND r.request_type='ERASURE' AND r.status IN ('CLEANUP_PENDING','DEFERRED')
          AND ($2::uuid IS NULL OR j.request_id=$2)
        ORDER BY j.created_at,j.id
        LIMIT $3 FOR UPDATE OF j SKIP LOCKED`,
      [instant, requestInternalId, batchLimit]
    );

    let completed = 0;
    for (const job of jobs.rows) {
      const hold = await client.query(
        `SELECT 1 FROM legal_holds WHERE subject_ref=$1 AND status='ACTIVE' LIMIT 1`,
        [job.requester_id]
      );
      if (hold.rows.length) {
        const attempt = Number(job.attempt_count || 0) + 1;
        await client.query(
          `UPDATE privacy_erasure_upload_cleanup
              SET attempt_count=$2,next_attempt_at=$3,last_error_code='ACTIVE_LEGAL_HOLD'
            WHERE id=$1 AND status='PENDING'`,
          [job.id, attempt, instant + HOLD_RETRY_MS]
        );
        await setRequestState(client, job.request_id, 'DEFERRED', 'ACTIVE_HOLD_AFTER_ERASURE', instant);
        continue;
      }

      const shared = await client.query('SELECT 1 FROM community_media WHERE filename=$1 LIMIT 1', [job.filename]);
      if (shared.rows.length) {
        const attempt = Number(job.attempt_count || 0) + 1;
        await client.query(
          `UPDATE privacy_erasure_upload_cleanup
              SET attempt_count=$2,next_attempt_at=$3,last_error_code='SHARED_REFERENCE'
            WHERE id=$1 AND status='PENDING'`,
          [job.id, attempt, instant + RETRY_MAX_MS]
        );
        await setRequestState(client, job.request_id, 'CLEANUP_PENDING', 'UPLOAD_REFERENCE_REVIEW', instant);
        continue;
      }

      try {
        await unlinkOwnedUpload(job.filename, directory, fsApi);
      } catch (error) {
        const code = cleanupCode(error);
        const attempt = Number(job.attempt_count || 0) + 1;
        await client.query(
          `UPDATE privacy_erasure_upload_cleanup
              SET attempt_count=$2,next_attempt_at=$3,last_error_code=$4
            WHERE id=$1 AND status='PENDING'`,
          [job.id, attempt, instant + retryDelay(attempt), code]
        );
        await setRequestState(client, job.request_id, 'CLEANUP_PENDING', 'UPLOAD_CLEANUP_PENDING', instant);
        continue;
      }

      await client.query(
        `UPDATE privacy_erasure_upload_cleanup
            SET status='COMPLETED',attempt_count=attempt_count+1,last_error_code=NULL,completed_at=$2
          WHERE id=$1 AND status='PENDING'`,
        [job.id, instant]
      );
      completed++;
      const remaining = await client.query(
        `SELECT 1 FROM privacy_erasure_upload_cleanup WHERE request_id=$1 AND status='PENDING' LIMIT 1`,
        [job.request_id]
      );
      await setRequestState(client, job.request_id,
        remaining.rows.length ? 'CLEANUP_PENDING' : 'COMPLETED',
        remaining.rows.length ? 'UPLOAD_CLEANUP_PENDING' : 'ERASURE_COMPLETED', instant);
    }
    return { attempted: jobs.rows.length, completed, pending: jobs.rows.length - completed };
  });
}

function startErasureUploadCleanupWorker({ intervalMs = 60 * 1000, logger = console } = {}) {
  if (!isPostgresActive()) return { stop() {} };
  let running = false;
  let stopped = false;
  const run = async () => {
    if (running || stopped || !isPostgresActive()) return;
    running = true;
    try { await processPendingUploadCleanups(); }
    catch (error) {
      const category = error && /^\d{5}$/.test(String(error.code || '')) ? 'DATABASE_UNAVAILABLE' : 'CLEANUP_UNAVAILABLE';
      logger.error(JSON.stringify({ event: 'erasure_upload_cleanup_worker_failed', category }));
    } finally { running = false; }
  };
  const timer = setInterval(run, Math.max(10_000, Number(intervalMs) || 60_000));
  if (typeof timer.unref === 'function') timer.unref();
  run(); // Reclaim durable pending work after restart.
  return { stop() { stopped = true; clearInterval(timer); } };
}

module.exports = {
  unlinkOwnedUpload,
  processPendingUploadCleanups,
  startErasureUploadCleanupWorker,
  retryDelay,
  uploadsDirectory
};
