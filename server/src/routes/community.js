const express = require('express');
const router = express.Router();
const path = require('path');
const fs = require('fs');
const crypto = require('crypto');
const { query, withTransaction, isPostgresActive } = require('../db');
const { requireAuth, optionalAuth } = require('../middleware/auth');
const { validateAndSanitizeImage } = require('../utils/mediaValidator');
const groupRules = require('../community/groupPermissions');

const UPLOADS_DIR = path.join(__dirname, '../../uploads');
if (!fs.existsSync(UPLOADS_DIR)) {
  fs.mkdirSync(UPLOADS_DIR, { recursive: true });
}

// Group checks. The rules live in ../community/groupPermissions.js (approved matrix).
// Group contents and rosters are private to current members (or the church admin).
async function canAccessGroup(user, groupId) {
  const access = await groupRules.loadAccess(user, groupId);
  return Boolean(access) && groupRules.can.seeGroup(access);
}
// Membership, offices and settings: the chair or leader, and the church admin.
async function canManageGroup(user, groupId) {
  const access = await groupRules.loadAccess(user, groupId);
  return Boolean(access) && groupRules.can.lead(access);
}
// Moderators (see MODERATOR_OFFICES) and the church admin may delete posts and comments.
async function canModerateGroup(user, groupId) {
  const access = await groupRules.loadAccess(user, groupId);
  return Boolean(access) && groupRules.can.moderate(access);
}
// Ungrouped posts can be moderated by the church admin only.
async function canModeratePost(user, post) {
  if (!user) return false;
  if (!post.group_id) return groupRules.isChurchAdmin(user);
  return canModerateGroup(user, post.group_id);
}

async function canAccessPost(user, postId) {
  const result = await query('SELECT group_id FROM community_posts WHERE id = $1', [postId]);
  if (!result.rows.length) return false;
  return !result.rows[0].group_id || await canAccessGroup(user, result.rows[0].group_id);
}

// Only local, validated uploads owned by this member can be attached.
async function ownsMedia(userId, mediaUrl) {
  if (!mediaUrl) return true;
  if (typeof mediaUrl !== 'string' || !/^\/uploads\/att_[a-zA-Z0-9_.-]+$/.test(mediaUrl)) return false;
  const result = await query('SELECT 1 FROM community_media WHERE filename = $1 AND owner_id = $2', [path.basename(mediaUrl), userId]);
  return result.rows.length > 0;
}

// Used for the legacy /uploads path too: never expose private photos as static files.
const serveMedia = [optionalAuth, async (req, res) => {
  try {
    const filename = req.params.filename;
    if (!/^att_[a-zA-Z0-9_.-]+$/.test(filename)) return res.sendStatus(404);
    const url = '/uploads/' + filename;
    const posts = await query('SELECT id FROM community_posts WHERE media_url = $1', [url]);
    let allowed = false;
    for (const post of posts.rows) if (await canAccessPost(req.user, post.id)) { allowed = true; break; }
    if (!allowed && req.user) {
      const mine = await query('SELECT 1 FROM community_media WHERE filename = $1 AND owner_id = $2', [filename, req.user.id]);
      const chats = await query('SELECT 1 FROM messages WHERE media_url = $1 AND (sender_id = $2 OR receiver_id = $2)', [url, req.user.id]);
      // Profile photos are visible in the authenticated member directory. Keep
      // that visibility explicit and scoped to the exact URL stored on a user.
      const directoryAvatar = await query('SELECT 1 FROM users WHERE avatar_url = $1 LIMIT 1', [url]);
      allowed = mine.rows.length > 0 || chats.rows.length > 0 || directoryAvatar.rows.length > 0;
    }
    if (!allowed) return res.sendStatus(404);
    res.set('Cache-Control', 'private, no-store');
    return res.sendFile(path.join(UPLOADS_DIR, filename));
  } catch (error) { return res.sendStatus(500); }
}];

// Helper to get current date string in Africa/Nairobi timezone (YYYY-MM-DD)
function getNairobiDateString() {
  const d = new Date();
  const formatter = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Africa/Nairobi',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit'
  });
  return formatter.format(d);
}

// Ensure default groups and daily challenge exist
async function ensureSeedData() {
  try {
    // Seed only for an administrator explicitly provisioned by the operator.
    // Phone ownership must never grant administrative privileges.
    if (!isPostgresActive()) return;
    const adminUser = await query("SELECT id FROM users WHERE role = 'ADMIN' LIMIT 1");
    if (adminUser.rows.length === 0) return;
    const creatorId = adminUser.rows[0].id;

    const groupsRes = await query("SELECT COUNT(*) FROM community_groups");
    if (parseInt(groupsRes.rows[0].count, 10) === 0) {
      const now = Date.now();
      await query(
        "INSERT INTO community_groups (id, name, description, created_by, is_active, created_at) " +
        "VALUES " +
        "  ('group_cell_embu', 'Embu Cell Fellowship', 'Weekly home fellowship, prayer, and mutual care for Embu saints.', $1, TRUE, $2), " +
        "  ('group_worship_team', 'Praise & Worship Team', 'Choir rehearsals, song lineups, and sanctuary service coordination.', $1, TRUE, $2) " +
        "ON CONFLICT (id) DO NOTHING",
        [creatorId, now]
      );
      console.log("✅ Seeded default owner-managed groups");
    }

    // Official fellowships and departments. Youth Fellowship is held back from the pilot until
    // safeguarding and consent are settled (docs/community/GROUP_ROLES_AND_PERMISSIONS.md).
    await query(
      "INSERT INTO community_groups (id, name, description, created_by, is_active, created_at, group_type) VALUES " +
      "  ('group_fellowship_ladies', 'Ladies Fellowship', 'Official fellowship of the church.', $1, TRUE, $2, 'FELLOWSHIP'), " +
      "  ('group_fellowship_men', 'Men''s Fellowship', 'Official fellowship of the church.', $1, TRUE, $2, 'FELLOWSHIP'), " +
      "  ('group_department_hospitality', 'Hospitality', 'Official department of the church.', $1, TRUE, $2, 'DEPARTMENT'), " +
      "  ('group_department_sunday_school', 'Sunday School', 'Official department of the church.', $1, TRUE, $2, 'DEPARTMENT'), " +
      "  ('group_department_ushering', 'Ushering and Protocol', 'Official department of the church.', $1, TRUE, $2, 'DEPARTMENT'), " +
      "  ('group_department_choir', 'Choir', 'Official department of the church.', $1, TRUE, $2, 'DEPARTMENT') " +
      "ON CONFLICT (id) DO NOTHING",
      [creatorId, Date.now()]
    );

    const today = getNairobiDateString();
    const chalRes = await query("SELECT COUNT(*) FROM daily_challenges WHERE date = $1", [today]);
    if (parseInt(chalRes.rows[0].count, 10) === 0) {
      const defaultRiddles = [
        {
          id: "rid_01",
          q: "I had no father, no mother, and no birthday, yet I was created full grown. Who was I?",
          a: "Adam",
          hint: "Genesis 2:7"
        },
        {
          id: "rid_02",
          q: "I was a prophet swallowed by a great fish when running from God. Who am I?",
          a: "Jonah",
          hint: "Book of Jonah 1:17"
        },
        {
          id: "rid_03",
          q: "I defeated a giant warrior with only a sling and five smooth stones. Who am I?",
          a: "David",
          hint: "1 Samuel 17"
        },
        {
          id: "rid_04",
          q: "I was sold by my brothers for twenty pieces of silver, but God made me second in Egypt. Who am I?",
          a: "Joseph",
          hint: "Genesis 37:28"
        }
      ];
      const dayNum = parseInt(today.replace(/-/g, ""), 10) || 1;
      const selected = defaultRiddles[dayNum % defaultRiddles.length];
      await query(
        "INSERT INTO daily_challenges (date, riddle_id, question, answer, hint, created_at) " +
        "VALUES ($1, $2, $3, $4, $5, $6) " +
        "ON CONFLICT (date) DO NOTHING",
        [today, selected.id, selected.q, selected.a, selected.hint, Date.now()]
      );
      console.log("✅ Seeded daily Bible challenge for " + today);
    }
  } catch (err) {
    console.error("Seed data error");
  }
}

setTimeout(ensureSeedData, 1000);

// ============================================================================
// 0. MEMBER CONNECTIONS (server-authoritative; QR payloads contain an account ID)
// ============================================================================

router.get('/connections', requireAuth, async (req, res) => {
  try {
    const result = await query(
      `SELECT c.id,c.requester_id,c.recipient_id,c.status,c.created_at,
              peer.id AS peer_id,peer.name AS peer_name,peer.avatar_url AS peer_avatar
         FROM connections c
         JOIN users peer ON peer.id=CASE WHEN c.requester_id=$1 THEN c.recipient_id ELSE c.requester_id END
        WHERE (c.requester_id=$1 OR c.recipient_id=$1)
          AND c.status='ACCEPTED' AND peer.is_active=TRUE
        ORDER BY c.created_at DESC`, [req.user.id]
    );
    return res.json({ connections: result.rows });
  } catch (error) {
    console.error('Error fetching member connections:');
    return res.status(500).json({ error: 'Failed to fetch member connections' });
  }
});

router.get('/connections/pending', requireAuth, async (req, res) => {
  try {
    const result = await query(
      `SELECT c.id,c.requester_id,c.recipient_id,c.status,c.created_at,
              requester.id AS peer_id,requester.name AS peer_name,requester.avatar_url AS peer_avatar
         FROM connections c JOIN users requester ON requester.id=c.requester_id
        WHERE c.recipient_id=$1 AND c.status='PENDING' AND requester.is_active=TRUE
          AND NOT EXISTS (SELECT 1 FROM user_blocks b
                           WHERE (b.blocker_id=$1 AND b.blocked_id=c.requester_id)
                              OR (b.blocker_id=c.requester_id AND b.blocked_id=$1))
        ORDER BY c.created_at DESC`, [req.user.id]
    );
    return res.json({ requests: result.rows });
  } catch (error) {
    console.error('Error fetching pending member connections:');
    return res.status(500).json({ error: 'Failed to fetch pending connections' });
  }
});

