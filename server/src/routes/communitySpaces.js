'use strict';

// Community tab: church broadcast, councils and departments (layers L1 to L4).
// Every handler reads the member's real roles from the database and asks
// spacePolicy before reading or writing. What the app says about roles is ignored.

const express = require('express');
const crypto = require('crypto');
const { rateLimit } = require('express-rate-limit');
const { query } = require('../db');
const { requireAuth } = require('../middleware/auth');
const policy = require('../community/spacePolicy');

const router = express.Router();
const CHURCH_SPACE = 'space_announcements';
const ID = /^[A-Za-z0-9_-]{1,64}$/;
const MAX_TITLE = 160;
const MAX_BODY = 4000;
const MAX_MESSAGE = 2000;

// Posting and chat are rate limited per member to slow down spam.
const writeLimiter = rateLimit({
  windowMs: 60 * 1000,
  limit: 30,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  keyGenerator: req => 'space-write:' + (req.user ? req.user.id : 'anonymous'),
  message: { error: 'You are posting very quickly. Please wait a minute.' }
});

function validId(value) { return typeof value === 'string' && ID.test(value); }
function newId(prefix) { return `${prefix}_${Date.now()}_${crypto.randomBytes(6).toString('hex')}`; }
function cleanText(value, max) {
  if (typeof value !== 'string') return '';
  return value.trim().slice(0, max);
}
function fail(res, label) {
  console.error('community spaces: ' + label);
  return res.status(500).json({ error: 'Something went wrong. Please try again.' });
}

async function loadSpace(spaceId) {
  if (!validId(spaceId)) return null;
  const result = await query('SELECT id, type, name, description, posting_rule, is_private, sort_order FROM community_spaces WHERE id = $1 AND is_active = TRUE', [spaceId]);
  return result.rows[0] || null;
}

// The member's real standing, read from the database for this request.
async function loadBase(userId) {
  const verification = await query('SELECT status FROM membership_verifications WHERE user_id = $1', [userId]);
  const church = await query(`SELECT role FROM space_memberships WHERE space_id = $1 AND user_id = $2 AND role IN ('bishop', 'leader')`, [CHURCH_SPACE, userId]);
  return {
    verified: verification.rows.length > 0 && verification.rows[0].status === 'VERIFIED_MEMBER',
    churchRole: church.rows.length ? church.rows[0].role : 'member'
  };
}
async function loadContext(userId, spaceId, base) {
  const known = base || await loadBase(userId);
  const membership = await query('SELECT role, muted, last_read_at FROM space_memberships WHERE space_id = $1 AND user_id = $2', [spaceId, userId]);
  const row = membership.rows[0];
  return { ...known, membership: row ? row.role : null, muted: row ? row.muted : false, lastReadAt: row ? Number(row.last_read_at) : 0 };
}

// Spaces the member cannot see are reported as missing, so their existence is not confirmed.
async function viewable(req, res, spaceId) {
  const space = await loadSpace(spaceId);
  if (!space) { res.status(404).json({ error: 'Space not found' }); return null; }
  const ctx = await loadContext(req.user.id, space.id);
  if (!policy.canView(ctx, space)) { res.status(404).json({ error: 'Space not found' }); return null; }
  return { space, ctx };
}

function allowedKinds(ctx, space) {
  return policy.KINDS.filter(kind => policy.postDecision(ctx, space, kind) !== null);
}

async function unreadCount(spaceId, userId, since) {
  const result = await query(`SELECT
      (SELECT COUNT(*) FROM space_posts WHERE space_id = $1 AND status = 'published' AND author_id <> $2 AND created_at > $3) +
      (SELECT COUNT(*) FROM space_messages WHERE space_id = $1 AND sender_id <> $2 AND sent_at > $3) AS n`,
  [spaceId, userId, since]);
  return Number(result.rows[0].n) || 0;
}

function describe(space, ctx, unread) {
  return {
    id: space.id,
    type: space.type,
    name: space.name,
    description: space.description,
    role: ctx.membership,
    muted: !!ctx.muted,
    unread,
    postKinds: allowedKinds(ctx, space),
    needsApproval: policy.postDecision(ctx, space, 'announcement') !== null &&
      policy.postDecision(ctx, space, 'announcement').status === 'pending_approval',
    canChat: policy.canChat(ctx, space),
    canModerate: policy.canModerate(ctx, space),
    canJoin: policy.canJoin(ctx, space)
  };
}

