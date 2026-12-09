'use strict';

require('./enable_open_registration_for_synthetic_tests');
// This contract suite intentionally uses only the transient memory store. It
// must never inherit a database URL that could make it look like a verified
// disposable registration target.
delete process.env.DATABASE_URL;
const assert = require('assert');
const { memoryStore } = require('../src/db');
const authRoutes = require('../src/routes/auth');
const privacyRoutes = require('../src/routes/privacy');
const { hashContent } = require('../src/phase-b/privacyNotice');

process.env.NODE_ENV = 'test';
const syntheticNotice = 'Synthetic test privacy notice; not an institutional policy.';
const syntheticPolicy = 'Synthetic test public policy; not approved institutional content.';
function publishTestNotice(status = 'PUBLISHED', withdrawnAt = null) {
  memoryStore.data01TestPrivacyNotice = {
    version: 'TEST-NOTICE-1', content: syntheticNotice,
    content_hash: hashContent(syntheticNotice), publication_status: status,
    effective_at: Date.now() - 1000, withdrawn_at: withdrawnAt
  };
}
function publishTestPolicy(status = 'PUBLISHED', withdrawnAt = null) {
  memoryStore.data01TestPublicPolicy = {
    version: 'TEST-POLICY-1', content: syntheticPolicy,
    content_hash: hashContent(syntheticPolicy), publication_status: status,
    effective_at: Date.now() - 1000, withdrawn_at: withdrawnAt
  };
}

async function invoke(router, method, routePath, requestBody) {
  const layer = router.stack.find(item => item.route && item.route.path === routePath && item.route.methods[method]);
  assert(layer, `route ${method.toUpperCase()} ${routePath} exists`);
  const handler = layer.route.stack[layer.route.stack.length - 1].handle;
  const response = {
    statusCode: 200,
    status(code) { this.statusCode = code; return this; },
    json(body) { this.body = body; return this; },
    type(value) { this.contentType = value; return this; },
    send(body) { this.body = body; return this; }
  };
  await handler({ body: requestBody || {} }, response);
  return { status: response.statusCode, json: response.body, contentType: response.contentType };
}

async function invokeAuthed(router, method, routePath, userId, requestBody = {}, params = {}) {
  const layer = router.stack.find(item => item.route && item.route.path === routePath && item.route.methods[method]);
  assert(layer, `route ${method.toUpperCase()} ${routePath} exists`);
  const handler = layer.route.stack[layer.route.stack.length - 1].handle;
  const response = { statusCode: 200, status(code) { this.statusCode = code; return this; }, json(body) { this.body = body; return this; } };
  await handler({ body: requestBody, params, user: { id: userId }, token: 'synthetic-bearer', get: () => '' }, response);
  return { status: response.statusCode, json: response.body };
}

