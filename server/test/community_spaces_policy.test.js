'use strict';

// Unit tests for the Community tab permission rules (no database).
const assert = require('node:assert/strict');
const policy = require('../src/community/spacePolicy');

const church = { id: 'space_announcements', type: 'church', posting_rule: 'broadcast' };
const leadership = { id: 'space_leadership_council', type: 'council', posting_rule: 'council' };
const hodCouncil = { id: 'space_hod_council', type: 'council', posting_rule: 'council' };
const choir = { id: 'dept_choir', type: 'department', posting_rule: 'department' };

const ctx = (churchRole, membership = null, verified = true) => ({ churchRole, membership, verified });
const bishop = ctx('bishop');
const leader = ctx('leader');
const member = ctx('member');
const unverified = ctx('member', null, false);
const choirHod = ctx('member', 'hod');
const choirMember = ctx('member', 'member');

let passed = 0;
function check(name, fn) { fn(); passed++; process.stdout.write(`PASS: ${name}\n`); }

check('L1 broadcast: only the Bishop publishes; a leader needs approval; members cannot', () => {
  assert.equal(policy.postDecision(bishop, church, 'announcement').status, 'published');
  assert.equal(policy.postDecision(bishop, church, 'announcement').priority, 'high');
  assert.equal(policy.postDecision(bishop, church, 'announcement').pinned, true);
  assert.equal(policy.postDecision(bishop, church, 'announcement').commentsEnabled, false, 'comments off by default');
  assert.equal(policy.postDecision(leader, church, 'announcement').status, 'pending_approval');
  assert.equal(policy.postDecision(member, church, 'announcement'), null);
  assert.equal(policy.postDecision(choirHod, church, 'announcement'), null);
  assert.equal(policy.postDecision(bishop, church, 'post'), null, 'the broadcast space takes announcements and events only');
});

check('L1 broadcast is seen by verified members and leadership, not by unverified accounts', () => {
  assert.equal(policy.canView(member, church), true);
  assert.equal(policy.canView(unverified, church), false);
  assert.equal(policy.canView(ctx('leader', null, false), church), true);
});

check('L2 Leadership Council is private to its members and the Bishop', () => {
  assert.equal(policy.canView(member, leadership), false);
  assert.equal(policy.canView(leader, leadership), false, 'a leader still needs a seat on the council');
  assert.equal(policy.canView(ctx('leader', 'leader'), leadership), true);
  assert.equal(policy.canView(bishop, leadership), true);
  assert.equal(policy.canView(ctx('member', null), leadership), false, 'an HOD with no council seat');
  assert.equal(policy.postDecision(member, leadership, 'post'), null);
  assert.equal(policy.canChat(member, leadership), false);
});

check('L3 HOD Council: HODs seated there, leaders and the Bishop', () => {
  assert.equal(policy.canView(ctx('member', 'hod'), hodCouncil), true);
  assert.equal(policy.canView(leader, hodCouncil), true);
  assert.equal(policy.canView(bishop, hodCouncil), true);
  assert.equal(policy.canView(member, hodCouncil), false);
  assert.equal(policy.postDecision(leader, hodCouncil, 'post').status, 'published');
  assert.equal(policy.canChat(ctx('member', 'hod'), hodCouncil), true);
  assert.equal(policy.canJoin(member, hodCouncil), false, 'councils are by appointment only');
});

check('L4 departments: only the HOD (or Bishop) announces; members chat; outsiders see nothing', () => {
  assert.equal(policy.postDecision(choirHod, choir, 'announcement').status, 'published');
  assert.equal(policy.postDecision(choirHod, choir, 'event').status, 'published');
  assert.equal(policy.postDecision(bishop, choir, 'announcement').status, 'published');
  assert.equal(policy.postDecision(choirMember, choir, 'announcement'), null);
  assert.equal(policy.postDecision(leader, choir, 'announcement'), null, 'leaders do not announce inside departments');
  assert.equal(policy.canChat(choirMember, choir), true);
  assert.equal(policy.canView(member, choir), false);
  assert.equal(policy.canChat(member, choir), false);
});

check('moderation: Bishop everywhere, leaders in Feed and councils, HOD in own department only', () => {
  assert.equal(policy.canModerate(bishop, choir), true);
  assert.equal(policy.canModerate(ctx('leader', 'leader'), leadership), true);
  assert.equal(policy.canModerate(ctx('leader', 'member'), choir), false);
  assert.equal(policy.canModerate(choirHod, choir), true);
  assert.equal(policy.canModerate(choirMember, choir), false);
  assert.equal(policy.canApprove(bishop, church), true);
  assert.equal(policy.canApprove(leader, church), false);
});

check('joining: verified members join departments as plain members; unverified cannot', () => {
  assert.equal(policy.canJoin(member, choir), true);
  assert.equal(policy.canJoin(unverified, choir), false);
  assert.equal(policy.canJoin(choirMember, choir), false, 'already a member');
  assert.equal(policy.canJoin(member, church), false);
});

check('polls and unknown kinds are refused everywhere for now', () => {
  for (const c of [bishop, leader, choirHod]) {
    assert.equal(policy.postDecision(c, church, 'poll'), null);
    assert.equal(policy.postDecision(c, choir, 'poll'), null);
    assert.equal(policy.postDecision(c, choir, '<script>'), null);
  }
});

check('read counts are shown to the author, leadership and the department HOD only', () => {
  const post = { author_id: 'u_author' };
  assert.equal(policy.canSeeReceipts(member, church, post, 'u_author'), true);
  assert.equal(policy.canSeeReceipts(member, church, post, 'u_other'), false);
  assert.equal(policy.canSeeReceipts(leader, church, post, 'u_other'), true);
  assert.equal(policy.canSeeReceipts(choirHod, choir, post, 'u_other'), true);
  assert.equal(policy.canSeeReceipts(choirMember, choir, post, 'u_other'), false);
});

process.stdout.write(`\n${passed} Community space policy checks passed.\n`);