// GET /api/community/spaces: the grouped Spaces list.
router.get('/', requireAuth, async (req, res) => {
  try {
    const base = await loadBase(req.user.id);
    const spaces = await query(`SELECT id, type, name, description, posting_rule, is_private, sort_order
      FROM community_spaces WHERE is_active = TRUE AND type IN ('church', 'council', 'department') ORDER BY sort_order, name`);
    const sections = { church: [], leadership: [], myDepartments: [], discover: [] };
    for (const space of spaces.rows) {
      const ctx = await loadContext(req.user.id, space.id, base);
      if (policy.canView(ctx, space)) {
        const unread = await unreadCount(space.id, req.user.id, ctx.lastReadAt);
        const item = describe(space, ctx, unread);
        if (space.type === 'church') sections.church.push(item);
        else if (space.type === 'council') sections.leadership.push(item);
        else sections.myDepartments.push(item);
      } else if (policy.canJoin(ctx, space)) {
        sections.discover.push({ id: space.id, type: space.type, name: space.name, description: space.description, canJoin: true });
      }
    }
    res.json({ churchRole: base.churchRole, verified: base.verified, sections, serverTime: Date.now() });
  } catch (error) { return fail(res, 'list failed'); }
});

// GET /api/community/spaces/composer: only the spaces this member may post to.
router.get('/composer', requireAuth, async (req, res) => {
  try {
    const base = await loadBase(req.user.id);
    const spaces = await query(`SELECT id, type, name, description, posting_rule, is_private, sort_order
      FROM community_spaces WHERE is_active = TRUE ORDER BY sort_order, name`);
    const targets = [];
    for (const space of spaces.rows) {
      const ctx = await loadContext(req.user.id, space.id, base);
      const kinds = allowedKinds(ctx, space);
      if (!kinds.length) continue;
      const decision = policy.postDecision(ctx, space, kinds[0]);
      targets.push({ id: space.id, name: space.name, type: space.type, kinds, needsApproval: decision.status === 'pending_approval' });
    }
    res.json({ targets });
  } catch (error) { return fail(res, 'composer failed'); }
});

// GET /api/community/spaces/broadcast/pinned: the pinned Bishop card at the top of the Feed.
router.get('/broadcast/pinned', requireAuth, async (req, res) => {
  try {
    const space = await loadSpace(CHURCH_SPACE);
    const ctx = await loadContext(req.user.id, CHURCH_SPACE);
    if (!space || !policy.canView(ctx, space)) return res.json({ post: null });
    const result = await query(`SELECT p.id, p.kind, p.priority, p.pinned, p.title, p.body, p.event_at, p.created_at, p.author_id,
        u.name AS author_name, r.seen_at, r.confirmed_read_at
      FROM space_posts p JOIN users u ON u.id = p.author_id
      LEFT JOIN post_receipts r ON r.post_id = p.id AND r.user_id = $2
      WHERE p.space_id = $1 AND p.status = 'published' AND p.pinned = TRUE
      ORDER BY p.created_at DESC LIMIT 1`, [CHURCH_SPACE, req.user.id]);
    const post = result.rows[0] || null;
    if (post) {
      post.confirmed_read = post.confirmed_read_at !== null;
      if (policy.canSeeReceipts(ctx, space, post, req.user.id)) post.read_stats = await readStats(space, post.id);
      delete post.author_id;
    }
    res.json({ post });
  } catch (error) { return fail(res, 'pinned failed'); }
});

async function audienceSize(space) {
  if (space.type === 'church') {
    const result = await query(`SELECT COUNT(*) AS n FROM membership_verifications WHERE status = 'VERIFIED_MEMBER'`);
    return Number(result.rows[0].n) || 0;
  }
  const result = await query('SELECT COUNT(*) AS n FROM space_memberships WHERE space_id = $1', [space.id]);
  return Number(result.rows[0].n) || 0;
}
async function readStats(space, postId) {
  const read = await query('SELECT COUNT(*) AS n FROM post_receipts WHERE post_id = $1 AND confirmed_read_at IS NOT NULL', [postId]);
  return { readBy: Number(read.rows[0].n) || 0, audience: await audienceSize(space) };
}

