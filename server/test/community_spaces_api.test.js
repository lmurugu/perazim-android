'use strict';

// Community tab API: roles are enforced on the server, whatever the app sends.
// Runs against a disposable PostgreSQL database (name ending in _test) with synthetic accounts only.
const { assertDisposableTestDatabase } = require('./test_database_safety');
if (!process.env.DATABASE_URL) throw new Error('Set DATABASE_URL to a disposable test database before running community_spaces_api.test.js');
assertDisposableTestDatabase(process.env.DATABASE_URL);
const crypto = require('crypto');
process.env.JWT_SECRET = process.env.JWT_SECRET || crypto.randomBytes(32).toString('hex');
process.env.PORT = '3011';

const assert = require('node:assert/strict');
const http = require('http');
const { query, closeDb } = require('../src/db');
const { startServer } = require('../src/index');
const { getCurrentNotice } = require('../src/phase-b/privacyNotice');

function call(method, path, token, body) {
  return new Promise((resolve, reject) => {
    const req = http.request({ hostname: '127.0.0.1', port: 3011, path, method, headers: token ? { Authorization: `Bearer ${token}` } : {} }, res => {
      let data = '';
      res.on('data', chunk => { data += chunk; });
      res.on('end', () => { let json = null; try { json = JSON.parse(data); } catch (_) { json = data; } resolve({ status: res.statusCode, body: json }); });
    });
    req.on('error', reject);
    if (body !== undefined) { req.setHeader('Content-Type', 'application/json'); req.write(JSON.stringify(body)); }
    req.end();
  });
}

let notice;
const pin = String(100000 + crypto.randomInt(900000));
async function account(name) {
  const phone = `+2547${crypto.randomInt(0, 100000000).toString().padStart(8, '0')}`;
  const res = await call('POST', '/api/auth/register', null, { phone, pin, name, campus_id: 'campus_embu', role: 'ADMIN', ...notice });
  assert.equal(res.status, 201, 'synthetic registration: ' + JSON.stringify(res.body));
  assert.equal(res.body.user.role, 'MEMBER', 'the role a client sends at registration is ignored');
  return { token: res.body.token, id: res.body.user.id };
}
// The church office's actions, done directly on the test database.
let importId = null;
async function verify(user) {
  const now = Date.now();
  if (!importId) {
    importId = crypto.randomUUID();
    await query(`INSERT INTO membership_imports (id, source, checksum, actor_id, created_at) VALUES ($1, 'synthetic-test', 'synthetic', $2, $3)`, [importId, user.id, now]);
  }
  const recordId = crypto.randomUUID();
  await query(`INSERT INTO membership_records (id, import_id, reference, full_name, phone, record_status, revision, created_at, updated_at)
    VALUES ($1, $2, $3, 'Synthetic Record', $4, 'ACTIVE', 1, $5, $5)`, [recordId, importId, 'SYN-' + recordId.slice(0, 8), 'synthetic-' + recordId.slice(0, 8), now]);
  await query(`INSERT INTO membership_verifications (user_id, membership_record_id, status, revision, updated_at) VALUES ($1, $2, 'VERIFIED_MEMBER', 1, $3)
    ON CONFLICT (user_id) DO UPDATE SET status = 'VERIFIED_MEMBER', membership_record_id = EXCLUDED.membership_record_id`, [user.id, recordId, now]);
}
async function seat(user, spaceId, role) {
  await query(`INSERT INTO space_memberships (space_id, user_id, role, joined_at) VALUES ($1, $2, $3, $4)
    ON CONFLICT (space_id, user_id) DO UPDATE SET role = EXCLUDED.role`, [spaceId, user.id, role, Date.now()]);
}

let passed = 0;
function ok(name) { passed++; process.stdout.write(`PASS: ${name}\n`); }