router.post('/connections', requireAuth, async (req, res) => {
  const peerId = typeof req.body?.peer_id === 'string' ? req.body.peer_id.trim() : '';
  if (!peerId || peerId.length > 64) return res.status(400).json({ error: 'A valid member account ID is required' });
  if (peerId === req.user.id) return res.status(400).json({ error: 'You cannot connect with yourself' });

  try {
    const outcome = await withTransaction(async client => {
      const ids = [req.user.id, peerId].sort();
      // Serialize both directions of a pair across Node processes and hosts sharing PostgreSQL.
      await client.query('SELECT pg_advisory_xact_lock(hashtext($1),hashtext($2))', ids);
      const people = await client.query(
        'SELECT id,name FROM users WHERE id=ANY($1::text[]) AND is_active=TRUE ORDER BY id FOR SHARE',
        [[req.user.id, peerId]]
      );
      const actor = people.rows.find(row => row.id === req.user.id);
      const peer = people.rows.find(row => row.id === peerId);
      if (!actor) return { status: 401, body: { error: 'Account is unavailable' } };
      if (!peer) return { status: 404, body: { error: 'Member account not found' } };
      // A block in either direction hides the request. It answers as an unknown account, so the block is not revealed.
      const blocked = await client.query(
        `SELECT 1 FROM user_blocks
          WHERE (blocker_id=$1 AND blocked_id=$2) OR (blocker_id=$2 AND blocked_id=$1) LIMIT 1`,
        [req.user.id, peerId]
      );
      if (blocked.rows.length) return { status: 404, body: { error: 'Member account not found' } };

      const prior = await client.query(
        `SELECT id,requester_id,recipient_id,status,created_at FROM connections
          WHERE (requester_id=$1 AND recipient_id=$2) OR (requester_id=$2 AND recipient_id=$1)
          ORDER BY created_at DESC FOR UPDATE`, [req.user.id, peerId]
      );
      if (prior.rows.some(row => row.status === 'BLOCKED')) {
        return { status: 403, body: { error: 'This connection is unavailable' } };
      }
      if (prior.rows.some(row => row.status === 'ACCEPTED')) {
        return { status: 409, body: { error: 'These members are already connected' } };
      }
      const pending = prior.rows.find(row => row.status === 'PENDING');
      if (pending && pending.requester_id === req.user.id) {
        return { status: 200, body: { connection: { ...pending, peer_id: peerId, peer_name: peer.name } } };
      }
      if (pending) {
        return { status: 409, body: { error: 'An incoming request is already waiting for your response' } };
      }

      const now = Date.now();
      const existing = prior.rows[0];
      const saved = existing
        ? await client.query(
            `UPDATE connections SET requester_id=$2,recipient_id=$3,status='PENDING',created_at=$4
              WHERE id=$1 RETURNING id,requester_id,recipient_id,status,created_at`,
            [existing.id, req.user.id, peerId, now]
          )
        : await client.query(
            `INSERT INTO connections (id,requester_id,recipient_id,status,created_at)
             VALUES ($1,$2,$3,'PENDING',$4)
             RETURNING id,requester_id,recipient_id,status,created_at`,
            [crypto.randomUUID(), req.user.id, peerId, now]
          );
      const connection = { ...saved.rows[0], peer_id: peerId, peer_name: peer.name };
      await client.query(
        `INSERT INTO in_app_notifications
          (id,user_id,actor_id,actor_name,type,target_id,title,body,is_read,created_at)
         VALUES ($1,$2,$3,$4,'CONNECTION',$5,'Connection request', $6,FALSE,$7)`,
        [crypto.randomUUID(), peerId, req.user.id, actor.name, connection.id,
          `${actor.name} sent you a connection request.`, now]
      );
      return { status: 201, body: { connection } };
    });
    return res.status(outcome.status).json(outcome.body);
  } catch (error) {
    console.error('Error creating member connection:');
    return res.status(500).json({ error: 'Failed to create connection request' });
  }
});

router.post('/connections/:id/respond', requireAuth, async (req, res) => {
  const decision = typeof req.body?.decision === 'string' ? req.body.decision.toUpperCase() : '';
  if (!['ACCEPT', 'REJECT'].includes(decision)) return res.status(400).json({ error: 'Decision must be ACCEPT or REJECT' });
  try {
    const outcome = await withTransaction(async client => {
      const selected = await client.query(
        `SELECT c.id,c.requester_id,c.recipient_id,c.status,c.created_at,
                requester.name AS requester_name,recipient.name AS recipient_name
           FROM connections c
           JOIN users requester ON requester.id=c.requester_id
           JOIN users recipient ON recipient.id=c.recipient_id
          WHERE c.id=$1 AND c.recipient_id=$2
            AND NOT EXISTS (SELECT 1 FROM user_blocks b
                             WHERE (b.blocker_id=$2 AND b.blocked_id=c.requester_id)
                                OR (b.blocker_id=c.requester_id AND b.blocked_id=$2))
          FOR UPDATE OF c`, [req.params.id, req.user.id]
      );
      if (!selected.rows.length) return { status: 404, body: { error: 'Pending connection request not found' } };
      const request = selected.rows[0];
      if (request.status !== 'PENDING') return { status: 409, body: { error: 'Connection request is no longer pending' } };
      const now = Date.now();
      const status = decision === 'ACCEPT' ? 'ACCEPTED' : 'REMOVED';
      const updated = await client.query(
        `UPDATE connections SET status=$2 WHERE id=$1
         RETURNING id,requester_id,recipient_id,status,created_at`, [request.id, status]
      );
      const title = decision === 'ACCEPT' ? 'Connection accepted' : 'Connection request declined';
      const body = decision === 'ACCEPT'
        ? `${request.recipient_name} accepted your connection request.`
        : `${request.recipient_name} declined your connection request.`;
      await client.query(
        `INSERT INTO in_app_notifications
          (id,user_id,actor_id,actor_name,type,target_id,title,body,is_read,created_at)
         VALUES ($1,$2,$3,$4,'CONNECTION',$5,$6,$7,FALSE,$8)`,
        [crypto.randomUUID(), request.requester_id, req.user.id, request.recipient_name,
          request.id, title, body, now]
      );
      return { status: 200, body: { connection: {
        ...updated.rows[0], peer_id: request.requester_id, peer_name: request.requester_name
      } } };
    });
    return res.status(outcome.status).json(outcome.body);
  } catch (error) {
    console.error('Error responding to member connection:');
    return res.status(500).json({ error: 'Failed to respond to connection request' });
  }
});

// DELETE /api/community/connections/:id
// Either member of the connection may end it: a friend is removed, or a sent request is withdrawn.
// The row is kept with status REMOVED (as a declined request is), so a later request can reuse it.
// Nobody is notified, so the change stays private.
router.delete('/connections/:id', requireAuth, async (req, res) => {
  try {
    const result = await query(
      `UPDATE connections SET status = 'REMOVED'
        WHERE id = $1 AND (requester_id = $2 OR recipient_id = $2) AND status IN ('ACCEPTED', 'PENDING')
        RETURNING id, requester_id, recipient_id, status`,
      [req.params.id, req.user.id]
    );
    if (!result.rows.length) return res.status(404).json({ error: 'Connection not found' });
    return res.json({ success: true, connection: result.rows[0] });
  } catch (error) {
    console.error('Error removing member connection:');
    return res.status(500).json({ error: 'Failed to remove connection' });
  }
});

// GET /api/community/members/:userId (design artboard 12: "GET /members/:id")
// Name, photo and campus: any signed-in member. Bio and friends list: the member's own, or a friend's only.
// Friends who have blocked the viewer, or whom the viewer has blocked, are left out of the list.
// A member who has blocked the viewer, or is blocked by the viewer, is not shown at all.
router.get('/members/:userId', requireAuth, async (req, res) => {
  try {
    const targetId = String(req.params.userId || '').trim();
    if (!targetId || targetId.length > 64) return res.status(404).json({ error: 'Member not found' });
    const isSelf = targetId === req.user.id;

    const targetRes = await query(
      `SELECT u.id, u.name, u.avatar_url, u.bio, u.campus_id, u.created_at, c.name AS campus_name
         FROM users u LEFT JOIN campuses c ON c.id = u.campus_id
        WHERE u.id = $1 AND u.is_active = TRUE`,
      [targetId]
    );
    if (!targetRes.rows.length) return res.status(404).json({ error: 'Member not found' });
    const target = targetRes.rows[0];

    if (!isSelf) {
      const blocked = await query(
        `SELECT 1 FROM user_blocks
          WHERE (blocker_id = $1 AND blocked_id = $2) OR (blocker_id = $2 AND blocked_id = $1) LIMIT 1`,
        [req.user.id, targetId]
      );
      if (blocked.rows.length) return res.status(404).json({ error: 'Member not found' });
    }

    const linkRes = await query(
      `SELECT id, requester_id, recipient_id, status FROM connections
        WHERE (requester_id = $1 AND recipient_id = $2) OR (requester_id = $2 AND recipient_id = $1)
        ORDER BY created_at DESC`,
      [req.user.id, targetId]
    );
    const accepted = linkRes.rows.find(row => row.status === 'ACCEPTED');
    const pending = linkRes.rows.find(row => row.status === 'PENDING');
    let friendStatus = 'NONE';
    let connectionId = null;
    if (isSelf) friendStatus = 'SELF';
    else if (accepted) { friendStatus = 'FRIEND'; connectionId = accepted.id; }
    else if (pending && pending.requester_id === req.user.id) { friendStatus = 'REQUEST_SENT'; connectionId = pending.id; }
    else if (pending) { friendStatus = 'REQUEST_RECEIVED'; connectionId = pending.id; }

    const canSeeDetails = isSelf || friendStatus === 'FRIEND';
    let friends = null;
    if (canSeeDetails) {
      const friendsRes = await query(
        `SELECT u.id, u.name, u.avatar_url
           FROM connections c
           JOIN users u ON u.id = CASE WHEN c.requester_id = $1 THEN c.recipient_id ELSE c.requester_id END
          WHERE (c.requester_id = $1 OR c.recipient_id = $1) AND c.status = 'ACCEPTED' AND u.is_active = TRUE
            AND NOT EXISTS (
              SELECT 1 FROM user_blocks b
               WHERE (b.blocker_id = $2 AND b.blocked_id = u.id) OR (b.blocker_id = u.id AND b.blocked_id = $2))
          ORDER BY u.name, u.id`,
        [targetId, req.user.id]
      );
      friends = friendsRes.rows;
    }

    // Public-feed posts are visible to every member, so their count is too. Groups and the friend
    // count follow the bio: the member and their friends only.
    const postRes = await query(
      `SELECT COUNT(*)::int AS n FROM community_posts
        WHERE author_id = $1 AND (group_id IS NULL OR group_id = '')`,
      [targetId]
    );
    let groups = null;
    if (canSeeDetails) {
      const groupRes = await query(
        `SELECT g.id, g.name, g.group_type, gm.role
           FROM group_memberships gm JOIN community_groups g ON g.id = gm.group_id
          WHERE gm.user_id = $1 AND g.is_active = TRUE
          ORDER BY g.group_type, g.name, g.id LIMIT 50`,
        [targetId]
      );
      groups = groupRes.rows;
    }

    return res.json({
      profile: {
        id: target.id,
        name: target.name,
        avatar_url: target.avatar_url || '',
        campus_id: target.campus_id || null,
        campus_name: target.campus_name || null,
        member_since: target.created_at ? Number(target.created_at) : null,
        bio: canSeeDetails ? (target.bio || '') : null,
        friend_status: friendStatus,
        connection_id: connectionId,
        friends,
        friend_count: friends ? friends.length : null,
        groups,
        group_count: groups ? groups.length : null,
        post_count: postRes.rows[0].n,
      },
    });
  } catch (error) {
    console.error('Error loading member profile:');
    return res.status(500).json({ error: 'Failed to load profile' });
  }
});

