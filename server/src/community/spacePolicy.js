'use strict';

// Community tab permission rules. Pure functions, so every rule has a unit test.
// The routes call these with facts read from the database, never with anything
// the app claims about itself.
//
// ctx = {
//   verified:    true when the account is a VERIFIED_MEMBER,
//   churchRole:  'bishop' | 'leader' | 'member' (from the Announcements space membership),
//   membership:  this member's role in the space ('bishop'|'leader'|'hod'|'member') or null
// }
// space = { type, posting_rule, is_private, id }

const KINDS = ['post', 'announcement', 'event', 'poll'];
const HOD_COUNCIL = 'space_hod_council';

function isBishop(ctx) { return ctx.churchRole === 'bishop'; }
function isLeader(ctx) { return ctx.churchRole === 'leader'; }

// Who may open a space and read what is in it.
function canView(ctx, space) {
  if (!space || !ctx) return false;
  switch (space.type) {
    case 'church':
      return ctx.verified || isBishop(ctx) || isLeader(ctx);
    case 'council':
      if (isBishop(ctx)) return true;
      if (space.id === HOD_COUNCIL && isLeader(ctx)) return true;
      return ctx.membership !== null && ctx.membership !== undefined;
    case 'department':
      return isBishop(ctx) || (ctx.membership !== null && ctx.membership !== undefined);
    default:
      return ctx.membership !== null && ctx.membership !== undefined;
  }
}

// Returns null when posting is refused, or { status, priority, pinned, commentsEnabled }.
function postDecision(ctx, space, kind) {
  if (!KINDS.includes(kind) || kind === 'poll') return null; // polls are not built yet
  if (!canView(ctx, space)) return null;
  switch (space.posting_rule) {
    case 'broadcast':
      if (kind !== 'announcement' && kind !== 'event') return null;
      if (isBishop(ctx)) return { status: 'published', priority: 'high', pinned: kind === 'announcement', commentsEnabled: false };
      if (isLeader(ctx)) return { status: 'pending_approval', priority: 'high', pinned: kind === 'announcement', commentsEnabled: false };
      return null;
    case 'council':
      return { status: 'published', priority: 'normal', pinned: false, commentsEnabled: true };
    case 'department':
      if (kind === 'post') return null; // department members talk in the Chat tab
      if (isBishop(ctx) || ctx.membership === 'hod') {
        return { status: 'published', priority: 'normal', pinned: false, commentsEnabled: false };
      }
      return null;
    case 'members':
      return { status: 'published', priority: 'quiet', pinned: false, commentsEnabled: true };
    default:
      return null;
  }
}

function canChat(ctx, space) {
  if (!canView(ctx, space)) return false;
  return space.type === 'council' || space.type === 'department' || space.type === 'group' || space.type === 'direct';
}

// Remove or pin other people's posts and messages in this space.
function canModerate(ctx, space) {
  if (!canView(ctx, space)) return false;
  if (isBishop(ctx)) return true;
  if (isLeader(ctx) && (space.type === 'church' || space.type === 'council')) return true;
  return space.type === 'department' && ctx.membership === 'hod';
}

// Only the Bishop approves a leader's broadcast.
function canApprove(ctx, space) {
  return isBishop(ctx) && space && space.posting_rule === 'broadcast';
}

// Members join departments themselves. Councils are by appointment only.
function canJoin(ctx, space) {
  return !!space && space.type === 'department' && ctx.verified === true &&
    (ctx.membership === null || ctx.membership === undefined);
}

// "Read by X of Y" is shown to the author and to church leadership.
function canSeeReceipts(ctx, space, post, userId) {
  if (!canView(ctx, space)) return false;
  return post.author_id === userId || isBishop(ctx) || isLeader(ctx) ||
    (space.type === 'department' && ctx.membership === 'hod');
}

module.exports = {
  KINDS,
  canView,
  postDecision,
  canChat,
  canModerate,
  canApprove,
  canJoin,
  canSeeReceipts
};