async function run() {
    delete memoryStore.data01TestPrivacyNotice;
    const unpublishedNotice = await invoke(privacyRoutes, 'get', '/notice/current');
    assert.strictEqual(unpublishedNotice.status, 503, 'unpublished notice is unavailable');
    assert.ok(!JSON.stringify(unpublishedNotice).includes('Synthetic test privacy notice'), 'unpublished notice content is not exposed');

    const noNoticeAcksBefore = memoryStore.privacy_notice_acknowledgements.length;
    const noNoticePresentation = await invokeAuthed(privacyRoutes, 'post', '/presentation', 'synthetic_existing_account');
    assert.strictEqual(noNoticePresentation.status, 200, 'existing member can complete sign-in without a published notice');
    assert.strictEqual(noNoticePresentation.json.notice_required, false, 'no published notice is not treated as an acknowledgement');
    assert.strictEqual(noNoticePresentation.json.code, 'NO_CURRENT_PUBLISHED_NOTICE');
    assert.ok(!Object.hasOwn(noNoticePresentation.json, 'content'), 'unpublished notice text is not exposed');
    assert.strictEqual(memoryStore.privacy_notice_acknowledgements.length, noNoticeAcksBefore, 'sign-in without a notice stores no acknowledgement');
    assert.strictEqual(memoryStore.privacy_presentation_receipts.length, 0, 'sign-in without a notice issues no acknowledgement receipt');

    publishTestNotice('DRAFT');
    const draftNotice = await invoke(privacyRoutes, 'get', '/notice/current');
    assert.strictEqual(draftNotice.status, 503, 'draft notice is not publicly served');
    assert.ok(!JSON.stringify(draftNotice).includes(syntheticNotice), 'draft notice content is not exposed');

    const draftPresentation = await invokeAuthed(privacyRoutes, 'post', '/presentation', 'synthetic_existing_account');
    assert.strictEqual(draftPresentation.status, 200, 'draft notice does not block existing-member sign-in');
    assert.strictEqual(draftPresentation.json.notice_required, false, 'draft notice does not require acknowledgement');
    assert.ok(!Object.hasOwn(draftPresentation.json, 'content'), 'draft notice text is not exposed to the sign-in response');

    publishTestNotice('PUBLISHED');
    const currentPublished = await invoke(privacyRoutes, 'get', '/notice/current');
    assert.strictEqual(currentPublished.status, 200, 'published synthetic notice is served');
    assert.strictEqual(currentPublished.json.publication_status, 'PUBLISHED');
    assert.strictEqual(currentPublished.json.content, syntheticNotice);
    assert.match(currentPublished.json.sha256, /^[0-9a-f]{64}$/);
    assert.strictEqual(currentPublished.json.version, 'TEST-NOTICE-1');

    memoryStore.data01TestPrivacyNotice.content_hash = '0'.repeat(64);
    const corruptPresentation = await invokeAuthed(privacyRoutes, 'post', '/presentation', 'synthetic_existing_account');
    assert.strictEqual(corruptPresentation.status, 503, 'notice integrity failure remains closed for existing-member sign-in');
    assert.ok(!Object.hasOwn(corruptPresentation.json, 'notice_required'), 'integrity failure cannot masquerade as an absent notice');

    publishTestNotice('PUBLISHED');
    const publishedPresentation = await invokeAuthed(privacyRoutes, 'post', '/presentation', 'synthetic_existing_account');
    assert.strictEqual(publishedPresentation.status, 200, 'current published notice is presented to an existing member');
    assert.strictEqual(publishedPresentation.json.notice_required, undefined, 'published notice retains the acknowledgement flow');
    assert.strictEqual(publishedPresentation.json.content, syntheticNotice);
    assert.ok(typeof publishedPresentation.json.receipt === 'string' && publishedPresentation.json.receipt.length >= 32);

    publishTestNotice('PUBLISHED', Date.now());
    const withdrawnNotice = await invoke(privacyRoutes, 'get', '/notice/current');
    assert.strictEqual(withdrawnNotice.status, 503, 'withdrawn notice is unavailable');
    assert.ok(!JSON.stringify(withdrawnNotice).includes(syntheticNotice), 'withdrawn notice content is not exposed');

    delete memoryStore.data01TestPublicPolicy;
    const noPolicy = await invoke(privacyRoutes, 'get', '/public-policy');
    assert.strictEqual(noPolicy.status, 503, 'unpublished public policy is unavailable');

    publishTestPolicy('DRAFT');
    const draftPolicy = await invoke(privacyRoutes, 'get', '/public-policy');
    assert.strictEqual(draftPolicy.status, 503, 'draft public policy is unavailable');
    assert.ok(!String(draftPolicy.json || draftPolicy.body).includes(syntheticPolicy), 'draft public policy content is not exposed');
    assert.deepStrictEqual(draftPolicy.json, noPolicy.json, 'missing and draft policy states share the same generic response');

    publishTestPolicy('PUBLISHED');
    const policy = await invoke(privacyRoutes, 'get', '/public-policy');
    assert.strictEqual(policy.status, 200, 'published synthetic policy is served');
    assert.strictEqual(policy.json, syntheticPolicy);

    publishTestPolicy('PUBLISHED', Date.now());
    const withdrawnPolicy = await invoke(privacyRoutes, 'get', '/public-policy');
    assert.strictEqual(withdrawnPolicy.status, 503, 'withdrawn public policy is unavailable');
    assert.deepStrictEqual(withdrawnPolicy.json, noPolicy.json, 'withdrawn policy state shares the same generic response');

    publishTestPolicy('PUBLISHED');
    memoryStore.data01TestPublicPolicy.content_hash = '0'.repeat(64);
    const hashMismatchPolicy = await invoke(privacyRoutes, 'get', '/public-policy');
    assert.strictEqual(hashMismatchPolicy.status, 503, 'a policy with a mismatched hash is unavailable');
    assert.deepStrictEqual(hashMismatchPolicy.json, noPolicy.json, 'hash mismatch shares the same generic response');

    const unauthorizedPublish = await invokeAuthed(privacyRoutes, 'post', '/public-policy/:version/publish', 'synthetic_non_admin',
      { reason_code: 'SYNTHETIC_TEST' }, { version: 'TEST-POLICY-1' });
    assert.strictEqual(unauthorizedPublish.status, 401, 'unauthorized actor cannot publish a policy');

    publishTestNotice('PUBLISHED');
    const current = await invoke(privacyRoutes, 'get', '/notice/current');
    const registration = {
      phone: '0712345678', pin: '123400', name: 'Synthetic Test Member', campus_id: 'campus_embu',
      age_confirmed: true,
      privacy_notice_version: current.json.version,
      privacy_notice_hash: current.json.sha256,
      privacy_notice_acknowledged: true
    };
    const originalNodeEnv = process.env.NODE_ENV;
    const originalInviteFlag = process.env.PERAZIM_PILOT_INVITES_ENABLED;
    for (const fixture of [
      { nodeEnv: 'test', inviteFlag: 'false', body: registration },
      { nodeEnv: 'test', inviteFlag: undefined, body: { ...registration, privacy_notice_acknowledged: false } },
      { nodeEnv: 'development', inviteFlag: 'false', body: registration },
      { nodeEnv: 'production', inviteFlag: 'true', body: registration }
    ]) {
      process.env.NODE_ENV = fixture.nodeEnv;
      if (fixture.inviteFlag === undefined) delete process.env.PERAZIM_PILOT_INVITES_ENABLED;
      else process.env.PERAZIM_PILOT_INVITES_ENABLED = fixture.inviteFlag;
      const denied = await invoke(authRoutes, 'post', '/register', fixture.body);
      assert.strictEqual(denied.status, 503, `${fixture.nodeEnv} registration stays closed without an active disposable database`);
      assert.strictEqual(denied.json.code, 'REGISTRATION_CLOSED');
      assert.strictEqual(memoryStore.users.length, 0, 'closed registration creates no account');
    }
    process.env.NODE_ENV = originalNodeEnv;
    if (originalInviteFlag === undefined) delete process.env.PERAZIM_PILOT_INVITES_ENABLED;
    else process.env.PERAZIM_PILOT_INVITES_ENABLED = originalInviteFlag;

    // Synthetic account re-acknowledgement receipt cases. Rejections must not add evidence.
    const beforeReceiptAcks = memoryStore.privacy_notice_acknowledgements.length;
    publishTestNotice('PUBLISHED');
    const issued = await invokeAuthed(privacyRoutes, 'post', '/presentation', 'synthetic_account_a');
    assert.strictEqual(issued.status, 200, 'authenticated account receives a server-issued presentation receipt');
    assert.ok(issued.json.presented_at <= Date.now(), 'presentation time is server-stamped');
    const wrongAccount = await invokeAuthed(privacyRoutes, 'post', '/acknowledge', 'synthetic_account_b', { receipt: issued.json.receipt });
    assert.strictEqual(wrongAccount.status, 428, 'receipt cannot be used by another account');
    assert.strictEqual(memoryStore.privacy_notice_acknowledgements.length, beforeReceiptAcks, 'wrong-account receipt creates no acknowledgement evidence');

    const staleIssued = await invokeAuthed(privacyRoutes, 'post', '/presentation', 'synthetic_account_a');
    publishTestNotice('PUBLISHED');
    memoryStore.data01TestPrivacyNotice.version = 'TEST-NOTICE-2';
    memoryStore.data01TestPrivacyNotice.content_hash = hashContent(syntheticNotice);
    const staleReceipt = await invokeAuthed(privacyRoutes, 'post', '/acknowledge', 'synthetic_account_a', { receipt: staleIssued.json.receipt });
    assert.strictEqual(staleReceipt.status, 428, 'receipt for an old notice version is stale');
    assert.strictEqual(memoryStore.privacy_notice_acknowledgements.length, beforeReceiptAcks, 'stale receipt creates no acknowledgement evidence');

    publishTestNotice('PUBLISHED');
    const wrongHashIssued = await invokeAuthed(privacyRoutes, 'post', '/presentation', 'synthetic_account_a');
    const wrongHashRow = memoryStore.privacy_presentation_receipts[memoryStore.privacy_presentation_receipts.length - 1];
    wrongHashRow.content_hash = '0'.repeat(64);
    const wrongHashReceipt = await invokeAuthed(privacyRoutes, 'post', '/acknowledge', 'synthetic_account_a', { receipt: wrongHashIssued.json.receipt });
    assert.strictEqual(wrongHashReceipt.status, 428, 'receipt hash must match the current document hash');
    assert.strictEqual(memoryStore.privacy_notice_acknowledgements.length, beforeReceiptAcks, 'wrong-hash receipt creates no acknowledgement evidence');

    publishTestNotice('PUBLISHED');
    const expiredIssued = await invokeAuthed(privacyRoutes, 'post', '/presentation', 'synthetic_account_a');
    memoryStore.privacy_presentation_receipts[memoryStore.privacy_presentation_receipts.length - 1].expires_at = Date.now() - 1;
    const expiredReceipt = await invokeAuthed(privacyRoutes, 'post', '/acknowledge', 'synthetic_account_a', { receipt: expiredIssued.json.receipt });
    assert.strictEqual(expiredReceipt.status, 428, 'expired receipt is rejected');
    assert.strictEqual(memoryStore.privacy_notice_acknowledgements.length, beforeReceiptAcks, 'expired receipt creates no acknowledgement evidence');

    publishTestNotice('PUBLISHED');
    const withdrawnIssued = await invokeAuthed(privacyRoutes, 'post', '/presentation', 'synthetic_account_a');
    publishTestNotice('PUBLISHED', Date.now());
    const withdrawnReceipt = await invokeAuthed(privacyRoutes, 'post', '/acknowledge', 'synthetic_account_a', { receipt: withdrawnIssued.json.receipt });
    assert.strictEqual(withdrawnReceipt.status, 428, 'withdrawn notice cannot be acknowledged');
    assert.strictEqual(memoryStore.privacy_notice_acknowledgements.length, beforeReceiptAcks, 'withdrawn notice receipt creates no acknowledgement evidence');

    publishTestNotice('PUBLISHED');
    const replayIssued = await invokeAuthed(privacyRoutes, 'post', '/presentation', 'synthetic_account_a');
    const acceptedReceipt = await invokeAuthed(privacyRoutes, 'post', '/acknowledge', 'synthetic_account_a', { receipt: replayIssued.json.receipt });
    assert.strictEqual(acceptedReceipt.status, 200, 'current single-use receipt records acknowledgement');
    const afterAcceptedReceipt = memoryStore.privacy_notice_acknowledgements.length;
    const replayReceipt = await invokeAuthed(privacyRoutes, 'post', '/acknowledge', 'synthetic_account_a', { receipt: replayIssued.json.receipt });
    assert.strictEqual(replayReceipt.status, 428, 'consumed receipt cannot be replayed');
    assert.strictEqual(memoryStore.privacy_notice_acknowledgements.length, afterAcceptedReceipt, 'replayed receipt creates no second acknowledgement');

    const narrativeMarker = 'SYNTHETIC_PRIVATE_REQUEST_NARRATIVE';
    const requestId = 'bd5e82ae-7a3b-44e5-90da-48b201ac2d21';
    const requestsBeforeUnavailableStore = memoryStore.data_subject_requests.length;
    const submittedRequest = await invokeAuthed(privacyRoutes, 'post', '/requests', 'synthetic_requester_a', {
      request_id: requestId, request_type: 'ACCESS', narrative: narrativeMarker
    });
    assert.strictEqual(submittedRequest.status, 503, 'rights requests fail closed when the persistent store is unavailable');
    assert.ok(!JSON.stringify(submittedRequest).includes(narrativeMarker), 'unavailable response omits submitted narrative');
    assert.strictEqual(memoryStore.data_subject_requests.length, requestsBeforeUnavailableStore, 'unavailable request is not represented as accepted in memory');
    assert.ok(!JSON.stringify(memoryStore.data_subject_requests).includes(narrativeMarker), 'request narrative is not stored');
    const mismatchedRequest = await invokeAuthed(privacyRoutes, 'get', '/requests/:requestId', 'synthetic_requester_b', {}, { requestId });
    assert.strictEqual(mismatchedRequest.status, 404, 'unpersisted rights request cannot be read by another account');

    console.log('PASS privacy publication gate: unpublished, draft, published, withdrawn; registration acknowledgement binding and unverified membership');
}

run().catch(error => {
  console.error(error.stack || error.message || String(error));
  process.exitCode = 1;
});