// ============================================================================
// 1. COMMUNITY FEED & POSTS
// ============================================================================

// GET /api/community/posts
router.get('/posts', optionalAuth, async (req, res) => {
  try {
    const { type, groupId, cursor, limit = 20 } = req.query;
    const currentUserId = req.user ? req.user.id : null;
    const parsedLimit = Math.min(Math.max(parseInt(limit, 10) || 20, 1), 50);

    const conditions = [];
    const params = [];
    let paramIndex = 1;

    if (type && type !== 'ALL') {
      conditions.push(`p.type = $${paramIndex++}`);
      params.push(type.toUpperCase());
    }

    if (groupId && !await canAccessGroup(req.user, groupId)) {
      return res.status(403).json({ error: 'This group is private. Ask its owner to add you.' });
    }
    if (groupId) {
      conditions.push(`p.group_id = $${paramIndex++}`);
      params.push(groupId);
    } else {
      conditions.push(`(p.group_id IS NULL OR p.group_id = '')`);
    }

    if (cursor) {
      conditions.push(`p.created_at < $${paramIndex++}`);
      params.push(parseInt(cursor, 10));
    }

    let userParamIndices = [];
    if (currentUserId) {
      userParamIndices.push(paramIndex++);
      params.push(currentUserId);
      userParamIndices.push(paramIndex++);
      params.push(currentUserId);
    }

    if (currentUserId) {
      conditions.push(`NOT EXISTS (SELECT 1 FROM user_post_hides h WHERE h.post_id = p.id AND h.user_id = $${userParamIndices[0]})`);
      conditions.push(`NOT EXISTS (SELECT 1 FROM user_blocks b WHERE b.blocker_id = $${userParamIndices[0]} AND b.blocked_id = p.author_id)`);
    }

    const whereClause = conditions.length > 0 ? `WHERE ${conditions.join(' AND ')}` : '';
    params.push(parsedLimit + 1);
    const limitParamIndex = paramIndex++;

    const queryStr = `
      SELECT
        p.id, p.author_id, p.author_name, p.type, p.title, p.content, p.media_url,
        p.group_id, p.is_pinned, p.is_answered, p.event_date, p.event_location,
        p.amen_count, p.comment_count, p.created_at, p.updated_at,
        u.avatar_url AS author_avatar,
        ${currentUserId ? `(EXISTS (SELECT 1 FROM post_amens pa WHERE pa.post_id = p.id AND pa.user_id = $${userParamIndices[0]}))` : 'FALSE'} AS user_has_amened,
        ${currentUserId ? `(SELECT er.status FROM event_rsvps er WHERE er.post_id = p.id AND er.user_id = $${userParamIndices[1]})` : 'NULL'} AS user_rsvp_status
      FROM community_posts p
      LEFT JOIN users u ON p.author_id = u.id
      ${whereClause}
      ORDER BY p.is_pinned DESC, p.created_at DESC
      LIMIT $${limitParamIndex}
    `;

    const result = await query(queryStr, params);
    const hasMore = result.rows.length > parsedLimit;
    const posts = hasMore ? result.rows.slice(0, parsedLimit) : result.rows;
    const nextCursor = posts.length > 0 ? posts[posts.length - 1].created_at : null;

    res.json({
      posts,
      hasMore,
      nextCursor
    });
  } catch (err) {
    console.error('Error fetching community posts');
    res.status(500).json({ error: 'Failed to fetch community posts' });
  }
});

// POST /api/community/posts
router.post('/posts', requireAuth, async (req, res) => {
  try {
    const { id, type = 'GENERAL', title, content, mediaUrl = '', groupId = null, eventDate = null, eventLocation = '' } = req.body;

    if (!title || !title.trim()) {
      return res.status(400).json({ error: 'Post title is required' });
    }
    if (!content || !content.trim()) {
      return res.status(400).json({ error: 'Post content is required' });
    }

    if (!await ownsMedia(req.user.id, mediaUrl)) return res.status(400).json({ error: 'Choose a photo uploaded by your account' });
    if (String(type).toUpperCase() === 'EVENT' && (!Number.isFinite(Number(eventDate)) || Number(eventDate) <= 0)) return res.status(400).json({ error: 'Set a valid event date' });
    const allowedTypes = ['GENERAL', 'PRAYER', 'PRAISE', 'EVENT'];
    const postType = type.toUpperCase();
    if (!allowedTypes.includes(postType)) {
      return res.status(400).json({ error: `Invalid post type. Allowed: ${allowedTypes.join(', ')}` });
    }

    if (groupId) {
      const access = await groupRules.loadAccess(req.user, groupId);
      if (!access) return res.status(404).json({ error: 'Group not found' });
      if (!groupRules.can.post(access)) {
        return res.status(403).json({ error: access.isMember ? 'Only the group leaders can post here.' : 'You must be a member of this group to post.' });
      }
    }

    const postId = id || `post_${Date.now()}_${crypto.randomBytes(4).toString('hex')}`;
    const now = Date.now();

    const insertQuery = `
      INSERT INTO community_posts (
        id, author_id, author_name, type, title, content, media_url,
        group_id, is_pinned, is_answered, event_date, event_location,
        amen_count, comment_count, created_at, updated_at
      )
      VALUES ($1, $2, $3, $4, $5, $6, $7, $8, FALSE, FALSE, $9, $10, 0, 0, $11, $11)
      ON CONFLICT (id) DO UPDATE SET id = community_posts.id
        WHERE community_posts.author_id = EXCLUDED.author_id
      RETURNING *
    `;

    const result = await query(insertQuery, [
      postId,
      req.user.id,
      req.user.name || 'Fellow Saint',
      postType,
      title.trim(),
      content.trim(),
      mediaUrl,
      groupId,
      eventDate ? parseInt(eventDate, 10) : null,
      eventLocation ? eventLocation.trim() : '',
      now
    ]);

    if (!result.rows.length) return res.status(409).json({ error: 'Post identifier already in use' });

    if (postType === 'PRAYER' && !groupId) {
      await query(
        `INSERT INTO prayers (id, title, content, author_id, author_name, is_anonymous, visibility, prayer_count, is_answered, testimony, created_at, updated_at)
         VALUES ($1, $2, $3, $4, $5, FALSE, 'PUBLIC', 0, FALSE, '', $6, $6)
         ON CONFLICT (id) DO NOTHING`,
        [postId, title.trim(), content.trim(), req.user.id, req.user.name || 'Fellow Saint', now]
      );
    }

    res.status(201).json({
      post: result.rows[0]
    });
  } catch (err) {
    console.error('Error creating post');
    res.status(500).json({ error: 'Failed to create post' });
  }
});

// PUT /api/community/posts/:id
router.put('/posts/:id', requireAuth, async (req, res) => {
  try {
    const { id } = req.params;
    const { title, content, isAnswered } = req.body;

    const postRes = await query('SELECT * FROM community_posts WHERE id = $1', [id]);
    if (postRes.rows.length === 0) {
      return res.status(404).json({ error: 'Post not found' });
    }

    const post = postRes.rows[0];
    if (post.author_id !== req.user.id && (req.user.role !== 'ADMIN')) {
      return res.status(403).json({ error: 'Unauthorized to edit this post' });
    }

    const updatedTitle = title !== undefined ? title.trim() : post.title;
    const updatedContent = content !== undefined ? content.trim() : post.content;
    const updatedAnswered = isAnswered !== undefined ? Boolean(isAnswered) : post.is_answered;
    const now = Date.now();

    const updateRes = await query(
      `UPDATE community_posts
       SET title = $1, content = $2, is_answered = $3, updated_at = $4
       WHERE id = $5
       RETURNING *`,
      [updatedTitle, updatedContent, updatedAnswered, now, id]
    );

    res.json({ post: updateRes.rows[0] });
  } catch (err) {
    console.error('Error editing post');
    res.status(500).json({ error: 'Failed to edit post' });
  }
});

// DELETE /api/community/posts/:id
router.delete('/posts/:id', requireAuth, async (req, res) => {
  try {
    const { id } = req.params;
    const postRes = await query('SELECT * FROM community_posts WHERE id = $1', [id]);
    if (postRes.rows.length === 0) {
      return res.status(404).json({ error: 'Post not found' });
    }

    const post = postRes.rows[0];
    const moderator = await canModeratePost(req.user, post);
    if (post.author_id !== req.user.id && !moderator) {
      return res.status(403).json({ error: 'Unauthorized to delete this post' });
    }

    await query('DELETE FROM community_posts WHERE id = $1', [id]);
    await query('DELETE FROM prayers WHERE id = $1', [id]);
    if (post.group_id && post.author_id !== req.user.id) {
      await groupRules.audit(query, { groupId: post.group_id, actorId: req.user.id, action: 'POST_DELETED', targetType: 'POST', targetId: id });
    }

    res.json({ success: true, message: 'Post deleted successfully' });
  } catch (err) {
    console.error('Error deleting post');
    res.status(500).json({ error: 'Failed to delete post' });
  }
});

// DELETE /api/community/posts/:id/comments/:commentId
// The comment's author, a moderator of the post's group, or the church admin.
router.delete('/posts/:id/comments/:commentId', requireAuth, async (req, res) => {
  try {
    const { id, commentId } = req.params;
    const postRes = await query('SELECT id, author_id, group_id FROM community_posts WHERE id = $1', [id]);
    if (!postRes.rows.length) return res.status(404).json({ error: 'Post not found' });
    const commentRes = await query('SELECT id, author_id FROM post_comments WHERE id = $1 AND post_id = $2', [commentId, id]);
    if (!commentRes.rows.length) return res.status(404).json({ error: 'Comment not found' });
    const comment = commentRes.rows[0];
    const isAuthor = comment.author_id === req.user.id;
    if (!isAuthor && !await canModeratePost(req.user, postRes.rows[0])) {
      return res.status(403).json({ error: 'Unauthorized to delete this comment' });
    }
    await withTransaction(async (client) => {
      await client.query('DELETE FROM post_comments WHERE id = $1', [commentId]);
      await client.query('UPDATE community_posts SET comment_count = GREATEST(comment_count - 1, 0) WHERE id = $1', [id]);
      if (!isAuthor && postRes.rows[0].group_id) {
        await groupRules.audit((text, params) => client.query(text, params), {
          groupId: postRes.rows[0].group_id,
          actorId: req.user.id,
          action: 'COMMENT_DELETED',
          targetType: 'COMMENT',
          targetId: commentId,
        });
      }
    });
    res.json({ success: true });
  } catch (err) {
    console.error('Error deleting comment');
    res.status(500).json({ error: 'Failed to delete comment' });
  }
});

