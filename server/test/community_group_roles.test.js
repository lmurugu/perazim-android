/**
 * Community group roles, moderation, reports, blocks, hidden posts and the group audit log.
 * Rules: docs/community/GROUP_ROLES_AND_PERMISSIONS.md (approved 2026-12-04).
 * Synthetic accounts only. Requires a disposable database whose name ends in _test.
 */

require('./enable_open_registration_for_synthetic_tests');
const { assertDisposableTestDatabase } = require('./test_database_safety');
if (!process.env.DATABASE_URL) {
  throw new Error('Set DATABASE_URL to a disposable test database before running community_group_roles.test.js');
}
assertDisposableTestDatabase(process.env.DATABASE_URL);
const crypto = require('crypto');
process.env.JWT_SECRET = process.env.JWT_SECRET || crypto.randomBytes(32).toString('hex');
process.env.PORT = '3009';

const assert = require('assert');
const http = require('http');
const bcrypt = require('bcryptjs');
const { query, closeDb } = require('../src/db');
const { startServer } = require('../src/index');
const { getCurrentNotice } = require('../src/phase-b/privacyNotice');

const PORT = 3009;
let server;
let notice;
const stamp = Date.now().toString(36);

function request(options, body = null) {
  return new Promise((resolve, reject) => {
    const req = http.request(options, (res) => {
      let data = '';
      res.on('data', (chunk) => { data += chunk; });
      res.on('end', () => {
        let json = null;
        try { json = JSON.parse(data); } catch (e) { json = data; }
        resolve({ status: res.statusCode, body: json });
      });
    });
    req.on('error', reject);
    if (body) {
      req.setHeader('Content-Type', 'application/json');
      req.write(JSON.stringify(body));
    }
    req.end();
  });
}

function api(method, path, token, body = null) {
  const headers = token ? { Authorization: `Bearer ${token}` } : {};
  return request({ hostname: '127.0.0.1', port: PORT, path, method, headers }, body);
}

// Synthetic account. Admin accounts are promoted directly in the test database.
async function account(label, role = 'MEMBER') {
  const phone = `+2547${crypto.randomInt(0, 100000000).toString().padStart(8, '0')}`;
  const pin = String(100000 + crypto.randomInt(900000));
  const registered = await api('POST', '/api/auth/register', null, {
    phone, pin, name: `Synthetic ${label}`, campus_id: 'campus_embu', ...notice,
  });
  assert.strictEqual(registered.status, 201, `register ${label}: ${JSON.stringify(registered.body)}`);
  if (role === 'ADMIN') {
    await query("UPDATE users SET role = 'ADMIN', pin_hash = $1 WHERE phone = $2", [bcrypt.hashSync(pin, 10), phone]);
  }
  const login = await api('POST', '/api/auth/login', null, { phone, pin });
  assert.strictEqual(login.status, 200, `login ${label}`);
  return { token: login.body.token, id: login.body.user.id, name: login.body.user.name, label };
}

async function roster(groupId, token) {
  const res = await api('GET', `/api/community/groups/${groupId}/members`, token);
  assert.strictEqual(res.status, 200, `roster ${groupId}`);
  return res.body.members;
}

async function auditActions(groupId, token) {
  const res = await api('GET', `/api/community/groups/${groupId}/audit`, token);
  assert.strictEqual(res.status, 200, 'audit read');
  return res.body.entries.map((entry) => entry.action);
}

