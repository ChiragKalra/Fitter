'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const path = require('path');
const { createGate, OWNER_EMAIL, SITE_ORIGIN, _internal } = require('../gate');

const now = () => Math.floor(Date.now() / 1000);
const owner = (extra = {}) => ({
  uid: 'u1', email: OWNER_EMAIL, email_verified: true,
  firebase: { sign_in_provider: 'google.com' }, auth_time: now(), exp: now() + 3600, ...extra,
});

function fakeAuth({ idClaims = owner(), sessionClaims = owner(), idThrows = false, sessionThrows = false } = {}) {
  return {
    calls: [],
    async verifyIdToken(t, checkRevoked) { this.calls.push(['verifyIdToken', t, checkRevoked]); if (idThrows) throw new Error('bad'); return idClaims; },
    async createSessionCookie(t, opts) { this.calls.push(['createSessionCookie', t, opts]); return 'COOKIE123'; },
    async verifySessionCookie(c, checkRevoked) { this.calls.push(['verifySessionCookie', c, checkRevoked]); if (sessionThrows || c !== 'COOKIE123') throw new Error('bad'); return sessionClaims; },
  };
}

function req({ method = 'GET', path: p = '/', headers = {}, body } = {}) {
  const h = Object.fromEntries(Object.entries(headers).map(([k, v]) => [k.toLowerCase(), v]));
  return { method, path: p, body, get: (n) => h[n.toLowerCase()] };
}

function res() {
  const r = { statusCode: 0, headers: {}, body: undefined };
  r.status = (s) => { r.statusCode = s; return r; };
  r.set = (k, v) => { r.headers[k.toLowerCase()] = v; return r; };
  r.send = (b) => { r.body = b; return r; };
  return r;
}

const post = (p, extra = {}) => req({
  method: 'POST', path: p,
  headers: { origin: SITE_ORIGIN, 'x-fitter-csrf': '1', ...(extra.headers || {}) },
  body: extra.body,
});
const withCookie = (p) => req({ path: p, headers: { cookie: 'other=1; __session=COOKIE123' } });

async function run(gate, r) { const out = res(); await gate(r, out); return out; }

// A throwaway app file so the tests don't depend on the real dashboard being present.
const probe = path.join(_internal.APP_DIR, '__gate_test_probe.js');
test.before(() => { fs.mkdirSync(_internal.APP_DIR, { recursive: true }); fs.writeFileSync(probe, 'export {};'); });
test.after(() => fs.rmSync(probe, { force: true }));

test('the app is never served without a session', async () => {
  const gate = createGate(fakeAuth());
  for (const p of ['/', '/__gate_test_probe.js', '/index.html', '/anything']) {
    const out = await run(gate, req({ path: p }));
    assert.strictEqual(out.statusCode, 302, p);
    assert.strictEqual(out.headers.location, '/login');
    assert.strictEqual(out.body, '');
  }
});

test('a valid owner session serves app files with a strict CSP and no caching', async () => {
  const gate = createGate(fakeAuth());
  const out = await run(gate, withCookie('/__gate_test_probe.js'));
  assert.strictEqual(out.statusCode, 200);
  assert.match(out.headers['content-type'], /javascript/);
  assert.match(out.headers['cache-control'], /no-store/);
  assert.match(out.headers['content-security-policy'], /frame-ancestors 'none'/);
  const policy = out.headers['content-security-policy'];
  assert.ok(policy.includes('connect-src') && /connect-src[^;]*wss:\/\/\*\.asia-southeast1\.firebasedatabase\.app/.test(policy), 'regional database servers reachable');
  assert.match(policy, /script-src 'self' https:\/\/www\.gstatic\.com https:\/\/fit-app-319912-default-rtdb\.asia-southeast1\.firebasedatabase\.app;/, 'scripts stay pinned');
  assert.strictEqual(out.headers['x-frame-options'], 'DENY');
});

test('a session for anyone else is treated as no session', async () => {
  for (const claims of [
    owner({ email: 'someone@gmail.com' }),
    owner({ email_verified: false }),
    owner({ firebase: { sign_in_provider: 'password' } }),
    owner({ email: OWNER_EMAIL.toUpperCase() }),
  ]) {
    const out = await run(createGate(fakeAuth({ sessionClaims: claims })), withCookie('/__gate_test_probe.js'));
    assert.strictEqual(out.statusCode, 302);
  }
  const revoked = await run(createGate(fakeAuth({ sessionThrows: true })), withCookie('/'));
  assert.strictEqual(revoked.statusCode, 302);
});

test('session cookies are verified with revocation checks, then cached briefly', async () => {
  const auth = fakeAuth();
  const gate = createGate(auth);
  await run(gate, withCookie('/__gate_test_probe.js'));
  await run(gate, withCookie('/__gate_test_probe.js'));
  assert.deepStrictEqual(auth.calls, [['verifySessionCookie', 'COOKIE123', true]]);
});

test('a session that fails verification is not cached', async () => {
  const auth = fakeAuth({ sessionClaims: owner({ email: 'someone@gmail.com' }) });
  const gate = createGate(auth);
  await run(gate, withCookie('/'));
  await run(gate, withCookie('/'));
  assert.strictEqual(auth.calls.length, 2);
});