// POST /api/community/posts/:id/amen
router.post('/posts/:id/amen', requireAuth, async (req, res) => {
  try {
    const { id } = req.params;
    if (!await canAccessPost(req.user, id)) return res.status(404).json({ error: 'Post unavailable' });
    const userId = req.user.id;
    const now = Date.now();

    const postCheck = await query('SELECT id, amen_count FROM community_posts WHERE id = $1', [id]);
    if (postCheck.rows.length === 0) {
      return res.status(404).json({ error: 'Post not found' });
    }

    const outcome = await withTransaction(async (client) => {
      const existing = await client.query('SELECT 1 FROM post_amens WHERE post_id = $1 AND user_id = $2', [id, userId]);
      if (existing.rows.length > 0) {
        return { amenCount: postCheck.rows[0].amen_count, hasAmened: true };
      }
      const added = await client.query('INSERT INTO post_amens (post_id, user_id, created_at) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING RETURNING post_id', [id, userId, now]);
      if (!added.rows.length) return { amenCount: (await client.query('SELECT amen_count FROM community_posts WHERE id = $1', [id])).rows[0].amen_count, hasAmened: true };
      const updateRes = await client.query(
        'UPDATE community_posts SET amen_count = amen_count + 1 WHERE id = $1 RETURNING amen_count',
        [id]
      );
      return { amenCount: updateRes.rows[0].amen_count, hasAmened: true };
    });

    res.json({
      success: true,
      amenCount: outcome.amenCount,
      hasAmened: outcome.hasAmened
    });
  } catch (err) {
    console.error('Error recording amen');
    res.status(500).json({ error: 'Failed to record Amen' });
  }
});

// GET /api/community/posts/:id/comments
router.get('/posts/:id/comments', optionalAuth, async (req, res) => {
  try {
    const { id } = req.params;
    if (!await canAccessPost(req.user, id)) return res.status(404).json({ error: 'Post unavailable' });
    const result = await query(
      `SELECT c.id, c.post_id, c.author_id, c.author_name, c.content, c.created_at,
              u.avatar_url AS author_avatar
       FROM post_comments c
       LEFT JOIN users u ON c.author_id = u.id
       WHERE c.post_id = $1
         AND NOT EXISTS (SELECT 1 FROM user_blocks b WHERE b.blocker_id = $2 AND b.blocked_id = c.author_id)
       ORDER BY c.created_at ASC`,
      [id, req.user ? req.user.id : '']
    );

    res.json({ comments: result.rows });
  } catch (err) {
    console.error('Error fetching comments');
    res.status(500).json({ error: 'Failed to fetch comments' });
  }
});

// POST /api/community/posts/:id/comments
router.post('/posts/:id/comments', requireAuth, async (req, res) => {
  try {
    const { id } = req.params;
    if (!await canAccessPost(req.user, id)) return res.status(404).json({ error: 'Post unavailable' });
    const { content, id: suppliedId } = req.body;

    if (!content || !content.trim()) {
      return res.status(400).json({ error: 'Comment content cannot be empty' });
    }

    const postCheck = await query('SELECT author_id, title, group_id FROM community_posts WHERE id = $1', [id]);
    if (postCheck.rows.length === 0) {
      return res.status(404).json({ error: 'Post not found' });
    }

    const post = postCheck.rows[0];
    if (post.group_id) {
      const access = await groupRules.loadAccess(req.user, post.group_id);
      if (!access || !groupRules.can.comment(access)) {
        return res.status(403).json({ error: 'Comments in this group are limited to its leaders.' });
      }
    }
    const blockedAuthor = await query('SELECT 1 FROM user_blocks WHERE blocker_id = $1 AND blocked_id = $2', [req.user.id, post.author_id]);
    if (blockedAuthor.rows.length) return res.status(404).json({ error: 'Post unavailable' });
    const commentId = suppliedId || `comm_${Date.now()}_${crypto.randomBytes(4).toString('hex')}`;
    const previous = await query('SELECT * FROM post_comments WHERE id = $1', [commentId]);
    if (previous.rows.length) {
      if (previous.rows[0].author_id !== req.user.id || previous.rows[0].post_id !== id)
        return res.status(409).json({ error: 'Comment identifier already in use' });
      return res.json({ comment: previous.rows[0] });
    }
    const now = Date.now();

    const comment = await withTransaction(async (client) => {
      const commentRes = await client.query(
        `INSERT INTO post_comments (id, post_id, author_id, author_name, content, created_at)
         VALUES ($1, $2, $3, $4, $5, $6)
         RETURNING *`,
        [commentId, id, req.user.id, req.user.name || 'Fellow Saint', content.trim(), now]
      );

      await client.query('UPDATE community_posts SET comment_count = comment_count + 1 WHERE id = $1', [id]);

      if (post.author_id !== req.user.id) {
        const notifId = `notif_${Date.now()}_${crypto.randomBytes(4).toString('hex')}`;
        await client.query(
          `INSERT INTO in_app_notifications (id, user_id, actor_id, actor_name, type, target_id, title, body, is_read, created_at)
           VALUES ($1, $2, $3, $4, 'COMMENT', $5, $6, $7, FALSE, $8)`,
          [
            notifId,
            post.author_id,
            req.user.id,
            req.user.name || 'A saint',
            id,
            'New Comment on your post',
            `${req.user.name || 'A member'} commented: "${content.trim().slice(0, 80)}"`,
            now
          ]
        );
      }
      return commentRes.rows[0];
    });

    res.status(201).json({ comment });
  } catch (err) {
    console.error('Error adding comment');
    res.status(500).json({ error: 'Failed to add comment' });
  }
});

// ============================================================================
// 2. OWNER-MANAGED GROUPS
// ============================================================================

// GET /api/community/groups: groups the caller belongs to (the church admin sees all).
router.get('/groups', requireAuth, async (req, res) => {
  await ensureSeedData();
  try {
    const result = await query(
      `SELECT g.id, g.name, g.description, g.created_by, g.is_active, g.created_at,
              g.group_type, g.post_policy, g.comment_policy,
              (SELECT COUNT(*) FROM group_memberships gm WHERE gm.group_id = g.id) AS member_count,
              (EXISTS (SELECT 1 FROM group_memberships gm WHERE gm.group_id = g.id AND gm.user_id = $1)) AS is_member,
              COALESCE(
                (SELECT gm.role FROM group_memberships gm WHERE gm.group_id = g.id AND gm.user_id = $1),
                CASE WHEN g.group_type = 'PRIVATE' AND g.created_by = $1 THEN 'LEADER' END
              ) AS my_role
       FROM community_groups g
       WHERE g.is_active = TRUE AND ($2 = 'ADMIN' OR (g.group_type = 'PRIVATE' AND g.created_by = $1) OR EXISTS
         (SELECT 1 FROM group_memberships x WHERE x.group_id = g.id AND x.user_id = $1))
       ORDER BY g.created_at ASC`,
      [req.user.id, req.user.role]
    );
    res.json({ groups: result.rows, viewer_is_admin: groupRules.isChurchAdmin(req.user) });
  } catch (err) {
    console.error('Error fetching groups');
    res.status(500).json({ error: 'Failed to fetch groups' });
  }
});

// GET /api/community/discover: official groups for signed-in members. Name, description and type only (D5).
router.get('/discover', requireAuth, async (req, res) => {
  try {
    const result = await query(
      `SELECT id, name, description, group_type FROM community_groups
       WHERE is_active = TRUE AND group_type IN ('FELLOWSHIP', 'DEPARTMENT')
       ORDER BY group_type, name`
    );
    res.json({ groups: result.rows });
  } catch (err) {
    console.error('Error loading discover');
    res.status(500).json({ error: 'Failed to load groups' });
  }
});

// GET /api/community/groups/:id/members: the roster, for members and the church admin only.
router.get('/groups/:id/members', requireAuth, async (req, res) => {
  try {
    const { id } = req.params;
    if (!await canAccessGroup(req.user, id)) return res.status(403).json({ error: 'This group is private' });
    const result = await query(
      `SELECT gm.group_id, gm.user_id, gm.role, gm.joined_at, u.name, u.avatar_url
       FROM group_memberships gm
       JOIN users u ON gm.user_id = u.id
       WHERE gm.group_id = $1
       ORDER BY gm.joined_at ASC`,
      [id]
    );
    res.json({ members: result.rows });
  } catch (err) {
    console.error('Error fetching group members');
    res.status(500).json({ error: 'Failed to fetch group members' });
  }
});

// Gives an office inside a transaction. Fellowship and department offices are unique,
// so the previous holder becomes a plain member (the handover case).
async function assignOffice(client, { group, actorId, userId, role }) {
  const exec = (text, params) => client.query(text, params);
  const now = Date.now();
  const previous = await client.query(
    'SELECT user_id FROM group_memberships WHERE group_id = $1 AND role = $2 AND user_id <> $3',
    [group.id, role, userId]
  );
  for (const row of previous.rows) {
    await client.query(
      `UPDATE group_memberships SET role = 'MEMBER', assigned_by = $3, role_changed_at = $4
       WHERE group_id = $1 AND user_id = $2`,
      [group.id, row.user_id, actorId, now]
    );
    await groupRules.audit(exec, { groupId: group.id, actorId, action: 'OFFICE_REMOVED', targetType: 'USER', targetId: row.user_id, detail: `was ${role}, replaced` });
  }
  await client.query(
    `UPDATE group_memberships SET role = $3, assigned_by = $4, role_changed_at = $5
     WHERE group_id = $1 AND user_id = $2`,
    [group.id, userId, role, actorId, now]
  );
  await groupRules.audit(exec, { groupId: group.id, actorId, action: 'OFFICE_ASSIGNED', targetType: 'USER', targetId: userId, detail: role });
}

