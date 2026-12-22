import assert from 'node:assert/strict';
import { constants, generateKeyPairSync, sign } from 'node:crypto';
import test from 'node:test';
import { createKickChat } from './kick-chat.mjs';

const kick = generateKeyPairSync('rsa', { modulusLength: 2048 });
const other = generateKeyPairSync('rsa', { modulusLength: 2048 });
const NOW = Date.parse('2026-12-22T08:00:00.000Z');
const OWN_SUB = '01KBT4N001X3Y4Z5W6V7T8R910';
const OTHER_SUB = '01KBT4N001X3Y4Z5W6V7T8R911';
const UNKNOWN_SUB = '01KBT4N001X3Y4Z5W6V7T8R912';
const OWN_TOKEN = 'test-session-only-000000000000000000000001';
const OTHER_TOKEN = 'test-session-only-000000000000000000000002';
const EXPIRED = 'test-session-only-000000000000000000000003';
function eventBody(overrides = {}) {
  return Buffer.from(JSON.stringify({
    message_id: 'provider-message', broadcaster: { user_id: 19 }, sender: { username: 'never-returned', user_id: 33 },
    content: 'Test output', ...overrides,
  }));
}
function request(body = eventBody(), {
  suffix = '01', sentAt = new Date(NOW).toISOString(), sub = OWN_SUB, signer = kick.privateKey,
} = {}) {
  const id = '01KBT4N001X3Y4Z5W6V7T8R9' + suffix;
  const bytes = Buffer.concat([Buffer.from(id + '.' + sentAt + '.'), body]);
  return { method: 'POST', path: '/kick/webhook', body, headers: {
    'Kick-Event-Message-Id': id,
    'Kick-Event-Message-Timestamp': sentAt,
    'Kick-Event-Subscription-Id': sub,
    'Kick-Event-Type': 'chat.message.sent',
    'Kick-Event-Version': '1',
    'Kick-Event-Signature': sign('sha256', bytes, { key: signer, padding: constants.RSA_PKCS1_PADDING })
      .toString('base64'),
  } };
}
function fixture(options = {}) {
  let now = NOW;
  const chat = createKickChat({
    clock: () => now,
    keys: [kick.publicKey],
    subscriptions: [{ subscriptionId: OWN_SUB, broadcasterId: 19 }, { subscriptionId: OTHER_SUB, broadcasterId: 20 }],
    lookupSession: input => ({
      [OWN_TOKEN]: { broadcasterId: 19, expiresAt: NOW + 1000_000 },
      [OTHER_TOKEN]: { broadcasterId: 20, expiresAt: NOW + 1000_000 },
      [EXPIRED]: { broadcasterId: 19, expiresAt: NOW },
    })[input],
    ...options,
  });
  return {
    chat,
    move: d => { now = NOW + d; },
    view: (token = OWN_TOKEN) => chat.handle({ method: 'GET', path: '/creator/chat',
      headers: token ? { Authorization: 'Bearer ' + token } : {} }),
  };
}
const messages = response => JSON.parse(response.body).messages;

test('verifies original byte sequence and exposes only sanitized own-channel entries', () => {
  const { chat, view } = fixture();
  const raw = Buffer.from(' { "broadcaster": {"user_id":19}, "sender":{"username":"secret-name"}, '
    + '"message_id":"provider", "content":"hey test@example.com https://example.org +1 555 123 4567" }\n');
  assert.equal(chat.handle(request(raw)).status, 204);
  const own = view();
  assert.equal(own.status, 200);
  assert.equal(own.headers['cache-control'], 'no-store, private');
  assert.deepEqual(messages(own), [{ text: 'hey [email] [link] [number]', receivedAt: NOW }]);
  assert.deepEqual(messages(view(OTHER_TOKEN)), []);
  assert.equal(own.body.includes('secret-name'), false);
});

test('wrong key, spoofed bytes, encoding and header ambiguity fail closed', () => {
  const { chat, view } = fixture();
  assert.equal(chat.handle(request(undefined, { signer: other.privateKey })).status, 401);
  const req = request();
  assert.equal(chat.handle({ ...req, body: Buffer.from(req.body.toString() + '\n') }).status, 401);
  assert.equal(chat.handle({ ...req, headers: { ...req.headers, 'kick-event-message-id': 'duplicate' } }).status, 401);
  assert.equal(chat.handle({ ...req, headers: { ...req.headers, 'Content-Encoding': 'gzip' } }).status, 415);
  assert.equal(chat.handle({ ...req, headers: { ...req.headers, 'Kick-Event-Signature': 'abc@@=' } }).status, 401);
  assert.deepEqual(messages(view()), []);
});

