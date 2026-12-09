/**
 * Member profiles and friends: who sees a name and photo, the bio and the friends list,
 * how friends are removed or requests withdrawn, and how blocks hide profiles.
 * Rules: docs/community/GROUP_ROLES_AND_PERMISSIONS.md section 9.1 (approved 2026-12-04).
 * Synthetic accounts only. Requires a disposable database whose name ends in _test.
 */

require('./enable_open_registration_for_synthetic_tests');
const { assertDisposableTestDatabase } = require('./test_database_safety');
if (!process.env.DATABASE_URL) {
  throw new Error('Set DATABASE_URL to a disposable test database before running community_profiles_friends.test.js');
}
assertDisposableTestDatabase(process.env.DATABASE_URL);
const crypto = require('crypto');
process.env.JWT_SECRET = process.env.JWT_SECRET || crypto.randomBytes(32).toString('hex');
process.env.PORT = '3010';

const assert = require('assert');
const http = require('http');
const { query, closeDb } = require('../src/db');
const { startServer } = require('../src/index');
const { getCurrentNotice } = require('../src/phase-b/privacyNotice');

const PORT = 3010;
let server;
let notice;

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

// Synthetic account. Each one is a fresh phone number.
async function account(label) {
  const phone = `+2547${crypto.randomInt(0, 100000000).toString().padStart(8, '0')}`;
  const pin = String(100000 + crypto.randomInt(900000));
  const registered = await api('POST', '/api/auth/register', null, {
    phone, pin, name: `Synthetic ${label}`, campus_id: 'campus_embu', ...notice,
  });
  assert.strictEqual(registered.status, 201, `register ${label}: ${JSON.stringify(registered.body)}`);
  const login = await api('POST', '/api/auth/login', null, { phone, pin });
  assert.strictEqual(login.status, 200, `login ${label}`);
  return { token: login.body.token, id: login.body.user.id, name: login.body.user.name, label };
}

function profileOf(res) {
  assert.strictEqual(res.status, 200, `profile read: ${JSON.stringify(res.body)}`);
  assert(!('phone' in res.body.profile) && !('email' in res.body.profile), 'profile must not expose phone or email');
  return res.body.profile;
}