// POST /api/community/groups { name, description?, groupType?, id? }
// Any member may create a private group. Fellowships and departments are church-admin only.
router.post('/groups', requireAuth, async (req, res) => {
  try {
    const { id, name, description = '' } = req.body;
    const groupType = req.body.groupType || 'PRIVATE';
    if (!name || !name.trim()) return res.status(400).json({ error: 'Group name is required' });
    if (!groupRules.GROUP_TYPES.includes(groupType)) return res.status(400).json({ error: 'Choose a valid group type' });
    if (groupRules.OFFICIAL_TYPES.includes(groupType) && !groupRules.isChurchAdmin(req.user)) {
      return res.status(403).json({ error: 'Only the church administrator can create fellowships and departments' });
    }

    const groupId = id || `group_${Date.now()}_${crypto.randomBytes(3).toString('hex')}`;
    const now = Date.now();

    const group = await withTransaction(async (client) => {
      const groupRes = await client.query(
        `INSERT INTO community_groups (id, name, description, created_by, is_active, created_at, group_type)
         VALUES ($1, $2, $3, $4, TRUE, $5, $6)
         RETURNING *`,
        [groupId, name.trim(), description.trim(), req.user.id, now, groupType]
      );
      if (groupType === 'PRIVATE') {
        await client.query(
          `INSERT INTO group_memberships (group_id, user_id, role, joined_at, assigned_by, role_changed_at)
           VALUES ($1, $2, 'LEADER', $3, $2, $3)`,
          [groupId, req.user.id, now]
        );
      }
      await groupRules.audit((text, params) => client.query(text, params), { groupId, actorId: req.user.id, action: 'GROUP_CREATED', detail: groupType });
      return groupRes.rows[0];
    });

    res.status(201).json({ group });
  } catch (err) {
    console.error('Error creating group');
    res.status(500).json({ error: 'Failed to create group' });
  }
});

// POST /api/community/groups/:id/members { userId, role? }
// Only the chair or leader adds members; the church admin may do so for recovery, and each change
// is recorded. Adding someone who is already a member never changes their office.
router.post('/groups/:id/members', requireAuth, async (req, res) => {
  try {
    const { id } = req.params;
    const access = await groupRules.loadAccess(req.user, id);
    if (!access) return res.status(404).json({ error: 'Group not found' });
    if (!groupRules.can.lead(access)) return res.status(403).json({ error: 'Only the chair or leader can add members' });
    const { userId } = req.body;
    const role = req.body.role || groupRules.MEMBER;
    if (!userId) return res.status(400).json({ error: 'userId is required' });
    if (!groupRules.isValidRole(access.group.group_type, role)) return res.status(400).json({ error: 'That office does not exist in this group' });
    if (access.group.group_type === 'PRIVATE' && role !== groupRules.MEMBER) {
      return res.status(400).json({ error: 'Private groups have one leader, their creator' });
    }
    if (role !== groupRules.MEMBER) {
      const leaderExists = await groupRules.hasLeadingHolder(id, access.group.group_type);
      if (!groupRules.canAssignOffice(access, role, leaderExists)) {
        return res.status(403).json({ error: 'Only the chair or leader can give this office' });
      }
    }
    const target = await query('SELECT id FROM users WHERE id = $1', [userId]);
    if (!target.rows.length) return res.status(404).json({ error: 'Member not found' });

    const outcome = await withTransaction(async (client) => {
      const inserted = await client.query(
        `INSERT INTO group_memberships (group_id, user_id, role, joined_at, assigned_by, role_changed_at)
         VALUES ($1, $2, 'MEMBER', $3, $4, $3)
         ON CONFLICT (group_id, user_id) DO NOTHING
         RETURNING role`,
        [id, userId, Date.now(), req.user.id]
      );
      if (!inserted.rows.length) return 'existing';
      await groupRules.audit((text, params) => client.query(text, params), { groupId: id, actorId: req.user.id, action: 'MEMBER_ADDED', targetType: 'USER', targetId: userId });
      if (role !== groupRules.MEMBER) await assignOffice(client, { group: access.group, actorId: req.user.id, userId, role });
      return 'added';
    });

    if (outcome === 'existing') {
      if (role !== groupRules.MEMBER) return res.status(409).json({ error: 'Already a member. Use the office control to change their office.' });
      return res.json({ success: true, added: false, message: 'Already a member of this group' });
    }
    res.json({ success: true, added: true, message: 'Member added to group successfully' });
  } catch (err) {
    console.error('Error adding member to group');
    res.status(500).json({ error: 'Failed to add member to group' });
  }
});

// PUT /api/community/groups/:id/members/:userId/role { role }
// The chair or leader assigns offices. The church admin may make only the first chair or leader.
router.put('/groups/:id/members/:userId/role', requireAuth, async (req, res) => {
  try {
    const { id, userId } = req.params;
    const access = await groupRules.loadAccess(req.user, id);
    if (!access) return res.status(404).json({ error: 'Group not found' });
    const { group } = access;
    const role = req.body.role;
    if (group.group_type === 'PRIVATE') return res.status(400).json({ error: 'Private groups have one leader, their creator' });
    if (!groupRules.isValidRole(group.group_type, role)) return res.status(400).json({ error: 'That office does not exist in this group' });

    const current = await query('SELECT role FROM group_memberships WHERE group_id = $1 AND user_id = $2', [id, userId]);
    if (!current.rows.length) return res.status(404).json({ error: 'Member not found in this group' });
    const previousRole = current.rows[0].role;
    const leading = groupRules.LEADING_OFFICE[group.group_type];
    const leaderExists = await groupRules.hasLeadingHolder(id, group.group_type);
    if (!groupRules.canAssignOffice(access, role, leaderExists)) {
      return res.status(403).json({ error: 'Only the chair or leader can change offices' });
    }
    if (previousRole === leading && role !== leading) {
      return res.status(409).json({ error: 'Name another chair or leader first, so this office is never empty' });
    }
    if (previousRole === role) return res.json({ success: true, role });

    await withTransaction(async (client) => {
      if (role === groupRules.MEMBER) {
        await client.query(
          `UPDATE group_memberships SET role = 'MEMBER', assigned_by = $3, role_changed_at = $4
           WHERE group_id = $1 AND user_id = $2`,
          [id, userId, req.user.id, Date.now()]
        );
        await groupRules.audit((text, params) => client.query(text, params), { groupId: id, actorId: req.user.id, action: 'OFFICE_REMOVED', targetType: 'USER', targetId: userId, detail: `was ${previousRole}` });
      } else {
        await assignOffice(client, { group, actorId: req.user.id, userId, role });
      }
    });
    res.json({ success: true, role });
  } catch (err) {
    console.error('Error changing office');
    res.status(500).json({ error: 'Failed to change office' });
  }
});

// PUT /api/community/groups/:id/settings { postPolicy?, commentPolicy?, name?, description? }
// The chair or leader, and the church admin. The secretary cannot edit (D3).
router.put('/groups/:id/settings', requireAuth, async (req, res) => {
  try {
    const { id } = req.params;
    const access = await groupRules.loadAccess(req.user, id);
    if (!access) return res.status(404).json({ error: 'Group not found' });
    if (!groupRules.can.lead(access)) return res.status(403).json({ error: 'Only the chair or leader can change these settings' });
    const { group } = access;
    const body = req.body || {};
    if (body.postPolicy !== undefined && !groupRules.POLICIES.includes(body.postPolicy)) {
      return res.status(400).json({ error: 'Posting must be for all members or for admins only' });
    }
    if (body.commentPolicy !== undefined && !groupRules.POLICIES.includes(body.commentPolicy)) {
      return res.status(400).json({ error: 'Commenting must be for all members or for admins only' });
    }
    const name = body.name === undefined ? group.name : String(body.name).trim();
    if (!name || name.length > 128) return res.status(400).json({ error: 'Group name must be 1 to 128 characters' });
    const description = body.description === undefined ? group.description : String(body.description).trim().slice(0, 2000);
    const postPolicy = body.postPolicy === undefined ? group.post_policy : body.postPolicy;
    const commentPolicy = body.commentPolicy === undefined ? group.comment_policy : body.commentPolicy;

    const changes = [];
    if (name !== group.name) changes.push(`name: ${group.name} -> ${name}`);
    if (description !== group.description) changes.push('description changed');
    if (postPolicy !== group.post_policy) changes.push(`posting: ${group.post_policy} -> ${postPolicy}`);
    if (commentPolicy !== group.comment_policy) changes.push(`comments: ${group.comment_policy} -> ${commentPolicy}`);

    await withTransaction(async (client) => {
      await client.query(
        'UPDATE community_groups SET name = $2, description = $3, post_policy = $4, comment_policy = $5 WHERE id = $1',
        [id, name, description, postPolicy, commentPolicy]
      );
      if (changes.length) {
        await groupRules.audit((text, params) => client.query(text, params), { groupId: id, actorId: req.user.id, action: 'SETTINGS_CHANGED', detail: changes.join('; ') });
      }
    });
    res.json({
      success: true,
      group: { id, name, description, group_type: group.group_type, post_policy: postPolicy, comment_policy: commentPolicy },
    });
  } catch (err) {
    console.error('Error saving group settings');
    res.status(500).json({ error: 'Failed to save settings' });
  }
});

// GET /api/community/groups/:id/audit: the group's log, for moderators and the church admin.
router.get('/groups/:id/audit', requireAuth, async (req, res) => {
  try {
    const { id } = req.params;
    const access = await groupRules.loadAccess(req.user, id);
    if (!access) return res.status(404).json({ error: 'Group not found' });
    if (!groupRules.can.moderate(access)) return res.status(403).json({ error: 'Only moderators can read this log' });
    const result = await query(
      `SELECT a.id, a.action, a.target_type, a.target_id, a.detail, a.created_at, a.actor_id, u.name AS actor_name
       FROM group_audit_log a
       LEFT JOIN users u ON u.id = a.actor_id
       WHERE a.group_id = $1
       ORDER BY a.created_at DESC
       LIMIT 200`,
      [id]
    );
    res.json({ entries: result.rows });
  } catch (err) {
    console.error('Error reading group log');
    res.status(500).json({ error: 'Failed to load the log' });
  }
});

