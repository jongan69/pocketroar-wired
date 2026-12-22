// Transport-neutral Kick chat ingress and scoped feed. No listener, network, credentials, or persistence.
import { constants, createPublicKey, verify } from 'node:crypto';

const HEADER = {
  id: 'kick-event-message-id', at: 'kick-event-message-timestamp', signature: 'kick-event-signature',
  subscription: 'kick-event-subscription-id', type: 'kick-event-type', version: 'kick-event-version',
};
const ULID = /^[0-7][0-9A-HJKMNP-TV-Z]{25}$/i;
const RFC3339 = /^(\d{4})-(\d{2})-(\d{2})T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,9})?(?:Z|[+-](?:[01]\d|2[0-3]):[0-5]\d)$/;
const MAX_BODY = 32 * 1024;
const MAX_TEXT = 280;
const utf8 = new TextDecoder('utf-8', { fatal: true });
const JSON_HEADERS = Object.freeze({
  'cache-control': 'no-store, private',
  'content-type': 'application/json; charset=utf-8',
  'x-content-type-options': 'nosniff',
});

function response(status, body) {
  return { status, headers: JSON_HEADERS, body: body === undefined ? '' : JSON.stringify(body) };
}

function header(headers, name) {
  if (!headers || typeof headers !== 'object') return null;
  const values = Object.entries(headers).filter(([key]) => key.toLowerCase() === name);
  return values.length === 1 && typeof values[0][1] === 'string' ? values[0][1] : null;
}

function timestamp(raw) {
  const match = typeof raw === 'string' && RFC3339.exec(raw);
  if (!match) return NaN;
  const [, yearText, monthText, dayText] = match;
  const year = Number(yearText), month = Number(monthText), day = Number(dayText);
  if (year < 1970 || month < 1 || month > 12 || day < 1 || day > new Date(Date.UTC(year, month, 0)).getUTCDate())
    return NaN;
  return Date.parse(raw);
}

function positiveId(value) { return Number.isSafeInteger(value) && value > 0; }

function boundedLimit(value, max) {
  if (!Number.isInteger(value) || value < 1 || value > max) throw new TypeError('Invalid control-plane limit');
  return value;
}

function rsaPublicKey(value) {
  const key = typeof value === 'string' || Buffer.isBuffer(value) ? createPublicKey(value) : value;
  if (!key || key.type !== 'public' || key.asymmetricKeyType !== 'rsa'
      || ![2048, 3072, 4096].includes(key.asymmetricKeyDetails?.modulusLength)) {
    throw new TypeError('Expected a vetted RSA public key');
  }
  return key;
}

function canonicalSignature(encoded) {
  if (!encoded || encoded.length > 688 || !/^[A-Za-z0-9+/]+={0,2}$/.test(encoded)) return null;
  const bytes = Buffer.from(encoded, 'base64');
  return bytes.toString('base64') === encoded ? bytes : null;
}

function parseChat(body) {
  let value;
  try { value = JSON.parse(utf8.decode(body)); }
  catch { return null; }
  if (!value || typeof value !== 'object' || Array.isArray(value) || !positiveId(value.broadcaster?.user_id)
      || !value.sender || typeof value.sender !== 'object' || Array.isArray(value.sender)
      || typeof value.message_id !== 'string' || !value.message_id.trim() || value.message_id.length > 128
      || typeof value.content !== 'string' || value.content.length > 4096) return null;
  return value;
}

function sanitizedText(content) {
  // These redactions are best-effort; user-generated text can still contain personal information.
  const text = content.replace(/[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]/gu, ' ')
    .replace(/(?:https?:\/\/|www\.)[^\s<>]+/gi, '[link]')
    .replace(/[^\s@<>]+@[^\s@<>]+\.[^\s@<>]+/gu, '[email]')
    .replace(/(?<!\w)\+?\d(?:[\s().-]?\d){7,14}(?!\w)/g, '[number]')
    .replace(/\s+/gu, ' ').trim();
  return Array.from(text).slice(0, MAX_TEXT).join('');
}

/**
 * lookupSession must be a trusted server-side session lookup, not a caller-supplied identity.
 * subscriptions is the server's exact allowed [{subscriptionId, broadcasterId}] registry.
 * setPublicKeys is an owner-controlled key rotation hook, not an HTTP operation.
 */
