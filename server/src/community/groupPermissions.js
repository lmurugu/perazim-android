// Group roles and permissions, as approved on 2026-12-04.
// Source: docs/community/GROUP_ROLES_AND_PERMISSIONS.md. The server decides every check;
// the app only hides controls the server would refuse anyway.

const crypto = require('crypto');
const { query } = require('../db');

const MEMBER = 'MEMBER';
const GROUP_TYPES = ['PRIVATE', 'FELLOWSHIP', 'DEPARTMENT'];
const OFFICIAL_TYPES = ['FELLOWSHIP', 'DEPARTMENT'];
const POLICIES = ['MEMBERS', 'ADMINS'];

// The office that manages membership, offices and settings, and must always be held.
const LEADING_OFFICE = { PRIVATE: 'LEADER', FELLOWSHIP: 'CHAIR', DEPARTMENT: 'LEADER' };

// Offices a member may hold in each group type. Fellowship offices are unique per group.
const OFFICES = {
  PRIVATE: ['LEADER', MEMBER],
  FELLOWSHIP: ['CHAIR', 'VICE_CHAIR', 'SECRETARY', 'TREASURER', MEMBER],
  DEPARTMENT: ['LEADER', MEMBER],
};

// Offices that count as group admins when a group allows posts or comments from admins only.
const ADMIN_OFFICES = new Set(['LEADER', 'CHAIR', 'VICE_CHAIR', 'SECRETARY', 'TREASURER']);
// Offices that may delete posts and comments in the group (D1: the treasurer may not).
const MODERATOR_OFFICES = new Set(['LEADER', 'CHAIR', 'VICE_CHAIR', 'SECRETARY']);

function isChurchAdmin(user) {
  return Boolean(user) && user.role === 'ADMIN';
}

function isValidRole(groupType, role) {
  return (OFFICES[groupType] || []).includes(role);
}

// Loads the group and the caller's standing in it. Returns null for an unknown or inactive group.
// A private group's creator is always its leader, as before this change.
async function loadAccess(user, groupId) {
  const result = await query(
    `SELECT id, name, description, group_type, post_policy, comment_policy, created_by, is_active
       FROM community_groups WHERE id = $1`,
    [groupId]
  );
  const group = result.rows[0];
  if (!group || !group.is_active) return null;

  let membershipRole = null;
  if (user) {
    const membership = await query(
      'SELECT role FROM group_memberships WHERE group_id = $1 AND user_id = $2',
      [groupId, user.id]
    );
    membershipRole = membership.rows[0] ? membership.rows[0].role : null;
  }
  const isPrivateCreator = Boolean(user) && group.group_type === 'PRIVATE' && group.created_by === user.id;
  const office = isPrivateCreator ? 'LEADER' : membershipRole;

  return {
    group,
    office,
    isMember: office !== null,
    isAdmin: isChurchAdmin(user),
  };
}

// Pure checks over a loaded access object. Each one answers one row of the approved matrix.
const can = {
  // Roster and posts: members and the church admin only.
  seeGroup: (access) => access.isAdmin || access.isMember,
  // Delete any post or comment in the group.
  moderate: (access) => access.isAdmin || MODERATOR_OFFICES.has(access.office),
  // Add or remove members, assign offices, change posting and commenting rules,
  // edit the name and description (D2 and D3: the secretary cannot edit).
  lead: (access) => access.isAdmin || access.office === LEADING_OFFICE[access.group.group_type],
  post: (access) => access.isAdmin || (access.isMember && (
    access.group.post_policy === 'MEMBERS' || ADMIN_OFFICES.has(access.office))),
  comment: (access) => access.isAdmin || (access.isMember && (
    access.group.comment_policy === 'MEMBERS' || ADMIN_OFFICES.has(access.office))),
};

// Assigning an office: the leading office may assign any office. The church admin may
// make only the first chair or leader (D4 and the matrix: first appointment only).
function canAssignOffice(access, targetOffice, leadingHolderExists) {
  if (access.office === LEADING_OFFICE[access.group.group_type]) return true;
  return access.isAdmin && !leadingHolderExists && targetOffice === LEADING_OFFICE[access.group.group_type];
}

async function hasLeadingHolder(groupId, groupType) {
  const result = await query(
    'SELECT 1 FROM group_memberships WHERE group_id = $1 AND role = $2 LIMIT 1',
    [groupId, LEADING_OFFICE[groupType]]
  );
  return result.rows.length > 0;
}

// Writes one audit row. `exec` is the query function, or a transaction client's query.
async function audit(exec, { groupId = null, actorId, action, targetType = null, targetId = null, detail = '' }) {
  await exec(
    `INSERT INTO group_audit_log (id, group_id, actor_id, action, target_type, target_id, detail, created_at)
     VALUES ($1, $2, $3, $4, $5, $6, $7, $8)`,
    [
      `audit_${Date.now()}_${crypto.randomBytes(4).toString('hex')}`,
      groupId,
      actorId,
      action,
      targetType,
      targetId,
      String(detail).slice(0, 2000),
      Date.now(),
    ]
  );
}

module.exports = {
  MEMBER,
  GROUP_TYPES,
  OFFICIAL_TYPES,
  POLICIES,
  LEADING_OFFICE,
  OFFICES,
  ADMIN_OFFICES,
  MODERATOR_OFFICES,
  isChurchAdmin,
  isValidRole,
  loadAccess,
  can,
  canAssignOffice,
  hasLeadingHolder,
  audit,
};