// GET /api/community/spaces/:id
router.get('/:id', requireAuth, async (req, res) => {
  try {
    const found = await viewable(req, res, req.params.id);
    if (!found) return;
    const unread = await unreadCount(found.space.id, req.user.id, found.ctx.lastReadAt);
    res.json({ space: describe(found.space, found.ctx, unread), churchRole: found.ctx.churchRole });
  } catch (error) { return fail(res, 'space failed'); }
});

// GET /api/community/spaces/:id/posts?kind=announcement|event|post
router.get('/:id/posts', requireAuth, async (req, res) => {
  try {
    const found = await viewable(req, res, req.params.id);
    if (!found) return;
    const kind = typeof req.query.kind === 'string' && policy.KINDS.includes(req.query.kind) ? req.query.kind : null;
    const approver = policy.canApprove(found.ctx, found.space);
    const result = await query(`SELECT p.id, p.kind, p.priority, p.pinned, p.comments_enabled, p.status, p.title, p.body,
        p.event_at, p.created_at, p.author_id, u.name AS author_name, r.confirmed_read_at
      FROM space_posts p JOIN users u ON u.id = p.author_id
      LEFT JOIN post_receipts r ON r.post_id = p.id AND r.user_id = $2
      WHERE p.space_id = $1 AND ($3::text IS NULL OR p.kind = $3)
        AND (p.status = 'published' OR p.author_id = $2 OR ($4 AND p.status = 'pending_approval'))
      ORDER BY p.pinned DESC, p.created_at DESC LIMIT 50`, [found.space.id, req.user.id, kind, approver]);
    const posts = [];
    for (const row of result.rows) {
      const post = { ...row, mine: row.author_id === req.user.id, confirmed_read: row.confirmed_read_at !== null };
      if (policy.canSeeReceipts(found.ctx, found.space, row, req.user.id)) post.read_stats = await readStats(found.space, row.id);
      delete post.author_id; delete post.confirmed_read_at;
      posts.push(post);
    }
    res.json({ posts, canApprove: approver });
  } catch (error) { return fail(res, 'posts failed'); }
});

// POST /api/community/spaces/:id/posts
router.post('/:id/posts', requireAuth, writeLimiter, async (req, res) => {
  try {
    const found = await viewable(req, res, req.params.id);
    if (!found) return;
    const kind = typeof req.body.kind === 'string' ? req.body.kind : '';
    const decision = policy.postDecision(found.ctx, found.space, kind);
    if (!decision) return res.status(403).json({ error: 'You cannot post that here.' });
    const title = cleanText(req.body.title, MAX_TITLE);
    const body = cleanText(req.body.body, MAX_BODY);
    if (!body) return res.status(400).json({ error: 'Write a message first.' });
    let eventAt = null;
    if (kind === 'event') {
      eventAt = Number(req.body.eventAt);
      if (!Number.isFinite(eventAt) || eventAt <= 0) return res.status(400).json({ error: 'Set a valid event date.' });
    }
    const id = req.body.id === undefined ? newId('sp') : req.body.id;
    if (!validId(id)) return res.status(400).json({ error: 'Invalid post id' });
    const now = Date.now();
    // Replays of the same id by the same author return the stored post; nobody can overwrite another's.
    const inserted = await query(`INSERT INTO space_posts (id, space_id, author_id, kind, priority, pinned, comments_enabled, status, title, body, event_at, created_at, updated_at)
      VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $12)
      ON CONFLICT (id) DO NOTHING RETURNING id, status, priority, pinned`,
    [id, found.space.id, req.user.id, kind, decision.priority, decision.pinned, decision.commentsEnabled, decision.status, title, body, eventAt, now]);
    if (!inserted.rows.length) {
      const existing = await query('SELECT id, status, priority, pinned FROM space_posts WHERE id = $1 AND author_id = $2 AND space_id = $3', [id, req.user.id, found.space.id]);
      if (!existing.rows.length) return res.status(409).json({ error: 'That post id is already used.' });
      return res.status(200).json({ post: existing.rows[0], replayed: true });
    }
    return res.status(201).json({ post: inserted.rows[0] });
  } catch (error) { return fail(res, 'post failed'); }
});