export function createKickChat({
  keys, subscriptions, lookupSession, clock = Date.now, replayCapacity = 4096,
  feedCapacity = 32, retentionMs = 120_000, maxAgeMs = 300_000, futureSkewMs = 30_000,
}) {
  if (typeof lookupSession !== 'function' || typeof clock !== 'function' || !Array.isArray(subscriptions)
      || subscriptions.length < 1 || subscriptions.length > 64) throw new TypeError('Missing trusted bindings');
  boundedLimit(replayCapacity, 16_384);
  boundedLimit(feedCapacity, 64);
  boundedLimit(retentionMs, 300_000);
  boundedLimit(maxAgeMs, 600_000);
  boundedLimit(futureSkewMs, 60_000);
  const registry = new Map();
  const feeds = new Map();
  for (const { subscriptionId, broadcasterId } of subscriptions) {
    if (typeof subscriptionId !== 'string' || !ULID.test(subscriptionId)
        || !positiveId(broadcasterId) || registry.has(subscriptionId.toUpperCase()))
      throw new TypeError('Invalid chat subscription');
    registry.set(subscriptionId.toUpperCase(), broadcasterId);
    if (!feeds.has(broadcasterId)) feeds.set(broadcasterId, []);
  }
  let publicKeys = [];
  function setPublicKeys(next) {
    if (!Array.isArray(next) || next.length < 1 || next.length > 2) throw new TypeError('Invalid public key set');
    publicKeys = next.map(rsaPublicKey);
  }
  setPublicKeys(keys);

  const replay = new Map();
  function expire(now) {
    for (const [id, expiry] of replay) if (now > expiry) replay.delete(id);
    const feedFloor = now - retentionMs;
    for (const [owner, feed] of feeds) feeds.set(owner, feed.filter(item => item.receivedAt > feedFloor));
  }

  function ingest(headers, body, now) {
    const id = header(headers, HEADER.id);
    const at = header(headers, HEADER.at);
    const sub = header(headers, HEADER.subscription);
    const signature = canonicalSignature(header(headers, HEADER.signature));
    if (!id || !ULID.test(id) || !sub || !ULID.test(sub) || !signature
        || header(headers, HEADER.type) !== 'chat.message.sent' || header(headers, HEADER.version) !== '1')
      return response(401);
    const eventTime = timestamp(at);
    if (!Number.isFinite(eventTime) || eventTime < now - maxAgeMs || eventTime > now + futureSkewMs)
      return response(401);
    const owner = registry.get(sub.toUpperCase());
    if (owner === undefined) return response(403);
    // Kick signs the exact text of ID + "." + timestamp + "." + raw body bytes. Header values
    // used for local subscription/event routing are NOT part of this signature.
    const signed = Buffer.concat([Buffer.from(id + '.' + at + '.', 'ascii'), body]);
    if (!publicKeys.some(key => verify('sha256', signed, { key, padding: constants.RSA_PKCS1_PADDING }, signature)))
      return response(401);
    const value = parseChat(body);
    if (!value) return response(400);
    if (value.broadcaster.user_id !== owner) return response(403);
    const canonicalId = id.toUpperCase();
    expire(now);
    if (replay.has(canonicalId)) return response(204);
    // Do not evict an unexpired replay ID to make space. Fail closed and allow a later provider retry.
    if (replay.size >= replayCapacity) return response(503);
    replay.set(canonicalId, eventTime + maxAgeMs);
    const text = sanitizedText(value.content);
    if (text) {
      const feed = feeds.get(owner);
      if (feed.length >= feedCapacity) feed.shift();
      feed.push({ text, receivedAt: now });
    }
    return response(204);
  }

  function view(headers, now) {
    const authorization = header(headers, 'authorization');
    const match = authorization?.length <= 136 && /^Bearer ([A-Za-z0-9_-]{32,128})$/.exec(authorization);
    if (!match) return response(401);
    let session;
    try { session = lookupSession(match[1]); }
    catch { return response(401); }
    if (!session || !positiveId(session.broadcasterId) || !Number.isSafeInteger(session.expiresAt)
        || session.expiresAt <= now) return response(401);
    if (!feeds.has(session.broadcasterId)) return response(403);
    expire(now);
    return response(200, { messages: feeds.get(session.broadcasterId).map(({ text, receivedAt }) => ({ text, receivedAt })) });
  }

  return Object.freeze({
    setPublicKeys,
    // For one-process retention adapters: call periodically without any inbound request.
    prune() { expire(clock()); },
    // Only for the trusted control plane on permission revocation/logout, not an HTTP endpoint.
    revokeBroadcaster(id) {
      feeds.delete(id);
      for (const [subscription, owner] of registry) if (owner === id) registry.delete(subscription);
    },
    handle({ method, path, headers, body } = {}) {
      const now = clock();
      if (!Number.isSafeInteger(now) || now < 0) return response(503);
      if (path === '/kick/webhook') {
        if (method !== 'POST') return response(405);
        if (headers && Object.keys(headers).some(key => key.toLowerCase() === 'content-encoding'))
          return response(415);
        if (!Buffer.isBuffer(body) || body.length === 0) return response(400);
        if (body.length > MAX_BODY) return response(413);
        return ingest(headers, body, now);
      }
      if (path === '/creator/chat') {
        if (method !== 'GET') return response(405);
        return view(headers, now);
      }
      return response(404);
    },
  });
}