// DELETE /api/community/groups/:id/members/:userId
// A member may leave. Anyone else is removed by the chair or leader (or the church admin).
// A chair or leader must hand the office over before leaving or being removed.
router.delete('/groups/:id/members/:userId', requireAuth, async (req, res) => {
  try {
    const { id, userId } = req.params;
    const access = await groupRules.loadAccess(req.user, id);
    if (!access) return res.status(404).json({ error: 'Group not found' });
    const { group } = access;
    const isSelf = userId === req.user.id;
    if (!isSelf && !groupRules.can.lead(access)) return res.status(403).json({ error: 'Only the chair or leader can remove members' });
    if (group.group_type === 'PRIVATE' && group.created_by === userId) return res.status(400).json({ error: 'The owner cannot be removed' });

    const current = await query('SELECT role FROM group_memberships WHERE group_id = $1 AND user_id = $2', [id, userId]);
    if (!current.rows.length) return res.status(404).json({ error: 'Member not found in this group' });
    const leading = groupRules.LEADING_OFFICE[group.group_type];
    if (current.rows[0].role === leading) {
      const others = await query(
        'SELECT COUNT(*)::int AS n FROM group_memberships WHERE group_id = $1 AND role = $2 AND user_id <> $3',
        [id, leading, userId]
      );
      if (others.rows[0].n === 0) {
        return res.status(409).json({ error: 'Hand the chair or leader office to another member first' });
      }
    }

    await withTransaction(async (client) => {
      await client.query('DELETE FROM group_memberships WHERE group_id = $1 AND user_id = $2', [id, userId]);
      await groupRules.audit((text, params) => client.query(text, params), {
        groupId: id,
        actorId: req.user.id,
        action: isSelf ? 'MEMBER_LEFT' : 'MEMBER_REMOVED',
        targetType: 'USER',
        targetId: userId,
        detail: `was ${current.rows[0].role}`,
      });
    });
    res.json({ success: true });
  } catch (err) {
    console.error('Error removing member');
    res.status(500).json({ error: 'Could not remove member' });
  }
});

// ============================================================================
// 3. PRIVATE 1-TO-1 MESSAGING
// ============================================================================

// Existing conversations keep their readable id. A pair whose joined id would not
// fit the 64-character column gets a stable hashed id instead (both sides derive the same value).
function getConversationId(u1, u2) {
  const joined = [u1, u2].sort().join('_');
  if (joined.length <= 64) return joined;
  return 'c_' + require('crypto').createHash('sha256').update(joined).digest('hex').slice(0, 62);
}

// GET /api/community/conversations
router.get('/conversations', requireAuth, async (req, res) => {
  try {
    const userId = req.user.id;

    const result = await query(
      `SELECT DISTINCT ON (
         CASE WHEN m.sender_id = $1 THEN m.receiver_id ELSE m.sender_id END
       )
         CASE WHEN m.sender_id = $1 THEN m.receiver_id ELSE m.sender_id END AS partner_id,
         u.name AS partner_name,
         u.avatar_url AS partner_avatar,
         m.id AS last_message_id,
         m.content AS last_message_content,
         m.media_url AS last_message_media,
         m.delivery_status AS last_delivery_status,
         m.created_at AS last_message_time,
         (
           SELECT COUNT(*) FROM messages unread
           WHERE unread.sender_id = (CASE WHEN m.sender_id = $1 THEN m.receiver_id ELSE m.sender_id END)
             AND unread.receiver_id = $1
             AND unread.delivery_status != 'READ'
         ) AS unread_count
       FROM messages m
       JOIN users u ON u.id = (CASE WHEN m.sender_id = $1 THEN m.receiver_id ELSE m.sender_id END)
       WHERE m.sender_id = $1 OR m.receiver_id = $1
       ORDER BY (CASE WHEN m.sender_id = $1 THEN m.receiver_id ELSE m.sender_id END), m.created_at DESC`,
      [userId]
    );

    res.json({ conversations: result.rows });
  } catch (err) {
    console.error('Error fetching conversations');
    res.status(500).json({ error: 'Failed to fetch conversations' });
  }
});

// GET /api/community/messages/:partnerId
router.get('/messages/:partnerId', requireAuth, async (req, res) => {
  try {
    const { partnerId } = req.params;
    const userId = req.user.id;

    const result = await query(
      `SELECT m.id, m.conversation_id, m.sender_id, m.receiver_id, m.content,
              m.media_url, m.delivery_status, m.created_at, m.delivered_at,
              u.name AS sender_name
       FROM messages m
       JOIN users u ON m.sender_id = u.id
       WHERE (m.sender_id = $1 AND m.receiver_id = $2)
          OR (m.sender_id = $2 AND m.receiver_id = $1)
       ORDER BY m.created_at ASC
       LIMIT 100`,
      [userId, partnerId]
    );

    res.json({ messages: result.rows });
  } catch (err) {
    console.error('Error fetching messages');
    res.status(500).json({ error: 'Failed to fetch messages' });
  }
});

// POST /api/community/messages
router.post('/messages', requireAuth, async (req, res) => {
  try {
    const { id, receiverId, content, mediaUrl = '' } = req.body;

    if (!receiverId) {
      return res.status(400).json({ error: 'receiverId is required' });
    }
    if ((!content || !content.trim()) && !mediaUrl) {
      return res.status(400).json({ error: 'Message content or media attachment is required' });
    }

    if (!await ownsMedia(req.user.id, mediaUrl)) return res.status(400).json({ error: 'Choose a photo uploaded by your account' });
    const receiverCheck = await query('SELECT name FROM users WHERE id = $1', [receiverId]);
    if (receiverCheck.rows.length === 0) {
      return res.status(404).json({ error: 'Recipient member not found' });
    }

    if (receiverId === req.user.id) return res.status(400).json({ error: 'Choose another member' });
    const blockedPair = await query('SELECT 1 FROM user_blocks WHERE (blocker_id = $1 AND blocked_id = $2) OR (blocker_id = $2 AND blocked_id = $1) LIMIT 1', [req.user.id, receiverId]);
    if (blockedPair.rows.length) return res.status(403).json({ error: 'You cannot message this member.' });
    const convId = getConversationId(req.user.id, receiverId);
    const msgId = id || `msg_${Date.now()}_${crypto.randomBytes(4).toString('hex')}`;
    const previous = await query('SELECT * FROM messages WHERE id = $1', [msgId]);
    if (previous.rows.length) {
      if (previous.rows[0].sender_id !== req.user.id || previous.rows[0].receiver_id !== receiverId)
        return res.status(409).json({ error: 'Message identifier already in use' });
      return res.json({ message: previous.rows[0] });
    }
    const now = Date.now();

    const message = await withTransaction(async (client) => {
      const insertRes = await client.query(
        `INSERT INTO messages (id, conversation_id, sender_id, receiver_id, content, media_url, delivery_status, created_at, delivered_at)
         VALUES ($1, $2, $3, $4, $5, $6, 'SENT', $7, NULL)
         RETURNING *`,
        [msgId, convId, req.user.id, receiverId, (content || '').trim(), mediaUrl, now]
      );

      const notifId = `notif_${Date.now()}_${crypto.randomBytes(4).toString('hex')}`;
      await client.query(
        `INSERT INTO in_app_notifications (id, user_id, actor_id, actor_name, type, target_id, title, body, is_read, created_at)
         VALUES ($1, $2, $3, $4, 'MESSAGE', $5, $6, $7, FALSE, $8)`,
        [
          notifId,
          receiverId,
          req.user.id,
          req.user.name || 'A saint',
          req.user.id,
          `New Message from ${req.user.name || 'A member'}`,
          content ? content.slice(0, 80) : '📷 Photo attachment',
          now
        ]
      );
      return insertRes.rows[0];
    });

    res.status(201).json({ message });
  } catch (err) {
    console.error('Error sending message');
    res.status(500).json({ error: 'Failed to send message' });
  }
});

// POST /api/community/messages/ack
router.post('/messages/ack', requireAuth, async (req, res) => {
  try {
    const { messageIds = [], status = 'READ' } = req.body;
    if (!['DELIVERED', 'READ'].includes(status)) return res.status(400).json({ error: 'Invalid acknowledgement status' });
    if (!Array.isArray(messageIds) || messageIds.length === 0) {
      return res.json({ updated: 0 });
    }

    const resUpdate = await query(
      `UPDATE messages
       SET delivery_status = $1
       WHERE id = ANY($2::text[]) AND receiver_id = $3 AND delivery_status != 'READ'
       RETURNING id`,
      [status, messageIds, req.user.id]
    );

    res.json({ updated: resUpdate.rowCount });
  } catch (err) {
    console.error('Error acknowledging messages');
    res.status(500).json({ error: 'Failed to acknowledge messages' });
  }
});

// ============================================================================
// 4. MEDIA ATTACHMENTS (IMAGE UPLOAD & VALIDATION)
// ============================================================================

// POST /api/community/media/upload
router.post('/media/upload', requireAuth, async (req, res) => {
  try {
    const { base64Data, filename } = req.body;

    if (!base64Data) {
      return res.status(400).json({ error: 'base64Data string is required' });
    }

    const cleanBase64 = base64Data.replace(/^data:image\/[a-zA-Z]+;base64,/, '');
    const buffer = Buffer.from(cleanBase64, 'base64');

    const validated = validateAndSanitizeImage(buffer);

    const ext = validated.format === 'jpeg' ? 'jpg' : validated.format;
    const saveFilename = `att_${Date.now()}_${crypto.randomBytes(4).toString('hex')}.${ext}`;
    const filePath = path.join(UPLOADS_DIR, saveFilename);

    fs.writeFileSync(filePath, validated.buffer);
    try {
      await query('INSERT INTO community_media (filename, owner_id, created_at) VALUES ($1, $2, $3)', [saveFilename, req.user.id, Date.now()]);
    } catch (error) { fs.unlinkSync(filePath); throw error; }

    res.status(201).json({
      mediaUrl: `/uploads/${saveFilename}`,
      format: validated.format,
      width: validated.width,
      height: validated.height,
      sizeBytes: validated.sizeBytes
    });
  } catch (err) {
    console.error('Media upload validation error');
    res.status(400).json({ error: err.message });
  }
});

// ============================================================================
// 5. EVENTS & RSVPS
// ============================================================================

// POST /api/community/posts/:id/rsvp
router.post('/posts/:id/rsvp', requireAuth, async (req, res) => {
  try {
    const { id } = req.params;
    if (!await canAccessPost(req.user, id)) return res.status(404).json({ error: 'Post unavailable' });
    const { status = 'ATTENDING' } = req.body;
    const validStatuses = ['ATTENDING', 'DECLINED'];

    if (!validStatuses.includes(status.toUpperCase())) {
      return res.status(400).json({ error: 'Invalid status. Allowed: ATTENDING, DECLINED' });
    }

    const postCheck = await query("SELECT type FROM community_posts WHERE id = $1 AND type = 'EVENT'", [id]);
    if (postCheck.rows.length === 0) {
      return res.status(404).json({ error: 'Event post not found' });
    }

    const rsvpStatus = status.toUpperCase();
    const now = Date.now();

    await query(
      `INSERT INTO event_rsvps (post_id, user_id, status, updated_at)
       VALUES ($1, $2, $3, $4)
       ON CONFLICT (post_id, user_id) DO UPDATE SET status = EXCLUDED.status, updated_at = EXCLUDED.updated_at`,
      [id, req.user.id, rsvpStatus, now]
    );

    const countRes = await query(
      `SELECT
         COUNT(*) FILTER (WHERE status = 'ATTENDING') AS attending_count,
         COUNT(*) FILTER (WHERE status = 'DECLINED') AS declined_count
       FROM event_rsvps
       WHERE post_id = $1`,
      [id]
    );

    res.json({
      success: true,
      status: rsvpStatus,
      attendingCount: parseInt(countRes.rows[0].attending_count, 10),
      declinedCount: parseInt(countRes.rows[0].declined_count, 10)
    });
  } catch (err) {
    console.error('Error recording RSVP');
    res.status(500).json({ error: 'Failed to record RSVP' });
  }
});

