import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { inspect } from 'node:util';
import test from 'node:test';
import { createKickAuthorization, KickOAuthError } from './kick-oauth.mjs';

const REDIRECT = 'https://creator.example.org/oauth/kick';
const OWNER = 'session-owner-123456789ABCDEFGH01234567890';
const OTHER = 'session-other-123456789ABCDEFGH01234567890';
const START = Date.parse('2026-12-22T08:00:00Z');
const ERR = kind => ({ name: 'KickOAuthError', kind, message: kind });
const callback = (state, code = 'opaque-code') => REDIRECT + '?state=' + state + '&code=' + encodeURIComponent(code);

function fixture(overrides = {}) {
  let now = START;
  const gate = createKickAuthorization({
    clientId: 'test-client-1234', redirectUri: REDIRECT, clock: () => now, ...overrides,
  });
  const begin = (binding = OWNER, purpose = 'channel-metadata') => {
    const first = gate.begin(binding, purpose);
    const url = new URL(first.authorizationUrl);
    return { ...first, url, state: url.searchParams.get('state') };
  };
  return { gate, begin, move: ms => { now = START + ms; } };
}

test('builds the official authorize URL and verified code-exchange descriptor without a secret or transport', () => {
  const { gate, begin } = fixture();
  const { url, state, expiresAt } = begin();
  assert.equal(url.origin + url.pathname, 'https://id.kick.com/oauth/authorize');
  assert.equal(url.searchParams.get('redirect_uri'), REDIRECT);
  assert.equal(url.searchParams.get('code_challenge_method'), 'S256');
  assert.equal(url.searchParams.get('response_type'), 'code');
  assert.equal(url.searchParams.get('scope'), 'user:read channel:read channel:write');
  assert.equal(url.searchParams.get('client_secret'), null);
  assert.equal(state.length, 43);
  assert.equal(expiresAt, START + 300_000);
  const exchange = gate.consume(OWNER, callback(state, 'opaque+code/=_-'));
  assert.equal(exchange.status, 'exchange-required');
  assert.equal(exchange.method, 'POST');
  assert.equal(exchange.endpoint, 'https://id.kick.com/oauth/token');
  assert.equal(exchange.contentType, 'application/x-www-form-urlencoded');
  assert.equal(exchange.fields.code, 'opaque+code/=_-');
  assert.equal(exchange.fields.code_verifier.length, 43);
  assert.equal(exchange.fields.redirect_uri, REDIRECT);
  assert.equal(exchange.fields.grant_type, 'authorization_code');
  assert.equal(exchange.fields.client_secret, undefined);
  assert.equal(createHash('sha256').update(exchange.fields.code_verifier).digest('base64url'),
    url.searchParams.get('code_challenge'));
  assert.notEqual(exchange.fields.code_verifier, state);
  assert.equal(JSON.stringify(exchange).includes(exchange.fields.code_verifier), false);
  assert.equal(inspect(exchange).includes(exchange.fields.code), false);
});

test('wrong browser/backend session and modified state do not consume the genuine attempt', () => {
  const { gate, begin } = fixture();
  const { state } = begin();
  const changed = (state[0] === 'A' ? 'B' : 'A') + state.slice(1);
  assert.throws(() => gate.consume(OTHER, callback(state)), ERR('invalid-state'));
  assert.throws(() => gate.consume(OWNER, callback(changed)), ERR('invalid-state'));
  assert.equal(gate.consume(OWNER, callback(state)).status, 'exchange-required');
});

