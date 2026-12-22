// Confidential-server OAuth state/PKCE core. No HTTP, client secret, tokens, storage, or app handoff.
import { createHash, randomBytes, timingSafeEqual } from 'node:crypto';

const AUTHORIZE = 'https://id.kick.com/oauth/authorize';
const TOKEN = 'https://id.kick.com/oauth/token';
const ASCII_OPAQUE = /^[A-Za-z0-9_-]{32,128}$/;
const CODE = /^[\x21-\x7E]{1,1024}$/;
const ERROR_CODE = /^[A-Za-z0-9_-]{1,80}$/;
const STATE = /^[A-Za-z0-9_-]{43}$/;
const ALLOWED_QUERY = new Set(['state', 'code', 'error', 'error_description']);
const HASH = value => createHash('sha256').update(value).digest();

export class KickOAuthError extends Error {
  constructor(kind) {
    super(kind); // Stable reason only, never incoming callback/query, credentials, or token data.
    this.name = 'KickOAuthError';
    this.kind = kind;
  }
}

function fail(kind) { throw new KickOAuthError(kind); }

function callbackConfig(input) {
  // Require a literal canonical publicly registered HTTPS host and explicit fixed path.
  // No URL normalization is used to make an unexpected byte string equivalent.
  if (typeof input !== 'string' || input.length > 256
      || !/^https:\/\/[a-z0-9.-]+\/[A-Za-z0-9_/-]+$/.test(input)) fail('invalid-redirect-config');
  let url;
  try { url = new URL(input); } catch { fail('invalid-redirect-config'); }
  const labels = url.hostname.split('.');
  if (url.href !== input || labels.length < 2 || labels.at(-1) === 'localhost'
      || !/^[a-z][a-z0-9-]{1,62}$/.test(labels.at(-1))
      || labels.some(label => !/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/.test(label))
      || url.pathname.includes('//') || url.pathname.endsWith('/')) fail('invalid-redirect-config');
  return input;
}

function scopesFor(purpose) {
  switch (purpose) {
    case 'channel-view': return 'user:read channel:read';
    case 'channel-metadata': return 'user:read channel:read channel:write';
    case 'creator-chat': return 'user:read channel:read events:subscribe';
    default: fail('invalid-purpose');
  }
}

function boundedInteger(value, min, max) {
  if (!Number.isSafeInteger(value) || value < min || value > max) fail('invalid-oauth-limits');
  return value;
}

function bindSession(binding) {
  if (typeof binding !== 'string' || !ASCII_OPAQUE.test(binding)) fail('invalid-session');
  return HASH(binding);
}

function decodeQueryField(raw) {
  try { return decodeURIComponent(raw.replace(/\+/g, ' ')); }
  catch { fail('invalid-callback'); }
}