async function runTests() {
  console.log('======================================================');
  console.log('Starting Community Group Roles Test Suite');
  console.log('======================================================\n');

  server = await startServer();
  try {
    notice = await getCurrentNotice().then((n) => ({
      privacy_notice_version: n.version,
      privacy_notice_hash: n.content_hash,
      privacy_notice_acknowledged: true,
      age_confirmed: true,
    }));

    const admin = await account('Admin', 'ADMIN');
    const chair = await account('Chair');
    const vice = await account('Vice');
    const secretary = await account('Secretary');
    const treasurer = await account('Treasurer');
    const member1 = await account('Member One');
    const member2 = await account('Member Two');
    const outsider = await account('Outsider');
    console.log('Synthetic accounts created');

    // --- 1. Seeded and official groups -------------------------------------------------
    const seeded = await api('GET', '/api/community/groups', admin.token);
    assert.strictEqual(seeded.status, 200);
    assert(seeded.body.groups.some((g) => g.id === 'group_fellowship_ladies' && g.group_type === 'FELLOWSHIP'));
    assert(seeded.body.groups.some((g) => g.id === 'group_department_choir' && g.group_type === 'DEPARTMENT'));
    assert(!seeded.body.groups.some((g) => /youth/i.test(g.name)), 'Youth Fellowship must stay out of the pilot');
    console.log('Official fellowships and departments seeded; Youth Fellowship held back');

    const fid = `group_test_fellowship_${stamp}`;
    const did = `group_test_department_${stamp}`;
    assert.strictEqual((await api('POST', '/api/community/groups', admin.token, { id: fid, name: 'Test Fellowship', groupType: 'FELLOWSHIP' })).status, 201);
    assert.strictEqual((await api('POST', '/api/community/groups', admin.token, { id: did, name: 'Test Department', groupType: 'DEPARTMENT' })).status, 201);
    assert.strictEqual((await api('POST', '/api/community/groups', member1.token, { name: 'Not allowed', groupType: 'DEPARTMENT' })).status, 403);
    assert.strictEqual((await api('POST', '/api/community/groups', member1.token, { name: 'Prayer pair' })).status, 201, 'members may still create private groups');
    console.log('Only the church admin creates official groups; private groups unchanged');

    // --- 2. Non-members see nothing of a group, except what Discover allows ----------
    assert.strictEqual((await api('GET', `/api/community/groups/${fid}/members`, outsider.token)).status, 403);
    assert.strictEqual((await api('GET', `/api/community/posts?groupId=${fid}`, outsider.token)).status, 403);
    assert(!(await api('GET', '/api/community/groups', outsider.token)).body.groups.some((g) => g.id === fid));
    const discover = (await api('GET', '/api/community/discover', outsider.token)).body.groups;
    const shown = discover.find((g) => g.id === fid);
    assert(shown, 'Discover lists official groups');
    assert.deepStrictEqual(Object.keys(shown).sort(), ['description', 'group_type', 'id', 'name']);
    console.log('Non-members: no roster, no posts, no group list; Discover shows name, description and type only');

    // --- 3. Offices and membership ---------------------------------------------------
    // The church admin may give only the first chair. Once a chair exists, the admin cannot assign offices.
    assert.strictEqual((await api('POST', `/api/community/groups/${fid}/members`, admin.token, { userId: vice.id, role: 'VICE_CHAIR' })).status, 403);
    assert.strictEqual((await api('POST', `/api/community/groups/${fid}/members`, admin.token, { userId: chair.id, role: 'CHAIR' })).status, 200);
    assert.strictEqual((await api('POST', `/api/community/groups/${fid}/members`, admin.token, { userId: vice.id, role: 'VICE_CHAIR' })).status, 403);

    for (const [who, role] of [[vice, 'VICE_CHAIR'], [secretary, 'SECRETARY'], [treasurer, 'TREASURER'], [member1, 'MEMBER'], [member2, 'MEMBER']]) {
      assert.strictEqual((await api('POST', `/api/community/groups/${fid}/members`, chair.token, { userId: who.id, role })).status, 200, `chair adds ${who.label}`);
    }
    // Only the chair adds or removes members.
    for (const actor of [vice, secretary, treasurer, member1]) {
      assert.strictEqual((await api('POST', `/api/community/groups/${fid}/members`, actor.token, { userId: outsider.id })).status, 403, `${actor.label} cannot add`);
    }
    // Offices that do not exist in a fellowship, or a second private leader, are refused.
    assert.strictEqual((await api('POST', `/api/community/groups/${fid}/members`, chair.token, { userId: outsider.id, role: 'LEADER' })).status, 400);
    assert.strictEqual((await api('POST', `/api/community/groups/${did}/members`, admin.token, { userId: member1.id, role: 'LEADER' })).status, 200, 'first department leader');
    // Re-adding an existing member keeps their office (fixes the old demotion).
    assert.strictEqual((await api('POST', `/api/community/groups/${fid}/members`, chair.token, { userId: secretary.id })).status, 200);
    assert.strictEqual((await roster(fid, member1.token)).find((m) => m.user_id === secretary.id).role, 'SECRETARY');
    assert.strictEqual((await api('POST', `/api/community/groups/${fid}/members`, chair.token, { userId: secretary.id, role: 'TREASURER' })).status, 409);
    console.log('Offices: church admin gives only the first chair; only the chair adds members; re-adding keeps the office');

    // --- 4. Posting and commenting rules ----------------------------------------------
    const m1Post = `post_${stamp}_m1`;
    const m2Post = `post_${stamp}_m2`;
    assert.strictEqual((await api('POST', '/api/community/posts', member1.token, { id: m1Post, title: 'Prayer', content: 'Please pray', groupId: fid })).status, 201);
    assert.strictEqual((await api('POST', '/api/community/posts', member2.token, { id: m2Post, title: 'Welcome', content: 'Hello all', groupId: fid })).status, 201);
    const m2Comment = `comm_${stamp}_m2`;
    const m1Comment = `comm_${stamp}_m1`;
    assert.strictEqual((await api('POST', `/api/community/posts/${m1Post}/comments`, member2.token, { id: m2Comment, content: 'Amen' })).status, 201);
    assert.strictEqual((await api('POST', `/api/community/posts/${m1Post}/comments`, member1.token, { id: m1Comment, content: 'Thank you' })).status, 201);

    // Vice chair cannot set the rules (D2); the secretary cannot edit the group (D3).
    assert.strictEqual((await api('PUT', `/api/community/groups/${fid}/settings`, vice.token, { postPolicy: 'ADMINS' })).status, 403);
    assert.strictEqual((await api('PUT', `/api/community/groups/${fid}/settings`, secretary.token, { description: 'Minutes' })).status, 403);
    assert.strictEqual((await api('PUT', `/api/community/groups/${fid}/settings`, chair.token, { postPolicy: 'ADMINS', commentPolicy: 'ADMINS' })).status, 200);

    // Admins-only: members cannot post or comment, the server refuses even if the app is bypassed.
    const blockedPost = await api('POST', '/api/community/posts', member1.token, { id: `post_${stamp}_blocked`, title: 'Hi', content: 'Hello', groupId: fid });
    assert.strictEqual(blockedPost.status, 403);
    assert.strictEqual((await api('POST', `/api/community/posts/${m1Post}/comments`, member2.token, { content: 'Me too' })).status, 403);
    assert.strictEqual((await api('POST', '/api/community/posts', secretary.token, { id: `post_${stamp}_sec`, title: 'Notice', content: 'Sunday meeting', groupId: fid })).status, 201);
    assert.strictEqual((await api('POST', `/api/community/posts/${m1Post}/comments`, chair.token, { content: 'Noted' })).status, 201);
    console.log('Posting and commenting limited to admins; the server refuses members');
    // Open the group back up to members for the later steps.
    assert.strictEqual((await api('PUT', `/api/community/groups/${fid}/settings`, chair.token, { postPolicy: 'MEMBERS', commentPolicy: 'MEMBERS' })).status, 200);

    // --- 5. Moderation (D1) and the audit log ----------------------------------------
    assert.strictEqual((await api('DELETE', `/api/community/posts/${m1Post}`, treasurer.token)).status, 403, 'treasurer cannot delete');
    assert.strictEqual((await api('DELETE', `/api/community/posts/${m1Post}`, member2.token)).status, 403, 'member cannot delete others');
    assert.strictEqual((await api('DELETE', `/api/community/posts/${m1Post}/comments/${m2Comment}`, member1.token)).status, 403, 'member cannot delete others comment');
    assert.strictEqual((await api('DELETE', `/api/community/posts/${m1Post}/comments/${m1Comment}`, member1.token)).status, 200, 'author deletes own comment');
    assert.strictEqual((await api('DELETE', `/api/community/posts/${m1Post}/comments/${m2Comment}`, vice.token)).status, 200, 'vice chair moderates');
    assert.strictEqual((await api('DELETE', `/api/community/posts/${m2Post}`, secretary.token)).status, 200, 'secretary moderates');
    const actions = await auditActions(fid, secretary.token);
    assert(actions.includes('POST_DELETED') && actions.includes('COMMENT_DELETED') && actions.includes('SETTINGS_CHANGED'));
    assert.strictEqual((await api('GET', `/api/community/groups/${fid}/audit`, member1.token)).status, 403);
    assert.strictEqual((await api('GET', `/api/community/groups/${fid}/audit`, treasurer.token)).status, 403);
    console.log('Moderation: vice chair and secretary moderate, treasurer and members do not; audit log readable by moderators');

    // --- 6. Reports (go to moderators and the admin) ---------------------------------
    const m1Post2 = `post_${stamp}_m1b`;
    assert.strictEqual((await api('POST', '/api/community/posts', member1.token, { id: m1Post2, title: 'Question', content: 'Report this', groupId: fid })).status, 201);
    assert.strictEqual((await api('POST', `/api/community/posts`, outsider.token, { title: 'Nope', content: 'x', groupId: fid })).status, 403);
    assert.strictEqual((await api('POST', '/api/community/reports', outsider.token, { targetType: 'POST', targetId: m1Post2, reason: 'spam' })).status, 404);
    const report = await api('POST', '/api/community/reports', member2.token, { targetType: 'POST', targetId: m1Post2, reason: 'Off topic for the group' });
    assert.strictEqual(report.status, 201);
    assert.strictEqual((await api('POST', '/api/community/reports', member2.token, { targetType: 'POST', targetId: m1Post2, reason: 'Off topic for the group' })).body.duplicate, true);
    const secReports = await api('GET', '/api/community/reports', secretary.token);
    assert(secReports.body.reports.some((r) => r.target_id === m1Post2 && r.reporter_id === member2.id));
    const trReports = await api('GET', '/api/community/reports', treasurer.token);
    assert(!trReports.body.reports.some((r) => r.target_id === m1Post2));
    const reportId = secReports.body.reports.find((r) => r.target_id === m1Post2).id;
    assert.strictEqual((await api('POST', `/api/community/reports/${reportId}/resolve`, treasurer.token, { action: 'REMOVE_CONTENT' })).status, 403);
    assert.strictEqual((await api('POST', `/api/community/reports/${reportId}/resolve`, secretary.token, { action: 'REMOVE_CONTENT' })).status, 200);
    assert.strictEqual((await api('GET', `/api/community/posts?groupId=${fid}`, member2.token)).body.posts.some((p) => p.id === m1Post2), false, 'removed post is gone');
    console.log('Reports: sent once, seen by moderators only, removal recorded');

    // --- 7. Blocks and hidden posts (first release) -----------------------------------
    const m2Post2 = `post_${stamp}_m2b`;
    assert.strictEqual((await api('POST', '/api/community/posts', member2.token, { id: m2Post2, title: 'Testimony', content: 'Praise God', groupId: fid })).status, 201);
    assert.strictEqual((await api('POST', '/api/community/blocks', member1.token, { userId: member2.id })).status, 201);
    assert.strictEqual((await api('GET', `/api/community/posts?groupId=${fid}`, member1.token)).body.posts.some((p) => p.id === m2Post2), false, 'blocked author hidden from blocker');
    assert.strictEqual((await api('GET', `/api/community/posts?groupId=${fid}`, member2.token)).body.posts.some((p) => p.id === m2Post2), true, 'blocker not hidden from author');
    assert.strictEqual((await api('POST', `/api/community/posts/${m2Post2}/comments`, member1.token, { content: 'Hi' })).status, 404);
    assert.strictEqual((await api('POST', '/api/community/messages', member1.token, { id: `msg_${stamp}_blk`, receiverId: member2.id, content: 'Hello' })).status, 403);
    assert.strictEqual((await api('DELETE', `/api/community/blocks/${member2.id}`, member1.token)).status, 200);
    assert.strictEqual((await api('GET', `/api/community/posts?groupId=${fid}`, member1.token)).body.posts.some((p) => p.id === m2Post2), true, 'unblocking restores the post');

    assert.strictEqual((await api('POST', `/api/community/posts/${m2Post2}/hide`, member1.token, {})).status, 201);
    assert.strictEqual((await api('GET', `/api/community/posts?groupId=${fid}`, member1.token)).body.posts.some((p) => p.id === m2Post2), false, 'hidden for the member');
    assert.strictEqual((await api('GET', `/api/community/posts?groupId=${fid}`, member2.token)).body.posts.some((p) => p.id === m2Post2), true, 'hidden only for the member');
    assert.strictEqual((await api('DELETE', `/api/community/posts/${m2Post2}/hide`, member1.token)).status, 200);
    console.log('Blocks refuse direct messages and hide content from the blocker only; hidden posts are private');

    // --- 8. Handover and removal -----------------------------------------------------
    assert.strictEqual((await api('PUT', `/api/community/groups/${fid}/members/${chair.id}/role`, chair.token, { role: 'MEMBER' })).status, 409, 'chair cannot demote self into an empty office');
    assert.strictEqual((await api('DELETE', `/api/community/groups/${fid}/members/${chair.id}`, chair.token)).status, 409, 'last chair cannot leave');
    assert.strictEqual((await api('DELETE', `/api/community/groups/${fid}/members/${chair.id}`, admin.token)).status, 409, 'admin cannot leave the last chair without a successor');
    assert.strictEqual((await api('PUT', `/api/community/groups/${fid}/members/${vice.id}/role`, chair.token, { role: 'CHAIR' })).status, 200, 'hand over the chair');
    const afterHandover = await roster(fid, vice.token);
    assert.strictEqual(afterHandover.find((m) => m.user_id === vice.id).role, 'CHAIR');
    assert.strictEqual(afterHandover.find((m) => m.user_id === chair.id).role, 'MEMBER', 'previous chair becomes a member');
    assert.strictEqual((await api('POST', `/api/community/groups/${fid}/members`, chair.token, { userId: outsider.id })).status, 403, 'former chair can no longer add');
    assert.strictEqual((await api('DELETE', `/api/community/groups/${fid}/members/${chair.id}`, chair.token)).status, 200, 'former chair may leave');

    assert.strictEqual((await api('POST', `/api/community/groups/${fid}/members`, admin.token, { userId: outsider.id })).status, 200, 'admin recovery add, recorded');
    assert(await auditActions(fid, vice.token).then((a) => a.includes('OFFICE_ASSIGNED') && a.includes('MEMBER_ADDED')));
    assert.strictEqual((await api('DELETE', `/api/community/groups/${fid}/members/${member2.id}`, member1.token)).status, 403, 'member cannot remove another');
    assert.strictEqual((await api('DELETE', `/api/community/groups/${fid}/members/${member2.id}`, vice.token)).status, 200, 'chair removes a member');
    assert.strictEqual((await api('GET', `/api/community/groups/${fid}/members`, member2.token)).status, 403, 'removed member loses the roster');
    console.log('Handover: office moves to the new chair, the last chair is protected, removal takes effect at once');

    // --- 9. Department leader and private groups -----------------------------------
    // member1 is this department's leader (step 3). The secretary here is a plain member.
    assert.strictEqual((await api('POST', `/api/community/groups/${did}/members`, admin.token, { userId: secretary.id })).status, 200);
    assert.strictEqual((await api('PUT', `/api/community/groups/${did}/settings`, secretary.token, { postPolicy: 'ADMINS' })).status, 403, 'member cannot set rules');
    assert.strictEqual((await api('PUT', `/api/community/groups/${did}/settings`, member1.token, { postPolicy: 'ADMINS' })).status, 200, 'leader sets rules');
    assert.strictEqual((await api('DELETE', `/api/community/groups/${did}/members/${member1.id}`, member1.token)).status, 409, 'department leader must hand over first');
    console.log('Department leader sets rules; members cannot');

    console.log('\n======================================================');
    console.log('ALL COMMUNITY GROUP ROLE CHECKS PASSED');
    console.log('======================================================\n');
  } finally {
    if (server) await new Promise((resolve) => server.close(resolve));
    await closeDb();
  }
}

runTests().catch((err) => {
  console.error('Community group roles test failure:', err);
  process.exit(1);
});