// GET /api/community/posts/:id/rsvps
router.get('/posts/:id/rsvps', optionalAuth, async (req, res) => {
  try {
    const { id } = req.params;
    if (!await canAccessPost(req.user, id)) return res.status(404).json({ error: 'Post unavailable' });
    const countRes = await query(
      `SELECT
         COUNT(*) FILTER (WHERE status = 'ATTENDING') AS attending_count,
         COUNT(*) FILTER (WHERE status = 'DECLINED') AS declined_count
       FROM event_rsvps
       WHERE post_id = $1`,
      [id]
    );

    let userStatus = null;
    if (req.user) {
      const userRsvp = await query('SELECT status FROM event_rsvps WHERE post_id = $1 AND user_id = $2', [id, req.user.id]);
      if (userRsvp.rows.length > 0) {
        userStatus = userRsvp.rows[0].status;
      }
    }

    res.json({
      attendingCount: parseInt(countRes.rows[0].attending_count, 10),
      declinedCount: parseInt(countRes.rows[0].declined_count, 10),
      userStatus
    });
  } catch (err) {
    console.error('Error fetching RSVPs');
    res.status(500).json({ error: 'Failed to fetch RSVPs' });
  }
});

// ============================================================================
// 6. DAILY BIBLE CHALLENGE
// ============================================================================

// GET /api/community/challenge/today
router.get('/challenge/today', optionalAuth, async (req, res) => {
  try {
    await ensureSeedData();
    const today = getNairobiDateString();

    const chalRes = await query('SELECT * FROM daily_challenges WHERE date = $1', [today]);
    if (chalRes.rows.length === 0) {
      return res.status(404).json({ error: 'No challenge scheduled for today' });
    }

    const challenge = chalRes.rows[0];
    let isCompleted = false;

    if (req.user) {
      const compCheck = await query(
        'SELECT 1 FROM user_challenge_completions WHERE user_id = $1 AND date = $2',
        [req.user.id, today]
      );
      isCompleted = compCheck.rows.length > 0;
    }

    res.json({
      date: challenge.date,
      riddleId: challenge.riddle_id,
      question: challenge.question,
      hint: challenge.hint,
      isCompleted
    });
  } catch (err) {
    console.error('Error fetching daily challenge');
    res.status(500).json({ error: 'Failed to fetch daily challenge' });
  }
});

// POST /api/community/challenge/submit
router.post('/challenge/submit', requireAuth, async (req, res) => {
  try {
    const { answer } = req.body;
    if (!answer || !answer.trim()) {
      return res.status(400).json({ error: 'Answer is required' });
    }

    const today = getNairobiDateString();
    const chalRes = await query('SELECT * FROM daily_challenges WHERE date = $1', [today]);
    if (chalRes.rows.length === 0) {
      return res.status(404).json({ error: 'No challenge scheduled for today' });
    }

    const challenge = chalRes.rows[0];

    const compCheck = await query(
      'SELECT 1 FROM user_challenge_completions WHERE user_id = $1 AND date = $2',
      [req.user.id, today]
    );
    if (compCheck.rows.length > 0) {
      return res.json({
        success: true,
        alreadyCompleted: true,
        message: 'You have already completed today\'s challenge! Great job.',
        xpAwarded: 0
      });
    }

    const normalize = str => str.toLowerCase().replace(/[^a-z0-9]/g, '');
    const isCorrect = normalize(answer) === normalize(challenge.answer) ||
                      normalize(answer).includes(normalize(challenge.answer));

    if (!isCorrect) {
      return res.json({
        success: false,
        message: 'Not quite! Ponder the scripture hint and try again.',
        hint: challenge.hint
      });
    }

    const now = Date.now();
    await withTransaction(async (client) => {
      await client.query(
        'INSERT INTO user_challenge_completions (user_id, date, completed_at) VALUES ($1, $2, $3)',
        [req.user.id, today, now]
      );
      await client.query('UPDATE users SET xp = xp + 20 WHERE id = $1', [req.user.id]);
    });

    res.json({
      success: true,
      alreadyCompleted: false,
      message: 'Amen! Correct answer. +20 Spiritual XP awarded!',
      xpAwarded: 20
    });
  } catch (err) {
    console.error('Error submitting challenge');
    res.status(500).json({ error: 'Failed to submit challenge' });
  }
});

// ============================================================================
// 7. IN-APP NOTIFICATIONS
// ============================================================================

// GET /api/community/notifications
router.get('/notifications', requireAuth, async (req, res) => {
  try {
    const result = await query(
      `SELECT id, user_id, actor_id, actor_name, type, target_id, title, body, is_read, created_at
       FROM in_app_notifications
       WHERE user_id = $1
       ORDER BY created_at DESC
       LIMIT 50`,
      [req.user.id]
    );

    const unreadCountRes = await query(
      'SELECT COUNT(*) FROM in_app_notifications WHERE user_id = $1 AND is_read = FALSE',
      [req.user.id]
    );

    res.json({
      notifications: result.rows,
      unreadCount: parseInt(unreadCountRes.rows[0].count, 10)
    });
  } catch (err) {
    console.error('Error fetching notifications');
    res.status(500).json({ error: 'Failed to fetch notifications' });
  }
});

// POST /api/community/notifications/read
router.post('/notifications/read', requireAuth, async (req, res) => {
  try {
    const { notificationIds } = req.body;
    if (Array.isArray(notificationIds) && notificationIds.length > 0) {
      await query(
        'UPDATE in_app_notifications SET is_read = TRUE WHERE id = ANY($1::text[]) AND user_id = $2',
        [notificationIds, req.user.id]
      );
    } else {
      await query('UPDATE in_app_notifications SET is_read = TRUE WHERE user_id = $1', [req.user.id]);
    }

    res.json({ success: true });
  } catch (err) {
    console.error('Error marking notifications as read');
    res.status(500).json({ error: 'Failed to update notifications' });
  }
});

// ============================================================================
// 8. MEMBER PROFILE (BIO & PHOTO UPDATE)
// ============================================================================

// PUT /api/community/profile
router.put('/profile', requireAuth, async (req, res) => {
  try {
    const { name, bio, avatarUrl } = req.body;

    const userRes = await query('SELECT * FROM users WHERE id = $1', [req.user.id]);
    if (userRes.rows.length === 0) {
      return res.status(404).json({ error: 'User not found' });
    }

    const currentUser = userRes.rows[0];
    const updatedName = name !== undefined ? name.trim() : currentUser.name;
    const updatedBio = bio !== undefined ? bio.trim() : (currentUser.bio || '');
    if (avatarUrl !== undefined) {
      if (typeof avatarUrl !== 'string' || avatarUrl.length > 500) {
        return res.status(400).json({ error: 'Invalid profile picture reference' });
      }
      const candidateAvatar = avatarUrl.trim();
      const isDefaultAvatar = candidateAvatar === '' || /^default:(?:0?[1-9]|1[0-9]|20)$/.test(candidateAvatar);
      if (!isDefaultAvatar && !await ownsMedia(req.user.id, candidateAvatar)) {
        return res.status(400).json({ error: 'Profile picture must be a default avatar or an upload owned by this account' });
      }
    }
    const updatedAvatar = avatarUrl !== undefined ? avatarUrl.trim() : (currentUser.avatar_url || '');
    const now = Date.now();

    const updateRes = await query(
      `UPDATE users
       SET name = $1, bio = $2, avatar_url = $3, updated_at = $4
       WHERE id = $5
       RETURNING id, phone, name, role, campus_id, avatar_url, bio, xp, streak, grace_points`,
      [updatedName, updatedBio, updatedAvatar, now, req.user.id]
    );

    res.json({ user: updateRes.rows[0] });
  } catch (err) {
    console.error('Error updating profile');
    res.status(500).json({ error: 'Failed to update profile' });
  }
});

// Authenticated directory exposes names/IDs only, never phone numbers or emails.
router.get('/members', requireAuth, async (req, res) => {
  try {
    const search = String(req.query.search || '').trim().slice(0, 80);
    // A block in either direction hides the member from the directory, as it does from profiles.
    const result = await query(`SELECT id, name, avatar_url FROM users u
      WHERE u.id != $1 AND u.name ILIKE $2 AND u.is_active = TRUE
        AND NOT EXISTS (SELECT 1 FROM user_blocks b
                         WHERE (b.blocker_id = $1 AND b.blocked_id = u.id) OR (b.blocker_id = u.id AND b.blocked_id = $1))
      ORDER BY name, id LIMIT 50`, [req.user.id, `%${search}%`]);
    res.json({ members: result.rows });
  } catch (error) { res.status(500).json({ error: 'Could not load members' }); }
});

// ============================================================================
// 2b. REPORTS, BLOCKS AND HIDDEN POSTS
// ============================================================================

const REPORT_TARGETS = ['POST', 'COMMENT', 'MEMBER'];

// POST /api/community/reports { targetType, targetId, reason, groupId? }
// Reports go to the group's moderators and the church admin. Reporting the same thing twice is a no-op.
router.post('/reports', requireAuth, async (req, res) => {
  try {
    const { targetType, targetId } = req.body;
    const reason = String(req.body.reason || '').trim();
    if (!REPORT_TARGETS.includes(targetType) || !targetId) return res.status(400).json({ error: 'Choose what you are reporting' });
    if (!reason) return res.status(400).json({ error: 'Tell us briefly why you are reporting this' });
    if (reason.length > 500) return res.status(400).json({ error: 'Keep the reason under 500 characters' });

    let groupId = null;
    if (targetType === 'MEMBER') {
      if (targetId === req.user.id) return res.status(400).json({ error: 'You cannot report yourself' });
      const member = await query('SELECT id FROM users WHERE id = $1', [targetId]);
      if (!member.rows.length) return res.status(404).json({ error: 'Member not found' });
      if (req.body.groupId) {
        const access = await groupRules.loadAccess(req.user, req.body.groupId);
        if (!access || !access.isMember) return res.status(403).json({ error: 'You can only report from a group you belong to' });
        groupId = req.body.groupId;
      }
    } else {
      const found = targetType === 'POST'
        ? await query('SELECT id AS post_id, group_id FROM community_posts WHERE id = $1', [targetId])
        : await query(
          'SELECT c.post_id, p.group_id FROM post_comments c JOIN community_posts p ON p.id = c.post_id WHERE c.id = $1',
          [targetId]
        );
      if (!found.rows.length) return res.status(404).json({ error: 'Not found' });
      if (!await canAccessPost(req.user, found.rows[0].post_id)) return res.status(404).json({ error: 'Not found' });
      groupId = found.rows[0].group_id || null;
    }

    const inserted = await query(
      `INSERT INTO community_reports (id, reporter_id, target_type, target_id, group_id, reason, status, created_at)
       VALUES ($1, $2, $3, $4, $5, $6, 'OPEN', $7)
       ON CONFLICT (reporter_id, target_type, target_id) DO NOTHING
       RETURNING id`,
      [`report_${Date.now()}_${crypto.randomBytes(4).toString('hex')}`, req.user.id, targetType, targetId, groupId, reason, Date.now()]
    );
    res.status(inserted.rows.length ? 201 : 200).json({ success: true, duplicate: inserted.rows.length === 0 });
  } catch (err) {
    console.error('Error saving report');
    res.status(500).json({ error: 'Failed to send report' });
  }
});