async function loadPost(postId) {
  if (!validId(postId)) return null;
  const result = await query('SELECT id, space_id, author_id, kind, status FROM space_posts WHERE id = $1', [postId]);
  return result.rows[0] || null;
}
async function viewablePost(req, res, postId) {
  const post = await loadPost(postId);
  if (!post) { res.status(404).json({ error: 'Post not found' }); return null; }
  const space = await loadSpace(post.space_id);
  const ctx = space ? await loadContext(req.user.id, space.id) : null;
  const visible = space && policy.canView(ctx, space) &&
    (post.status === 'published' || post.author_id === req.user.id || policy.canApprove(ctx, space));
  if (!visible) { res.status(404).json({ error: 'Post not found' }); return null; }
  return { post, space, ctx };
}

// POST /api/community/spaces/posts/:postId/approve { approve: true|false } (Bishop only)
router.post('/posts/:postId/approve', requireAuth, async (req, res) => {
  try {
    const found = await viewablePost(req, res, req.params.postId);
    if (!found) return;
    if (!policy.canApprove(found.ctx, found.space)) return res.status(403).json({ error: 'Only the Bishop can approve broadcasts.' });
    if (found.post.status !== 'pending_approval') return res.status(409).json({ error: 'This post is not waiting for approval.' });
    const status = req.body.approve === true ? 'published' : 'rejected';
    const now = Date.now();
    await query(`UPDATE space_posts SET status = $2::text, approved_by = $3, created_at = CASE WHEN $2::text = 'published' THEN $4::bigint ELSE created_at END, updated_at = $4::bigint
      WHERE id = $1 AND status = 'pending_approval'`, [found.post.id, status, req.user.id, now]);
    res.json({ status });
  } catch (error) { return fail(res, 'approve failed'); }
});

// DELETE /api/community/spaces/posts/:postId (author or a moderator of the space)
router.delete('/posts/:postId', requireAuth, async (req, res) => {
  try {
    const found = await viewablePost(req, res, req.params.postId);
    if (!found) return;
    if (found.post.author_id !== req.user.id && !policy.canModerate(found.ctx, found.space)) {
      return res.status(403).json({ error: 'You cannot remove this post.' });
    }
    await query('DELETE FROM space_posts WHERE id = $1', [found.post.id]);
    res.json({ removed: true });
  } catch (error) { return fail(res, 'remove failed'); }
});

// POST /api/community/spaces/posts/:postId/receipt { seen, confirmRead, reaction }
router.post('/posts/:postId/receipt', requireAuth, async (req, res) => {
  try {
    const found = await viewablePost(req, res, req.params.postId);
    if (!found) return;
    if (found.post.status !== 'published') return res.status(409).json({ error: 'This post is not published.' });
    const reaction = req.body.reaction === 'amen' ? 'amen' : (req.body.reaction === null ? null : undefined);
    const now = Date.now();
    await query(`INSERT INTO post_receipts (post_id, user_id, seen_at, confirmed_read_at, reaction, updated_at)
      VALUES ($1, $2, $3, $4, $5, $6)
      ON CONFLICT (post_id, user_id) DO UPDATE SET
        seen_at = COALESCE(post_receipts.seen_at, EXCLUDED.seen_at),
        confirmed_read_at = COALESCE(post_receipts.confirmed_read_at, EXCLUDED.confirmed_read_at),
        reaction = CASE WHEN $7 THEN EXCLUDED.reaction ELSE post_receipts.reaction END,
        updated_at = EXCLUDED.updated_at`,
    [found.post.id, req.user.id, now, req.body.confirmRead === true ? now : null, reaction === undefined ? null : reaction, now, reaction !== undefined]);
    res.json({ confirmedRead: req.body.confirmRead === true });
  } catch (error) { return fail(res, 'receipt failed'); }
});

// GET /api/community/spaces/posts/:postId/receipts: "Read by X of Y"
router.get('/posts/:postId/receipts', requireAuth, async (req, res) => {
  try {
    const found = await viewablePost(req, res, req.params.postId);
    if (!found) return;
    if (!policy.canSeeReceipts(found.ctx, found.space, found.post, req.user.id)) return res.status(403).json({ error: 'Read counts are shown to the author and leaders.' });
    res.json(await readStats(found.space, found.post.id));
  } catch (error) { return fail(res, 'receipts failed'); }
});