test('POST /session mints an HttpOnly, Secure, SameSite=Strict cookie for the owner', async () => {
  const auth = fakeAuth();
  const out = await run(createGate(auth), post('/session', { body: { idToken: 'tok' } }));
  assert.strictEqual(out.statusCode, 204);
  const c = out.headers['set-cookie'];
  assert.match(c, /^__session=COOKIE123;/);
  for (const flag of ['HttpOnly', 'Secure', 'SameSite=Strict', 'Path=/']) assert.ok(c.includes(flag), flag);
  assert.deepStrictEqual(auth.calls[0], ['verifyIdToken', 'tok', true]);
});

test('POST /session refuses other accounts and stale sign-ins', async () => {
  const cases = [
    owner({ email: 'someone@gmail.com' }),
    owner({ email_verified: false }),
    owner({ firebase: { sign_in_provider: 'anonymous' } }),
    owner({ auth_time: now() - _internal.MAX_AUTH_AGE_S - 5 }),
    owner({ auth_time: now() + 600 }),
    owner({ auth_time: undefined }),
  ];
  for (const claims of cases) {
    const auth = fakeAuth({ idClaims: claims });
    const out = await run(createGate(auth), post('/session', { body: { idToken: 'tok' } }));
    assert.strictEqual(out.statusCode, 403);
    assert.strictEqual(out.headers['set-cookie'], undefined);
    assert.ok(!auth.calls.some((c) => c[0] === 'createSessionCookie'));
  }
  const bad = await run(createGate(fakeAuth({ idThrows: true })), post('/session', { body: { idToken: 'tok' } }));
  assert.strictEqual(bad.statusCode, 401);
});

test('state-changing requests need the site Origin and the CSRF header', async () => {
  const gate = createGate(fakeAuth());
  for (const headers of [
    { origin: 'https://evil.example', 'x-fitter-csrf': '1' },
    { origin: SITE_ORIGIN },
    {},
  ]) {
    for (const p of ['/session', '/logout']) {
      const out = await run(gate, req({ method: 'POST', path: p, headers, body: { idToken: 'tok' } }));
      assert.strictEqual(out.statusCode, 403, `${p} ${JSON.stringify(headers)}`);
    }
  }
  const get = await run(gate, req({ path: '/session' }));
  assert.strictEqual(get.statusCode, 405);
});

test('malformed session requests are rejected before any token check', async () => {
  const auth = fakeAuth();
  for (const body of [undefined, {}, { idToken: 5 }, { idToken: 'x'.repeat(5000) }]) {
    const out = await run(createGate(auth), post('/session', { body }));
    assert.strictEqual(out.statusCode, 400);
  }
  assert.strictEqual(auth.calls.length, 0);
});

test('logout clears the cookie', async () => {
  const out = await run(createGate(fakeAuth()), post('/logout'));
  assert.strictEqual(out.statusCode, 204);
  assert.match(out.headers['set-cookie'], /^__session=; Max-Age=0;/);
});

test('only GET and HEAD reach files', async () => {
  const gate = createGate(fakeAuth());
  for (const method of ['PUT', 'DELETE', 'PATCH', 'OPTIONS']) {
    const out = await run(gate, req({ method, path: '/', headers: { cookie: '__session=COOKIE123' } }));
    assert.strictEqual(out.statusCode, 405);
  }
});

test('paths cannot escape the site folders or reach dotfiles or unknown types', () => {
  const { resolveFile, APP_DIR } = _internal;
  for (const p of [
    '/../index.js', '/..%2Findex.js', '/%2e%2e/gate.js', '/../login/login.js', '/.env',
    '/x/../../gate.js', '/%00.js', '/a\\..\\gate.js', '/__gate_test_probe.js.map', '/%E0%A4%A',
    '/../../package.json',
  ]) {
    assert.strictEqual(resolveFile(APP_DIR, p), null, p);
  }
  assert.strictEqual(resolveFile(APP_DIR, '/__gate_test_probe.js'), probe);
});

test('the login page is public, but an owner with a session is sent to the app', async () => {
  const gate = createGate(fakeAuth());
  const anon = await run(gate, req({ path: '/login' }));
  assert.strictEqual(anon.statusCode, 200);
  assert.match(anon.headers['content-security-policy'], /script-src 'self' https:\/\/www\.gstatic\.com/);
  assert.ok(!anon.headers['content-security-policy'].includes('firebasedatabase'), 'login page cannot reach the database');
  assert.strictEqual(anon.headers['cross-origin-opener-policy'], 'same-origin-allow-popups');
  const asset = await run(gate, req({ path: '/login/login.js' }));
  assert.strictEqual(asset.statusCode, 200);
  const signedIn = await run(gate, withCookie('/login'));
  assert.strictEqual(signedIn.statusCode, 302);
  assert.strictEqual(signedIn.headers.location, '/');
});

test('robots are told to stay out', async () => {
  const out = await run(createGate(fakeAuth()), req({ path: '/robots.txt' }));
  assert.strictEqual(out.body, 'User-agent: *\nDisallow: /\n');
  assert.match(out.headers['x-robots-tag'], /noindex/);
});