// GET /api/community/reports: open reports the caller can decide (group moderators and the church admin).
router.get('/reports', requireAuth, async (req, res) => {
  try {
    const result = await query(
      `SELECT r.id, r.target_type, r.target_id, r.group_id, r.reason, r.created_at, r.reporter_id,
              g.name AS group_name, u.name AS reporter_name,
              COALESCE(p.content, c.content) AS target_text
       FROM community_reports r
       LEFT JOIN community_groups g ON g.id = r.group_id
       LEFT JOIN users u ON u.id = r.reporter_id
       LEFT JOIN community_posts p ON r.target_type = 'POST' AND p.id = r.target_id
       LEFT JOIN post_comments c ON r.target_type = 'COMMENT' AND c.id = r.target_id
       WHERE r.status = 'OPEN' AND (
         $1::boolean
         OR EXISTS (SELECT 1 FROM group_memberships gm
                    WHERE gm.group_id = r.group_id AND gm.user_id = $2 AND gm.role = ANY($3::text[]))
         OR EXISTS (SELECT 1 FROM community_groups pg
                    WHERE pg.id = r.group_id AND pg.group_type = 'PRIVATE' AND pg.created_by = $2)
       )
       ORDER BY r.created_at DESC
       LIMIT 100`,
      [groupRules.isChurchAdmin(req.user), req.user.id, [...groupRules.MODERATOR_OFFICES]]
    );
    res.json({ reports: result.rows });
  } catch (err) {
    console.error('Error loading reports');
    res.status(500).json({ error: 'Failed to load reports' });
  }
});

// POST /api/community/reports/:id/resolve { action: 'DISMISS' | 'REMOVE_CONTENT' }
router.post('/reports/:id/resolve', requireAuth, async (req, res) => {
  try {
    const { id } = req.params;
    const action = req.body.action;
    if (!['DISMISS', 'REMOVE_CONTENT'].includes(action)) return res.status(400).json({ error: 'Choose dismiss or remove' });
    const found = await query('SELECT * FROM community_reports WHERE id = $1', [id]);
    if (!found.rows.length) return res.status(404).json({ error: 'Report not found' });
    const report = found.rows[0];
    if (report.status !== 'OPEN') return res.status(409).json({ error: 'This report is already decided' });
    if (action === 'REMOVE_CONTENT' && report.target_type === 'MEMBER') {
      return res.status(400).json({ error: 'A member report can only be dismissed here' });
    }
    const allowed = groupRules.isChurchAdmin(req.user) || (report.group_id && await canModerateGroup(req.user, report.group_id));
    if (!allowed) return res.status(403).json({ error: 'Only moderators can decide this report' });

    const newStatus = action === 'REMOVE_CONTENT' ? 'REMOVED' : 'DISMISSED';
    await withTransaction(async (client) => {
      if (action === 'REMOVE_CONTENT' && report.target_type === 'POST') {
        await client.query('DELETE FROM community_posts WHERE id = $1', [report.target_id]);
        await client.query('DELETE FROM prayers WHERE id = $1', [report.target_id]);
      }
      if (action === 'REMOVE_CONTENT' && report.target_type === 'COMMENT') {
        const removed = await client.query('DELETE FROM post_comments WHERE id = $1 RETURNING post_id', [report.target_id]);
        if (removed.rows.length) {
          await client.query('UPDATE community_posts SET comment_count = GREATEST(comment_count - 1, 0) WHERE id = $1', [removed.rows[0].post_id]);
        }
      }
      await client.query(
        `UPDATE community_reports SET status = $3, resolved_by = $4, resolved_at = $5
         WHERE target_type = $1 AND target_id = $2 AND status = 'OPEN'`,
        [report.target_type, report.target_id, newStatus, req.user.id, Date.now()]
      );
      await groupRules.audit((text, params) => client.query(text, params), {
        groupId: report.group_id,
        actorId: req.user.id,
        action: 'REPORT_RESOLVED',
        targetType: report.target_type,
        targetId: report.target_id,
        detail: newStatus,
      });
    });
    res.json({ success: true, status: newStatus });
  } catch (err) {
    console.error('Error resolving report');
    res.status(500).json({ error: 'Failed to resolve report' });
  }
});

// GET /api/community/blocks: members the caller has blocked.
router.get('/blocks', requireAuth, async (req, res) => {
  try {
    const result = await query(
      `SELECT u.id, u.name, u.avatar_url FROM user_blocks b
       JOIN users u ON u.id = b.blocked_id
       WHERE b.blocker_id = $1
       ORDER BY u.name`,
      [req.user.id]
    );
    res.json({ blocked: result.rows });
  } catch (err) {
    res.status(500).json({ error: 'Failed to load blocked members' });
  }
});

// POST /api/community/blocks { userId }: hides their posts and comments from the caller and stops direct messages.
router.post('/blocks', requireAuth, async (req, res) => {
  try {
    const { userId } = req.body;
    if (!userId || userId === req.user.id) return res.status(400).json({ error: 'Choose another member' });
    const target = await query('SELECT id FROM users WHERE id = $1', [userId]);
    if (!target.rows.length) return res.status(404).json({ error: 'Member not found' });
    await query(
      'INSERT INTO user_blocks (blocker_id, blocked_id, created_at) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING',
      [req.user.id, userId, Date.now()]
    );
    res.status(201).json({ success: true });
  } catch (err) {
    res.status(500).json({ error: 'Failed to block member' });
  }
});

// DELETE /api/community/blocks/:userId
router.delete('/blocks/:userId', requireAuth, async (req, res) => {
  try {
    await query('DELETE FROM user_blocks WHERE blocker_id = $1 AND blocked_id = $2', [req.user.id, req.params.userId]);
    res.json({ success: true });
  } catch (err) {
    res.status(500).json({ error: 'Failed to unblock member' });
  }
});

// POST /api/community/posts/:id/hide: removes the post from the caller's own feed only.
router.post('/posts/:id/hide', requireAuth, async (req, res) => {
  try {
    if (!await canAccessPost(req.user, req.params.id)) return res.status(404).json({ error: 'Post unavailable' });
    await query(
      'INSERT INTO user_post_hides (user_id, post_id, created_at) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING',
      [req.user.id, req.params.id, Date.now()]
    );
    res.status(201).json({ success: true });
  } catch (err) {
    res.status(500).json({ error: 'Failed to hide post' });
  }
});

// DELETE /api/community/posts/:id/hide
router.delete('/posts/:id/hide', requireAuth, async (req, res) => {
  try {
    await query('DELETE FROM user_post_hides WHERE user_id = $1 AND post_id = $2', [req.user.id, req.params.id]);
    res.json({ success: true });
  } catch (err) {
    res.status(500).json({ error: 'Failed to show post again' });
  }
});


router.get('/classes', requireAuth, async (req, res) => {
  try {
    const result = await query(`SELECT c.*, g.name AS group_name, u.name AS teacher_name
      FROM community_classes c JOIN community_groups g ON g.id = c.group_id
      JOIN users u ON u.id = c.created_by
      WHERE g.is_active = TRUE AND ($2 = 'ADMIN' OR g.created_by = $1 OR EXISTS
        (SELECT 1 FROM group_memberships m WHERE m.group_id = g.id AND m.user_id = $1))
      ORDER BY c.starts_at DESC LIMIT 100`, [req.user.id, req.user.role]);
    res.json({ classes: result.rows });
  } catch (error) { res.status(500).json({ error: 'Could not load classes' }); }
});

router.post('/classes', requireAuth, async (req, res) => {
  try {
    const { groupId, title, description = '', startsAt, durationMinutes = 60 } = req.body;
    if (!groupId || !await canManageGroup(req.user, groupId)) return res.status(403).json({ error: 'Choose a group you own' });
    if (typeof title !== 'string' || !title.trim() || title.length > 255 ||
        !Number.isSafeInteger(Number(startsAt)) || Number(startsAt) < 1 ||
        !Number.isInteger(Number(durationMinutes)) || Number(durationMinutes) < 5 || Number(durationMinutes) > 480) {
      return res.status(400).json({ error: 'A title, valid date/time and duration of 5–480 minutes are required' });
    }
    const id = req.body.id || `class_${crypto.randomBytes(12).toString('hex')}`;
    const result = await query(`INSERT INTO community_classes
      (id, group_id, title, description, starts_at, duration_minutes, created_by, created_at)
      VALUES ($1,$2,$3,$4,$5,$6,$7,$8)
      ON CONFLICT (id) DO UPDATE SET id = community_classes.id
        WHERE community_classes.created_by = EXCLUDED.created_by
      RETURNING *`, [id, groupId, title.trim(), String(description).slice(0, 10000),
      Number(startsAt), Number(durationMinutes), req.user.id, Date.now()]);
    if (!result.rows.length) return res.status(409).json({ error: 'Class identifier already in use' });
    res.status(201).json({ class: result.rows[0] });
  } catch (error) { res.status(500).json({ error: 'Could not schedule class' }); }
});

router.delete('/classes/:id', requireAuth, async (req, res) => {
  try {
    const result = await query(`UPDATE community_classes SET is_cancelled = TRUE
      WHERE id = $1 AND (created_by = $2 OR $3 = 'ADMIN') RETURNING id`,
      [req.params.id, req.user.id, req.user.role]);
    if (!result.rows.length) return res.status(403).json({ error: 'Only the teacher can cancel this class' });
    res.json({ success: true });
  } catch (error) { res.status(500).json({ error: 'Could not cancel class' }); }
});

module.exports = router;
module.exports.serveMedia = serveMedia;