// GET /api/community/spaces/:id/messages?before=<ms>
router.get('/:id/messages', requireAuth, async (req, res) => {
  try {
    const found = await viewable(req, res, req.params.id);
    if (!found) return;
    if (!policy.canChat(found.ctx, found.space)) return res.status(403).json({ error: 'This space has no chat.' });
    const before = Number(req.query.before);
    const result = await query(`SELECT m.id, m.type, m.body, m.reply_to, m.sent_at, u.name AS sender_name, (m.sender_id = $2) AS mine
      FROM space_messages m JOIN users u ON u.id = m.sender_id
      WHERE m.space_id = $1 AND ($3::bigint IS NULL OR m.sent_at < $3)
      ORDER BY m.sent_at DESC LIMIT 60`, [found.space.id, req.user.id, Number.isFinite(before) && before > 0 ? before : null]);
    res.json({ messages: result.rows.reverse() });
  } catch (error) { return fail(res, 'messages failed'); }
});

// POST /api/community/spaces/:id/messages { id, body, replyTo }
router.post('/:id/messages', requireAuth, writeLimiter, async (req, res) => {
  try {
    const found = await viewable(req, res, req.params.id);
    if (!found) return;
    if (!policy.canChat(found.ctx, found.space)) return res.status(403).json({ error: 'You cannot chat here.' });
    const body = cleanText(req.body.body, MAX_MESSAGE);
    if (!body) return res.status(400).json({ error: 'Write a message first.' });
    const id = req.body.id === undefined ? newId('sm') : req.body.id;
    if (!validId(id)) return res.status(400).json({ error: 'Invalid message id' });
    let replyTo = null;
    if (req.body.replyTo !== undefined && req.body.replyTo !== null) {
      if (!validId(req.body.replyTo)) return res.status(400).json({ error: 'Invalid reply' });
      const parent = await query('SELECT 1 FROM space_messages WHERE id = $1 AND space_id = $2', [req.body.replyTo, found.space.id]);
      if (!parent.rows.length) return res.status(400).json({ error: 'Invalid reply' });
      replyTo = req.body.replyTo;
    }
    const now = Date.now();
    const inserted = await query(`INSERT INTO space_messages (id, space_id, sender_id, type, body, reply_to, sent_at)
      VALUES ($1, $2, $3, 'text', $4, $5, $6) ON CONFLICT (id) DO NOTHING RETURNING id, sent_at`,
    [id, found.space.id, req.user.id, body, replyTo, now]);
    if (!inserted.rows.length) {
      const existing = await query('SELECT id, sent_at FROM space_messages WHERE id = $1 AND sender_id = $2 AND space_id = $3', [id, req.user.id, found.space.id]);
      if (!existing.rows.length) return res.status(409).json({ error: 'That message id is already used.' });
      return res.status(200).json({ message: existing.rows[0], replayed: true });
    }
    res.status(201).json({ message: inserted.rows[0] });
  } catch (error) { return fail(res, 'send failed'); }
});

// DELETE /api/community/spaces/messages/:messageId (sender or a moderator)
router.delete('/messages/:messageId', requireAuth, async (req, res) => {
  try {
    if (!validId(req.params.messageId)) return res.status(404).json({ error: 'Message not found' });
    const row = (await query('SELECT id, space_id, sender_id FROM space_messages WHERE id = $1', [req.params.messageId])).rows[0];
    if (!row) return res.status(404).json({ error: 'Message not found' });
    const space = await loadSpace(row.space_id);
    const ctx = space ? await loadContext(req.user.id, space.id) : null;
    if (!space || !policy.canView(ctx, space)) return res.status(404).json({ error: 'Message not found' });
    if (row.sender_id !== req.user.id && !policy.canModerate(ctx, space)) return res.status(403).json({ error: 'You cannot remove this message.' });
    await query('DELETE FROM space_messages WHERE id = $1', [row.id]);
    res.json({ removed: true });
  } catch (error) { return fail(res, 'remove message failed'); }
});