function parseCallback(raw, redirect) {
  if (typeof raw !== 'string' || raw.length > 4096 || raw.includes('#') || !raw.startsWith(redirect + '?'))
    fail('invalid-callback');
  const query = raw.slice(redirect.length + 1);
  if (!query || !/^[A-Za-z0-9._~!$'()*+,;=:@/?%&-]+$/.test(query)) fail('invalid-callback');
  const parts = query.split('&');
  if (parts.length < 2 || parts.length > 4) fail('invalid-callback');
  const values = {};
  for (const pair of parts) {
    const eq = pair.indexOf('=');
    if (eq < 1) fail('invalid-callback');
    const key = decodeQueryField(pair.slice(0, eq));
    const val = decodeQueryField(pair.slice(eq+1));
    if (!ALLOWED_QUERY.has(key) || Object.hasOwn(values, key)) fail('invalid-callback');
    values[key] = val;
  }
  if (!STATE.test(values.state ?? '')) fail('invalid-callback');
  if (Object.hasOwn(values, 'error')) {
    if (!ERROR_CODE.test(values.error) || Object.hasOwn(values, 'code')
        || (values.error_description !== undefined && (values.error_description.length > 512
           || /[\p{Cc}\p{Cf}]/u.test(values.error_description)))) fail('invalid-callback');
  } else if (!CODE.test(values.code ?? '') || Object.hasOwn(values, 'error_description')) fail('invalid-callback');
  return values;
}

/**
 * Call only from a confidential backend. Session binding comes from the authenticated server session,
 * never from a request parameter. Authorization codes / PKCE verifiers returned from consume are
 * only for internal one-shot exchange; do not serialize them into an HTTP response or a log.
 */
export function createKickAuthorization({
  clientId, redirectUri, clock = Date.now, stateTtlMs = 300_000, maxPending = 128, maxUsedCodes = 1024,
}) {
  if (typeof clientId !== 'string' || !/^[A-Za-z0-9_.-]{8,128}$/.test(clientId)) fail('invalid-client-id');
  if (typeof clock !== 'function') fail('invalid-clock');
  const redirect = callbackConfig(redirectUri);
  boundedInteger(stateTtlMs, 1000, 600_000);
  boundedInteger(maxPending, 1, 512);
  boundedInteger(maxUsedCodes, 1, 4096);

  const pending = new Map();
  const usedCodes = new Map();
  let lastNow = -1;
  function time() {
    const now = clock();
    if (!Number.isSafeInteger(now) || now < lastNow || now < 0 || now > Number.MAX_SAFE_INTEGER - stateTtlMs)
      fail('invalid-clock');
    lastNow = now;
    for (const [key, value] of pending) if (now >= value.expiresAt) pending.delete(key);
    for (const [key, expiry] of usedCodes) if (now >= expiry) usedCodes.delete(key);
    return now;
  }

  function pendingFor(owner) {
    for (const [key, value] of pending) if (timingSafeEqual(owner, value.owner)) return key;
    return null;
  }

  return Object.freeze({
    begin(serverSessionBinding, purpose) {
      const owner = bindSession(serverSessionBinding);
      const scope = scopesFor(purpose);
      const now = time();
      const previous = pendingFor(owner);
      if (previous !== null) pending.delete(previous);
      if (pending.size >= maxPending) fail('state-capacity');

      let state, stateKey;
      do {
        state = randomBytes(32).toString('base64url');
        stateKey = HASH(state).toString('hex');
      } while (pending.has(stateKey));
      const verifier = randomBytes(32).toString('base64url');
      const challenge = HASH(verifier).toString('base64url');
      pending.set(stateKey, { owner, verifier, scope, expiresAt: now + stateTtlMs });

      const url = new URL(AUTHORIZE);
      url.search = new URLSearchParams({
        client_id: clientId, response_type: 'code', redirect_uri: redirect, state, scope,
        code_challenge: challenge, code_challenge_method: 'S256',
      }).toString();
      return { authorizationUrl: url.href, expiresAt: now + stateTtlMs };
    },

    consume(serverSessionBinding, exactCallbackUrl) {
      const owner = bindSession(serverSessionBinding);
      const query = parseCallback(exactCallbackUrl, redirect);
      const now = time();
      const stateKey = HASH(query.state).toString('hex');
      const request = pending.get(stateKey);
      if (!request || !timingSafeEqual(request.owner, owner)) fail('invalid-state');
      // Synchronous consumption precedes any code handling, including provider cancellation.
      pending.delete(stateKey);
      if (query.error !== undefined) return { status: 'denied' };

      const codeHash = HASH(query.code).toString('hex');
      if (usedCodes.has(codeHash)) fail('code-already-consumed');
      if (usedCodes.size >= maxUsedCodes) fail('code-capacity');
      usedCodes.set(codeHash, now + stateTtlMs);

      const exchange = {
        status: 'exchange-required',
        endpoint: TOKEN,
        method: 'POST',
        contentType: 'application/x-www-form-urlencoded',
        expectedScope: request.scope,
      };
      // Keep the credential fields out of default spreads, JSON and console output.
      // A privileged adapter must read them explicitly and attach its confidential secret.
      return Object.freeze(Object.defineProperty(exchange, 'fields', {
        enumerable: false,
        value: Object.freeze({
          client_id: clientId,
          grant_type: 'authorization_code',
          redirect_uri: redirect,
          code: query.code,
          code_verifier: request.verifier,
        }),
      }));
    },

    revoke(serverSessionBinding) {
      const owner = bindSession(serverSessionBinding);
      time();
      const key = pendingFor(owner);
      if (key !== null) pending.delete(key);
    },

    prune() { time(); },
  });
}