test('strict callback rejects scheme/host/port/path changes, fragments, duplicates and unknown parameters', () => {
  const { gate, begin } = fixture();
  const { state } = begin();
  const path = callback(state);
  for (const malformed of [
    path.replace('https:', 'http:'), path.replace('creator.example.org', 'evil.example.org'),
    path.replace('creator.example.org', 'creator.example.org:443'),
    path.replace('/oauth/kick', '/oauth/../oauth/kick'), path.replace('/oauth/kick', '/oauth/%6bick'),
    path.replace('/oauth/kick', '/oauth/kick-extra'), path + '#token', path + '&code=another',
    path + '&%73tate=other', path + '&unexpected=1', path.replace('opaque-code', '%ZZ'),
    path.replace('opaque-code', '%00'), path.replace('opaque-code', 'x+y'), path.replace('opaque-code', '<tag>'),
    REDIRECT + '?state=' + state + '&code=abc&error=access_denied', REDIRECT + '?state=' + state,
  ]) assert.throws(() => gate.consume(OWNER, malformed), ERR('invalid-callback'), malformed);
  assert.equal(gate.consume(OWNER, path).status, 'exchange-required');
});

test('stale, replayed, superseded, and revoked states never yield a second exchange', () => {
  const { gate, begin, move } = fixture({ stateTtlMs: 1000 });
  const initial = begin();
  move(1000);
  assert.throws(() => gate.consume(OWNER, callback(initial.state)), ERR('invalid-state'));
  const first = begin(), replacement = begin();
  assert.throws(() => gate.consume(OWNER, callback(first.state)), ERR('invalid-state'));
  assert.equal(gate.consume(OWNER, callback(replacement.state)).status, 'exchange-required');
  assert.throws(() => gate.consume(OWNER, callback(replacement.state)), ERR('invalid-state'));
  const third = begin();
  gate.revoke(OWNER);
  assert.throws(() => gate.consume(OWNER, callback(third.state)), ERR('invalid-state'));
});

test('provider cancellation consumes valid state without exposing description', () => {
  const { gate, begin } = fixture();
  const { state } = begin();
  const cancelled = REDIRECT + '?state=' + state + '&error=access_denied&error_description=private+message';
  assert.deepEqual(gate.consume(OWNER, cancelled), { status: 'denied' });
  assert.throws(() => gate.consume(OWNER, callback(state)), ERR('invalid-state'));
});

test('cross-session code replay and memory pressure fail closed; chat cannot request write scopes', () => {
  const { gate, begin, move } = fixture({ maxPending: 1, maxUsedCodes: 1, stateTtlMs: 1000 });
  const first = begin(OWNER, 'creator-chat');
  assert.equal(first.url.searchParams.get('scope'), 'user:read channel:read events:subscribe');
  assert.throws(() => begin(OTHER), ERR('state-capacity'));
  assert.throws(() => begin(OTHER, 'chat:write'), ERR('invalid-purpose'));
  assert.equal(gate.consume(OWNER, callback(first.state)).status, 'exchange-required');
  const sameCode = begin(OTHER);
  assert.throws(() => gate.consume(OTHER, callback(sameCode.state)), ERR('code-already-consumed'));
  const full = begin(OTHER);
  assert.throws(() => gate.consume(OTHER, callback(full.state, 'another-code')), ERR('code-capacity'));
  assert.throws(() => gate.consume(OTHER, callback(full.state, 'another-code')), ERR('invalid-state'));
  move(1000);
  gate.prune();
  assert.equal(gate.consume(OTHER, callback(begin(OTHER).state, 'another-code')).status, 'exchange-required');
});

test('private/local, noncanonical, or ambiguous callback config and clock rollback are refused', () => {
  for (const redirectUri of [
    'http://creator.example.org/oauth/kick', 'https://localhost/oauth/kick', 'https://127.0.0.1/oauth/kick',
    'https://creator.example.org/oauth/kick?source=app', 'https://Creator.example.org/oauth/kick',
    'https://creator.example.org/oauth//kick', 'https://user@creator.example.org/oauth/kick',
  ]) assert.throws(() => fixture({ redirectUri }), KickOAuthError);
  const { gate, begin, move } = fixture();
  begin();
  move(-1);
  assert.throws(() => gate.prune(), ERR('invalid-clock'));
});