async function run() {
  const server = await startServer();
  try {
    notice = await getCurrentNotice().then(n => ({ privacy_notice_version: n.version, privacy_notice_hash: n.content_hash, privacy_notice_acknowledged: true, age_confirmed: true }));
    const bishop = await account('Synthetic Bishop');
    const leader = await account('Synthetic Leader');
    const hod = await account('Synthetic Choir HOD');
    const member = await account('Synthetic Member');
    const outsider = await account('Synthetic Youth Member');
    const newcomer = await account('Synthetic Newcomer');
    for (const u of [bishop, leader, hod, member, outsider]) await verify(u);
    await seat(bishop, 'space_announcements', 'bishop');
    await seat(leader, 'space_announcements', 'leader');
    await seat(leader, 'space_leadership_council', 'leader');
    await seat(hod, 'dept_choir', 'hod');
    await seat(hod, 'space_hod_council', 'hod');
    await seat(outsider, 'dept_youth', 'member');

    // Spaces list is grouped and only shows what each member may see.
    const unauth = await call('GET', '/api/community/spaces');
    assert.equal(unauth.status, 401); ok('the Spaces list needs sign-in');
    const memberList = await call('GET', '/api/community/spaces', member.token);
    assert.equal(memberList.status, 200);
    assert.deepEqual(memberList.body.sections.church.map(s => s.id), ['space_announcements']);
    assert.deepEqual(memberList.body.sections.leadership, [], 'members do not see council names');
    assert.ok(memberList.body.sections.discover.some(s => s.id === 'dept_choir'), 'departments are listed under Discover');
    ok('a member sees Announcements and Discover, not the councils');
    const newcomerList = await call('GET', '/api/community/spaces', newcomer.token);
    assert.deepEqual(newcomerList.body.sections.church, [], 'unverified accounts do not see member broadcasts');
    assert.deepEqual(newcomerList.body.sections.discover, []);
    ok('an unverified account sees public content only');
    const leaderList = await call('GET', '/api/community/spaces', leader.token);
    assert.deepEqual(leaderList.body.sections.leadership.map(s => s.id).sort(), ['space_hod_council', 'space_leadership_council']);
    ok('a leader sees both councils');

    // L1 broadcast.
    const memberBroadcast = await call('POST', '/api/community/spaces/space_announcements/posts', member.token, { kind: 'announcement', title: 'x', body: 'Not allowed' });
    assert.equal(memberBroadcast.status, 403); ok('a member cannot broadcast to the church');
    const forged = await call('POST', '/api/community/spaces/space_announcements/posts', member.token, { kind: 'announcement', body: 'Forged', role: 'bishop', churchRole: 'bishop', status: 'published' });
    assert.equal(forged.status, 403); ok('a role claimed by the app is ignored');
    const leaderBroadcast = await call('POST', '/api/community/spaces/space_announcements/posts', leader.token, { kind: 'announcement', title: 'Youth Sunday', body: 'Youth lead worship next Sunday.' });
    assert.equal(leaderBroadcast.status, 201);
    assert.equal(leaderBroadcast.body.post.status, 'pending_approval'); ok("a leader's broadcast waits for the Bishop");
    const hiddenPending = await call('GET', '/api/community/spaces/space_announcements/posts', member.token);
    assert.ok(!hiddenPending.body.posts.some(p => p.id === leaderBroadcast.body.post.id), 'members do not see pending broadcasts');
    const leaderApproves = await call('POST', `/api/community/spaces/posts/${leaderBroadcast.body.post.id}/approve`, leader.token, { approve: true });
    assert.equal(leaderApproves.status, 403, 'a leader cannot approve their own broadcast');
    const bishopApproves = await call('POST', `/api/community/spaces/posts/${leaderBroadcast.body.post.id}/approve`, bishop.token, { approve: true });
    assert.equal(bishopApproves.status, 200); assert.equal(bishopApproves.body.status, 'published');
    ok('only the Bishop approves, and approval publishes it');

    const bishopPost = await call('POST', '/api/community/spaces/space_announcements/posts', bishop.token, { kind: 'announcement', title: 'Fasting week', body: 'We fast and pray from Monday.' });
    assert.equal(bishopPost.status, 201); assert.equal(bishopPost.body.post.status, 'published');
    assert.equal(bishopPost.body.post.priority, 'high'); assert.equal(bishopPost.body.post.pinned, true);
    ok('a Bishop broadcast is published at once, pinned, high priority');
    const pinned = await call('GET', '/api/community/spaces/broadcast/pinned', member.token);
    assert.equal(pinned.body.post.id, bishopPost.body.post.id);
    assert.equal(pinned.body.post.read_stats, undefined, 'members do not see read counts');
    assert.equal(pinned.body.post.author_id, undefined, 'account ids are not sent');
    ok('the pinned Bishop card reaches members');
    const pinnedNewcomer = await call('GET', '/api/community/spaces/broadcast/pinned', newcomer.token);
    assert.equal(pinnedNewcomer.body.post, null); ok('the pinned card is not shown to unverified accounts');

    await call('POST', `/api/community/spaces/posts/${bishopPost.body.post.id}/receipt`, member.token, { seen: true, confirmRead: true });
    await call('POST', `/api/community/spaces/posts/${bishopPost.body.post.id}/receipt`, member.token, { confirmRead: false });
    const stats = await call('GET', `/api/community/spaces/posts/${bishopPost.body.post.id}/receipts`, bishop.token);
    assert.equal(stats.status, 200); assert.equal(stats.body.readBy, 1, 'a later call does not undo a read confirmation');
    assert.ok(stats.body.audience >= 5);
    const memberStats = await call('GET', `/api/community/spaces/posts/${bishopPost.body.post.id}/receipts`, member.token);
    assert.equal(memberStats.status, 403);
    ok('"Read by X of Y" counts confirmations and is shown to leaders only');

    // L2 / L3 councils.
    const peek = await call('GET', '/api/community/spaces/space_leadership_council/messages', member.token);
    assert.equal(peek.status, 404, 'a member cannot even confirm the council exists');
    const hodPeek = await call('GET', '/api/community/spaces/space_leadership_council/posts', hod.token);
    assert.equal(hodPeek.status, 404);
    const join = await call('POST', '/api/community/spaces/space_leadership_council/join', member.token);
    assert.equal(join.status, 404);
    ok('the Leadership Council is closed to members and HODs, and cannot be joined');
    const hodChat = await call('POST', '/api/community/spaces/space_hod_council/messages', hod.token, { body: 'Budget forms due Friday.' });
    assert.equal(hodChat.status, 201);
    const leaderReads = await call('GET', '/api/community/spaces/space_hod_council/messages', leader.token);
    assert.equal(leaderReads.status, 200); assert.equal(leaderReads.body.messages.length, 1);
    assert.equal(leaderReads.body.messages[0].mine, false);
    const memberHod = await call('POST', '/api/community/spaces/space_hod_council/messages', member.token, { body: 'Let me in' });
    assert.equal(memberHod.status, 404);
    ok('HOD Council chat works for HODs and leaders only');

    // L4 departments.
    const hodAnnounce = await call('POST', '/api/community/spaces/dept_choir/posts', hod.token, { kind: 'announcement', title: 'Rehearsal', body: 'Saturday 2pm.' });
    assert.equal(hodAnnounce.status, 201);
    const hodOtherDept = await call('POST', '/api/community/spaces/dept_youth/posts', hod.token, { kind: 'announcement', body: 'Not my department' });
    assert.equal(hodOtherDept.status, 404);
    ok('an HOD announces in their own department only');
    const notYet = await call('GET', '/api/community/spaces/dept_choir/posts', member.token);
    assert.equal(notYet.status, 404, 'department content needs membership');
    const joined = await call('POST', '/api/community/spaces/dept_choir/join', member.token, { role: 'hod' });
    assert.equal(joined.status, 201); assert.equal(joined.body.role, 'member', 'joining always gives the plain member role');
    const newcomerJoin = await call('POST', '/api/community/spaces/dept_choir/join', newcomer.token);
    assert.equal(newcomerJoin.status, 403);
    ok('verified members join a department as members; unverified accounts cannot');
    const memberAnnounce = await call('POST', '/api/community/spaces/dept_choir/posts', member.token, { kind: 'announcement', body: 'I am the HOD now' });
    assert.equal(memberAnnounce.status, 403);
    const memberChat = await call('POST', '/api/community/spaces/dept_choir/messages', member.token, { id: 'sm_synthetic_1', body: 'I will bring the keyboard.' });
    assert.equal(memberChat.status, 201);
    const replay = await call('POST', '/api/community/spaces/dept_choir/messages', member.token, { id: 'sm_synthetic_1', body: 'I will bring the keyboard.' });
    assert.equal(replay.status, 200); assert.equal(replay.body.replayed, true);
    const hijack = await call('POST', '/api/community/spaces/dept_choir/messages', hod.token, { id: 'sm_synthetic_1', body: 'Overwrite' });
    assert.equal(hijack.status, 409);
    ok('department members chat; a resent message is stored once and cannot be taken over');
    const choirPosts = await call('GET', '/api/community/spaces/dept_choir/posts?kind=announcement', member.token);
    assert.equal(choirPosts.body.posts.length, 1);
    const outsiderMsgs = await call('GET', '/api/community/spaces/dept_choir/messages', outsider.token);
    assert.equal(outsiderMsgs.status, 404);
    const members = await call('GET', '/api/community/spaces/dept_choir/members', member.token);
    assert.equal(members.status, 200);
    assert.ok(members.body.members.every(m => Object.keys(m).sort().join() === 'name,role'), 'only names and roles are returned');
    ok('another department cannot read the choir; the member list has no phone numbers');

    const removeByMember = await call('DELETE', `/api/community/spaces/posts/${hodAnnounce.body.post.id}`, member.token);
    assert.equal(removeByMember.status, 403);
    const removeHodMsgByMember = await call('DELETE', `/api/community/spaces/messages/${hodChat.body.message.id}`, member.token);
    assert.equal(removeHodMsgByMember.status, 404);
    const hodModerates = await call('DELETE', '/api/community/spaces/messages/sm_synthetic_1', hod.token);
    assert.equal(hodModerates.status, 200);
    ok('members cannot remove others\' posts; the HOD moderates their department');

    // Composer only offers what each role may post.
    const memberComposer = await call('GET', '/api/community/spaces/composer', member.token);
    assert.deepEqual(memberComposer.body.targets, [], 'a plain member has no space to announce in');
    const leaderComposer = await call('GET', '/api/community/spaces/composer', leader.token);
    const leaderTargets = Object.fromEntries(leaderComposer.body.targets.map(t => [t.id, t]));
    assert.equal(leaderTargets.space_announcements.needsApproval, true);
    assert.ok(leaderTargets.space_hod_council);
    assert.ok(!leaderTargets.dept_choir);
    const bishopComposer = await call('GET', '/api/community/spaces/composer', bishop.token);
    assert.ok(bishopComposer.body.targets.length >= 10, 'the Bishop may post anywhere');
    ok('the composer lists only the spaces each role may post to');

    // Unread badges and leaving.
    const before = await call('GET', '/api/community/spaces', hod.token);
    const choirEntry = before.body.sections.myDepartments.find(s => s.id === 'dept_choir');
    assert.equal(choirEntry.role, 'hod');
    await call('POST', '/api/community/spaces/dept_choir/read', hod.token);
    const after = await call('GET', '/api/community/spaces', hod.token);
    assert.equal(after.body.sections.myDepartments.find(s => s.id === 'dept_choir').unread, 0);
    const hodLeaves = await call('POST', '/api/community/spaces/dept_choir/leave', hod.token);
    assert.equal(hodLeaves.status, 403, 'appointed roles are changed by the church office');
    const memberLeaves = await call('POST', '/api/community/spaces/dept_choir/leave', member.token);
    assert.equal(memberLeaves.status, 200);
    ok('unread badges clear, and members can leave a department');

    const badId = await call('GET', "/api/community/spaces/x'%20OR%201=1--/posts", member.token);
    assert.equal(badId.status, 404); ok('malformed ids are refused');
  } finally {
    await new Promise(resolve => server.close(resolve));
    await closeDb();
  }
  process.stdout.write(`\n${passed} Community spaces API checks passed.\n`);
}

run().catch(async error => {
  console.error('FAIL: community spaces API test:', error && error.message);
  try { await closeDb(); } catch (_) {}
  process.exit(1);
});