// GET /api/community/spaces/:id/members: names and roles only, never phone numbers.
router.get('/:id/members', requireAuth, async (req, res) => {
  try {
    const found = await viewable(req, res, req.params.id);
    if (!found) return;
    if (found.space.type === 'church') return res.status(403).json({ error: 'The church member list is not shown here.' });
    const result = await query(`SELECT u.name, m.role FROM space_memberships m JOIN users u ON u.id = m.user_id
      WHERE m.space_id = $1 AND u.is_active = TRUE
      ORDER BY CASE m.role WHEN 'bishop' THEN 0 WHEN 'leader' THEN 1 WHEN 'hod' THEN 2 ELSE 3 END, u.name LIMIT 500`, [found.space.id]);
    res.json({ members: result.rows });
  } catch (error) { return fail(res, 'members failed'); }
});

// POST /api/community/spaces/:id/join (departments only, verified members only, always as 'member')
router.post('/:id/join', requireAuth, writeLimiter, async (req, res) => {
  try {
    const space = await loadSpace(req.params.id);
    if (!space) return res.status(404).json({ error: 'Space not found' });
    const ctx = await loadContext(req.user.id, space.id);
    if (ctx.membership) return res.json({ joined: true, role: ctx.membership });
    if (!policy.canJoin(ctx, space)) {
      if (space.type === 'department' && !ctx.verified) return res.status(403).json({ error: 'Departments open once the church office confirms your membership.' });
      return res.status(404).json({ error: 'Space not found' });
    }
    await query(`INSERT INTO space_memberships (space_id, user_id, role, muted, last_read_at, joined_at)
      VALUES ($1, $2, 'member', FALSE, 0, $3) ON CONFLICT (space_id, user_id) DO NOTHING`, [space.id, req.user.id, Date.now()]);
    res.status(201).json({ joined: true, role: 'member' });
  } catch (error) { return fail(res, 'join failed'); }
});

// POST /api/community/spaces/:id/leave (department members only; appointed roles stay with the church office)
router.post('/:id/leave', requireAuth, async (req, res) => {
  try {
    const found = await viewable(req, res, req.params.id);
    if (!found) return;
    if (found.space.type !== 'department' || found.ctx.membership !== 'member') {
      return res.status(403).json({ error: 'Ask the church office to change this role.' });
    }
    await query(`DELETE FROM space_memberships WHERE space_id = $1 AND user_id = $2 AND role = 'member'`, [found.space.id, req.user.id]);
    res.json({ left: true });
  } catch (error) { return fail(res, 'leave failed'); }
});

// POST /api/community/spaces/:id/read: clears the unread badge.
router.post('/:id/read', requireAuth, async (req, res) => {
  try {
    const found = await viewable(req, res, req.params.id);
    if (!found) return;
    const now = Date.now();
    if (found.space.type === 'church' && !found.ctx.membership) {
      // A plain 'member' row only stores the read marker; church roles come from 'bishop'/'leader' rows.
      await query(`INSERT INTO space_memberships (space_id, user_id, role, muted, last_read_at, joined_at)
        VALUES ($1, $2, 'member', FALSE, $3, $3) ON CONFLICT (space_id, user_id) DO UPDATE SET last_read_at = EXCLUDED.last_read_at`,
      [found.space.id, req.user.id, now]);
    } else {
      await query('UPDATE space_memberships SET last_read_at = $3 WHERE space_id = $1 AND user_id = $2', [found.space.id, req.user.id, now]);
    }
    res.json({ ok: true });
  } catch (error) { return fail(res, 'read failed'); }
});

// POST /api/community/spaces/:id/mute { muted }: quiet items only; Bishop broadcasts still arrive.
router.post('/:id/mute', requireAuth, async (req, res) => {
  try {
    const found = await viewable(req, res, req.params.id);
    if (!found) return;
    if (!found.ctx.membership) return res.status(409).json({ error: 'Join this space first.' });
    await query('UPDATE space_memberships SET muted = $3 WHERE space_id = $1 AND user_id = $2', [found.space.id, req.user.id, req.body.muted === true]);
    res.json({ muted: req.body.muted === true });
  } catch (error) { return fail(res, 'mute failed'); }
});

module.exports = router;
module.exports.loadContext = loadContext;