test('can rotate verified RSA keys without keeping an obsolete key', () => {
  const { chat } = fixture();
  chat.setPublicKeys([other.publicKey]);
  assert.equal(chat.handle(request()).status, 401);
  assert.equal(chat.handle(request(undefined, { signer: other.privateKey })).status, 204);
  assert.throws(() => chat.setPublicKeys([other.privateKey]), TypeError);
});

test('wrong subscription/broadcaster and unsupported event headers cannot populate any feed', () => {
  const { chat, view } = fixture();
  assert.equal(chat.handle(request(undefined, { sub: UNKNOWN_SUB })).status, 403);
  assert.equal(chat.handle(request(undefined, { sub: OTHER_SUB })).status, 403);
  const req = request();
  for (const [field, override] of [
    ['Kick-Event-Type', 'channel.followed'], ['Kick-Event-Version', '2'],
  ]) assert.equal(chat.handle({ ...req, headers: { ...req.headers, [field]: override } }).status, 401);
  assert.deepEqual(messages(view()), []);
  assert.deepEqual(messages(view(OTHER_TOKEN)), []);
});

test('rejects malformed, oversized, missing fields, invalid UTF-8, and oversized message text', () => {
  const { chat } = fixture();
  assert.equal(chat.handle(request(Buffer.alloc(32 * 1024 + 1))).status, 413);
  for (const body of [
    Buffer.from('{'), Buffer.from('{ "x": "\ufffd" }'), Buffer.from([0xff, 0xff]),
    eventBody({ broadcaster: {} }), eventBody({ sender: [] }), eventBody({ content: 'x'.repeat(4097) }),
    eventBody({ message_id: '  ' }), eventBody({ content: null }),
  ]) assert.equal(chat.handle(request(body)).status, 400);
});

test('rejects stale, future, and nonsensical timestamps before append', () => {
  const { chat } = fixture();
  for (const sentAt of [
    new Date(NOW - 300_001).toISOString(), new Date(NOW + 30_001).toISOString(), '2026-02-31T08:00:00Z',
    'not a timestamp',
  ]) assert.equal(chat.handle(request(undefined, { sentAt })).status, 401);
});

test('replay is idempotent and cache saturation fails closed rather than evicting', () => {
  const { chat, view, move } = fixture({ replayCapacity: 1 });
  const first = request();
  assert.equal(chat.handle(first).status, 204);
  assert.equal(chat.handle(first).status, 204);
  assert.equal(chat.handle(request(undefined, { suffix: '02' })).status, 503);
  assert.equal(messages(view()).length, 1);
  move(300_001);
  assert.equal(chat.handle(first).status, 401);
  assert.equal(chat.handle(request(undefined, { suffix: '02', sentAt: new Date(NOW + 300_001).toISOString() })).status, 204);
});

test('feed is uncacheable, bounded, expirable and never accepts a caller-supplied broadcaster selector', () => {
  const { chat, view, move } = fixture({ feedCapacity: 1, retentionMs: 1000 });
  assert.equal(view(null).status, 401);
  assert.equal(view(EXPIRED).status, 401);
  assert.equal(view('not a token').status, 401);
  assert.equal(chat.handle({ method: 'GET', path: '/creator/chat?broadcasterId=19',
    headers: { Authorization: 'Bearer ' + OTHER_TOKEN } }).status, 404);
  chat.handle(request(eventBody({ content: 'first' })));
  chat.handle(request(eventBody({ content: 'second\u202edanger'.repeat(350) }), { suffix: '02' }));
  assert.equal(messages(view())[0].text, 'first');
  chat.handle(request(eventBody({ content: 'second\u202edanger'.repeat(100) }), { suffix: '03' }));
  assert.equal(messages(view()).length, 1);
  assert.equal(messages(view())[0].text.includes('\u202e'), false);
  assert.equal(Array.from(messages(view())[0].text).length, 280);
  move(1000);
  chat.prune();
  assert.deepEqual(messages(view()), []);
});

test('revocation clears retained entries and blocks viewing and new deliveries', () => {
  const { chat, view } = fixture();
  assert.equal(chat.handle(request()).status, 204);
  assert.equal(view().status, 200);
  chat.revokeBroadcaster(19);
  assert.equal(view().status, 403);
  assert.equal(chat.handle(request(undefined, { suffix: '06' })).status, 403);
  assert.equal(view(OTHER_TOKEN).status, 200);
});