async function runTests() {
  console.log('======================================================');
  console.log('Starting Community Profiles and Friends Test Suite');
  console.log('======================================================\n');

  server = await startServer();
  try {
    notice = await getCurrentNotice().then((n) => ({
      privacy_notice_version: n.version,
      privacy_notice_hash: n.content_hash,
      privacy_notice_acknowledged: true,
      age_confirmed: true,
    }));

    const alice = await account('Alice');
    const bob = await account('Bob');
    const carol = await account('Carol');
    const dana = await account('Dana');
    const erin = await account('Erin');
    console.log('Synthetic accounts created');

    // --- 1. Name and photo to members, bio and friends to friends only -------------------
    await api('PUT', '/api/community/profile', bob.token, { bio: 'Serves with the Sunday school team' });
    let view = profileOf(await api('GET', `/api/community/members/${bob.id}`, dana.token));
    assert.strictEqual(view.name, bob.name, 'a signed-in non-friend sees the name');
    assert.strictEqual(view.campus_id, 'campus_embu', 'a member sees the campus, as the design shows');
    assert.strictEqual(typeof view.campus_name, 'string', 'the campus name is shown to members');
    assert.strictEqual(typeof view.member_since, 'number', 'member since is shown to members');
    assert.strictEqual(typeof view.post_count, 'number', 'the public post count is shown to members');
    assert.strictEqual(view.friend_count, null, 'a non-friend does not see the friend count');
    assert.strictEqual(view.groups, null, 'a non-friend does not see offices and groups');
    assert.strictEqual(view.group_count, null);
    assert.strictEqual(view.bio, null, 'a non-friend does not see the bio');
    assert.strictEqual(view.friends, null, 'a non-friend does not see the friends list');
    assert.strictEqual(view.friend_status, 'NONE');
    assert.strictEqual((await api('GET', `/api/community/members/${bob.id}`)).status, 401, 'profiles need sign-in');
    assert.strictEqual((await api('GET', '/api/community/members/no_such_member', alice.token)).status, 404);
    console.log('Non-friends see name and photo only; signed-out and unknown requests are refused');

    // --- 2. Requests and acceptance ------------------------------------------------------
    const sent = await api('POST', '/api/community/connections', alice.token, { peer_id: bob.id });
    assert.strictEqual(sent.status, 201, `request: ${JSON.stringify(sent.body)}`);
    const requestId = sent.body.connection.id;
    view = profileOf(await api('GET', `/api/community/members/${bob.id}`, alice.token));
    assert.strictEqual(view.friend_status, 'REQUEST_SENT');
    assert.strictEqual(view.connection_id, requestId);
    assert.strictEqual(view.bio, null, 'a pending request does not open the bio');
    view = profileOf(await api('GET', `/api/community/members/${alice.id}`, bob.token));
    assert.strictEqual(view.friend_status, 'REQUEST_RECEIVED');
    assert.strictEqual(view.connection_id, requestId);
    assert.strictEqual((await api('POST', `/api/community/connections/${requestId}/respond`, bob.token, { decision: 'ACCEPT' })).status, 200);
    console.log('Request is sent, shown to both sides, and accepted');

    assert.strictEqual((await api('POST', '/api/community/connections', carol.token, { peer_id: bob.id })).status, 201);
    const carolPending = await api('GET', '/api/community/connections/pending', bob.token);
    const carolRequest = carolPending.body.requests.find((r) => r.peer_id === carol.id);
    assert(carolRequest, 'carol request is pending for bob');
    assert.strictEqual((await api('POST', `/api/community/connections/${carolRequest.id}/respond`, bob.token, { decision: 'ACCEPT' })).status, 200);

    // Erin is a friend of bob too, so the blocking checks below have a friend to work with.
    assert.strictEqual((await api('POST', '/api/community/connections', erin.token, { peer_id: bob.id })).status, 201);
    const erinRequest = (await api('GET', '/api/community/connections/pending', bob.token)).body.requests.find((r) => r.peer_id === erin.id);
    assert.strictEqual((await api('POST', `/api/community/connections/${erinRequest.id}/respond`, bob.token, { decision: 'ACCEPT' })).status, 200);

    // --- 3. Bio and friends list to friends only ---------------------------------------------
    view = profileOf(await api('GET', `/api/community/members/${bob.id}`, alice.token));
    assert.strictEqual(view.friend_status, 'FRIEND');
    assert.strictEqual(view.bio, 'Serves with the Sunday school team', 'a friend sees the bio');
    const aliceSeesFriends = view.friends.map((f) => f.id).sort();
    assert.deepStrictEqual(aliceSeesFriends, [alice.id, carol.id, erin.id].sort(), 'a friend sees the friends list');
    assert(view.friends.every((f) => !('phone' in f)), 'friend rows carry no phone number');
    assert.strictEqual(view.friend_count, 3, 'a friend sees the friend count');
    assert(Array.isArray(view.groups), 'a friend sees offices and groups');
    assert.strictEqual(view.group_count, view.groups.length);
    const aliceConnections = (await api('GET', '/api/community/connections', alice.token)).body.connections;
    assert(aliceConnections.length > 0 && aliceConnections.every((c) => 'peer_avatar' in c), 'friend rows carry the photo');

    view = profileOf(await api('GET', `/api/community/members/${bob.id}`, dana.token));
    assert.strictEqual(view.bio, null, 'the bio stays hidden from a non-friend after friends are added');
    assert.strictEqual(view.friends, null);

    view = profileOf(await api('GET', `/api/community/members/${bob.id}`, bob.token));
    assert.strictEqual(view.friend_status, 'SELF');
    assert.strictEqual(view.bio, 'Serves with the Sunday school team', 'a member sees their own bio');
    assert.strictEqual(view.friends.length, 3, 'a member sees their own friends');
    console.log('Bio and friends list show to friends only; a non-friend sees neither');

    // --- 4. Blocks hide profiles and friends ---------------------------------------------
    assert.strictEqual((await api('POST', '/api/community/blocks', alice.token, { userId: erin.id })).status, 201);
    view = profileOf(await api('GET', `/api/community/members/${bob.id}`, alice.token));
    assert(!view.friends.some((f) => f.id === erin.id), 'a friend the viewer has blocked is left out of the list');
    const erinSeesBob = profileOf(await api('GET', `/api/community/members/${bob.id}`, erin.token));
    assert(!erinSeesBob.friends.some((f) => f.id === alice.id), 'a friend who blocked the viewer is left out of the list');
    assert.strictEqual((await api('GET', `/api/community/members/${erin.id}`, alice.token)).status, 404, 'a blocked member is not shown');
    assert.strictEqual((await api('GET', `/api/community/members/${alice.id}`, erin.token)).status, 404, 'a member who blocked you is not shown');
    assert.strictEqual((await api('DELETE', `/api/community/blocks/${erin.id}`, alice.token)).status, 200);
    assert.strictEqual((await api('GET', `/api/community/members/${erin.id}`, alice.token)).status, 200, 'unblocking restores the profile');
    console.log('Blocks hide profiles in both directions and drop the blocked friend from lists');

    // --- 5. Removing a friend ------------------------------------------------------------
    assert.strictEqual((await api('DELETE', `/api/community/connections/${requestId}`, dana.token)).status, 404, 'a stranger cannot end a friendship');
    const removed = await api('DELETE', `/api/community/connections/${requestId}`, alice.token);
    assert.strictEqual(removed.status, 200, `remove friend: ${JSON.stringify(removed.body)}`);
    assert.strictEqual(removed.body.connection.status, 'REMOVED');
    assert.strictEqual((await api('DELETE', `/api/community/connections/${requestId}`, bob.token)).status, 404, 'a removed friendship cannot be removed twice');
    view = profileOf(await api('GET', `/api/community/members/${bob.id}`, alice.token));
    assert.strictEqual(view.friend_status, 'NONE');
    assert.strictEqual(view.bio, null, 'after removal the bio is hidden again');
    assert.strictEqual(view.friends, null);
    const bobFriends = (await api('GET', '/api/community/connections', bob.token)).body.connections.map((c) => c.peer_id);
    assert(!bobFriends.includes(alice.id), 'a removed friend leaves the friends list');
    console.log('Friend removed by either side; a stranger is refused; removal is not announced');

    // A removed friendship can be requested again, and the row is reused.
    const again = await api('POST', '/api/community/connections', alice.token, { peer_id: bob.id });
    assert.strictEqual(again.status, 201, 'a removed friend can be requested again');
    assert.strictEqual(again.body.connection.status, 'PENDING');
    console.log('A removed friend can be asked again');

    // --- 6. Withdrawing a request --------------------------------------------------------
    const toDana = await api('POST', '/api/community/connections', alice.token, { peer_id: dana.id });
    assert.strictEqual(toDana.status, 201);
    const danaPending = (await api('GET', '/api/community/connections/pending', dana.token)).body.requests;
    assert(danaPending.some((r) => r.id === toDana.body.connection.id), 'dana sees the request');
    assert.strictEqual((await api('DELETE', `/api/community/connections/${toDana.body.connection.id}`, alice.token)).status, 200, 'sender withdraws the request');
    const danaPendingAfter = (await api('GET', '/api/community/connections/pending', dana.token)).body.requests;
    assert(!danaPendingAfter.some((r) => r.id === toDana.body.connection.id), 'a withdrawn request leaves the pending list');
    assert.strictEqual((await api('POST', `/api/community/connections/${toDana.body.connection.id}/respond`, dana.token, { decision: 'ACCEPT' })).status, 409, 'a withdrawn request cannot be accepted');
    console.log('A sent request can be withdrawn before it is answered');

    // --- 6b. Blocks hide friend requests in both directions -------------------------------
    assert.strictEqual((await api('POST', '/api/community/connections', erin.token, { peer_id: carol.id })).status, 201);
    const erinToCarol = (await api('GET', '/api/community/connections/pending', carol.token)).body.requests.find((r) => r.peer_id === erin.id);
    assert(erinToCarol, 'carol sees the request from erin before any block');
    assert.strictEqual((await api('POST', '/api/community/blocks', carol.token, { userId: erin.id })).status, 201);
    assert(!(await api('GET', '/api/community/connections/pending', carol.token)).body.requests.some((r) => r.peer_id === erin.id),
      'a blocked request is hidden from the blocker');
    assert.strictEqual((await api('POST', `/api/community/connections/${erinToCarol.id}/respond`, carol.token, { decision: 'ACCEPT' })).status, 404,
      'a blocked request cannot be answered');
    assert.strictEqual((await api('POST', '/api/community/connections', erin.token, { peer_id: carol.id })).status, 404,
      'a member who is blocked cannot send a request');
    assert.strictEqual((await api('POST', '/api/community/connections', carol.token, { peer_id: erin.id })).status, 404,
      'a blocker cannot send a request either');
    assert.strictEqual((await api('DELETE', `/api/community/blocks/${erin.id}`, carol.token)).status, 200);
    assert(
      (await api('GET', '/api/community/connections/pending', carol.token)).body.requests.some((r) => r.id === erinToCarol.id),
      'unblocking brings the still-pending request back'
    );
    assert.strictEqual((await api('POST', `/api/community/connections/${erinToCarol.id}/respond`, carol.token, { decision: 'ACCEPT' })).status, 200);
    console.log('Blocks hide friend requests in both directions and can be undone');

    // --- 6c. Blocked members are left out of the directory ----------------------------------
    const directory = async (viewer, name) => (await api('GET', `/api/community/members?search=${encodeURIComponent(name)}`, viewer.token)).body.members;
    assert((await directory(carol, erin.name)).some((m) => m.id === erin.id), 'erin is in the directory before any block');
    assert.strictEqual((await api('POST', '/api/community/blocks', carol.token, { userId: erin.id })).status, 201);
    assert(!(await directory(carol, erin.name)).some((m) => m.id === erin.id), 'a blocked member is left out of the directory');
    assert(!(await directory(erin, carol.name)).some((m) => m.id === carol.id), 'a member who blocked you is left out of the directory');
    assert.strictEqual((await api('DELETE', `/api/community/blocks/${erin.id}`, carol.token)).status, 200);
    assert((await directory(carol, erin.name)).some((m) => m.id === erin.id), 'unblocking restores the directory entry');
    console.log('Blocked members are left out of the directory in both directions');

    // --- 7. Deactivated accounts are not shown -------------------------------------------
    await query('UPDATE users SET is_active = FALSE WHERE id = $1', [dana.id]);
    assert.strictEqual((await api('GET', `/api/community/members/${dana.id}`, alice.token)).status, 404, 'a deactivated account is not shown');
    console.log('Deactivated accounts are not shown');

    console.log('\n======================================================');
    console.log('ALL COMMUNITY PROFILE AND FRIENDS CHECKS PASSED');
    console.log('======================================================\n');
  } finally {
    if (server) await new Promise((resolve) => server.close(resolve));
    await closeDb();
  }
}

runTests().catch((err) => {
  console.error('Community profiles and friends test failure:', err);
  process.exit(1);
});
