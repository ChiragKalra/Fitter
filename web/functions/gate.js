'use strict';

/*
 * The Fitter web gate: every request to the site lands here (firebase.json rewrites "**" to this
 * function), and nothing but the sign-in page is served without a session cookie minted for the
 * owner's Google account. Kept free of Firebase imports so it can be tested with a fake auth.
 *
 * Flow:
 *   1. /login: a static page that signs in with Google (Firebase Auth popup).
 *   2. POST /session with the fresh ID token. It must belong to OWNER_EMAIL, be verified, come from
 *      Google sign-in, and be at most MAX_AUTH_AGE_S old. The reply sets an HttpOnly session
 *      cookie. `__session` is the only cookie name Firebase Hosting forwards to functions.
 *   3. Every other GET needs that cookie, re-verified (revocation included) on each request.
 *   4. POST /logout clears the cookie.
 *
 * Health data never passes through here. The dashboard reads it straight from the Realtime
 * Database, whose rules also require OWNER_EMAIL. The gate keeps the app itself (code, layout,
 * data paths) away from anyone else.
 */

const fs = require('fs');
const path = require('path');

const OWNER_EMAIL = 'arlakgarihc@gmail.com';
const SITE_ORIGIN = 'https://chalra-fitter.web.app';
const COOKIE = '__session';
const SESSION_MS = 5 * 24 * 60 * 60 * 1000;
/** How long a verified session is trusted without asking Auth again (revocation lag). */
const SESSION_CACHE_MS = 60 * 1000;
const MAX_AUTH_AGE_S = 5 * 60;
const CSRF_HEADER = 'x-fitter-csrf';

const SITE_DIR = path.join(__dirname, 'site');
const APP_DIR = path.join(SITE_DIR, 'app');
const LOGIN_DIR = path.join(SITE_DIR, 'login');

const TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
  '.webmanifest': 'application/manifest+json',
};

const DATABASE_HOST = 'fit-app-319912-default-rtdb.asia-southeast1.firebasedatabase.app';
// The database answers the first connection by moving the client to one of its regional servers
// (e.g. s-gke-apse1-nssi2-5.asia-southeast1.firebasedatabase.app), whose name isn't stable.
// Pinning connect-src to DATABASE_HOST alone blocked that move, and the SDK then took about two
// minutes of retries to get data.
const DATABASE_SERVERS = '*.asia-southeast1.firebasedatabase.app';

const FIREBASE_CONNECT = [
  'https://identitytoolkit.googleapis.com',
  'https://securetoken.googleapis.com',
  'https://www.googleapis.com',
];

/** The app reads the database; the login page only talks to Auth and to this origin. */
function csp(page) {
  const connect = ["'self'", ...FIREBASE_CONNECT];
  const script = ["'self'", 'https://www.gstatic.com'];
  if (page === 'app') {
    connect.push(`https://${DATABASE_SERVERS}`, `wss://${DATABASE_SERVERS}`);
    // The database SDK falls back to long-polling, which loads scripts, when WebSockets are blocked.
    script.push(`https://${DATABASE_HOST}`);
  } else {
    // Firebase Auth loads gapi for the sign-in popup's iframe channel.
    script.push('https://apis.google.com');
  }
  return [
    "default-src 'none'",
    `script-src ${script.join(' ')}`,
    "style-src 'self'",
    "img-src 'self' data:",
    "font-src 'self'",
    `connect-src ${connect.join(' ')}`,
    'frame-src https://fit-app-319912.firebaseapp.com',
    "manifest-src 'self'",
    "base-uri 'none'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ].join('; ');
}

function baseHeaders() {
  return {
    'Cache-Control': 'private, no-store, max-age=0',
    'Strict-Transport-Security': 'max-age=63072000; includeSubDomains; preload',
    'X-Content-Type-Options': 'nosniff',
    'X-Frame-Options': 'DENY',
    'Referrer-Policy': 'strict-origin',
    'Cross-Origin-Resource-Policy': 'same-origin',
    'Permissions-Policy': 'camera=(), microphone=(), geolocation=(), payment=(), usb=(), browsing-topics=()',
    'X-Robots-Tag': 'noindex, nofollow, noarchive, nosnippet',
  };
}

/** Resolves a URL path to a file inside [dir], or null. No traversal, no dotfiles, known types only. */
function resolveFile(dir, urlPath) {
  let p;
  try {
    p = decodeURIComponent(urlPath);
  } catch (_) {
    return null;
  }
  if (p.includes('\0') || p.includes('\\')) return null;
  if (p === '' || p.endsWith('/')) p += 'index.html';
  const parts = p.split('/').filter(Boolean);
  if (parts.some((s) => s === '..' || s === '.' || s.startsWith('.'))) return null;
  const file = path.join(dir, ...parts);
  if (!file.startsWith(dir + path.sep)) return null;
  if (!TYPES[path.extname(file)]) return null;
  try {
    if (!fs.statSync(file).isFile()) return null;
  } catch (_) {
    return null;
  }
  return file;
}

function readCookie(header, name) {
  if (!header) return null;
  for (const part of header.split(';')) {
    const i = part.indexOf('=');
    if (i < 0) continue;
    if (part.slice(0, i).trim() === name) return part.slice(i + 1).trim() || null;
  }
  return null;
}

/** Why a decoded token or session may not open the site, or null if it may. */
function ownerProblem(claims, { requireFreshSignIn }) {
  if (!claims) return 'no token';
  if (claims.email !== OWNER_EMAIL) return 'not the owner';
  if (claims.email_verified !== true) return 'email not verified';
  if (!claims.firebase || claims.firebase.sign_in_provider !== 'google.com') return 'not a Google sign-in';
  if (requireFreshSignIn) {
    const age = Math.floor(Date.now() / 1000) - Number(claims.auth_time || 0);
    if (!(age >= 0 && age <= MAX_AUTH_AGE_S)) return 'sign-in too old';
  }
  return null;
}

/** A state-changing request must come from this site: same Origin, plus a header no form can set. */
function sameSite(req) {
  return req.get('origin') === SITE_ORIGIN && req.get(CSRF_HEADER) === '1';
}

function send(res, status, headers, body) {
  res.status(status);
  for (const [k, v] of Object.entries(headers)) res.set(k, v);
  res.send(body);
}

function sendFile(req, res, file, page) {
  const headers = {
    ...baseHeaders(),
    'Content-Type': TYPES[path.extname(file)],
    'Content-Security-Policy': csp(page),
    // Firebase Auth's popup polls window.closed on the popup; same-origin would break that.
    'Cross-Origin-Opener-Policy': page === 'login' ? 'same-origin-allow-popups' : 'same-origin',
  };
  send(res, 200, headers, req.method === 'HEAD' ? '' : fs.readFileSync(file));
}

function redirect(res, to) {
  send(res, 302, { ...baseHeaders(), Location: to }, '');
}

function plain(res, status, text) {
  send(res, status, { ...baseHeaders(), 'Content-Type': 'text/plain; charset=utf-8' }, text);
}

function sessionCookie(value, maxAgeMs) {
  const maxAge = Math.floor(maxAgeMs / 1000);
  return `${COOKIE}=${value}; Max-Age=${maxAge}; Path=/; HttpOnly; Secure; SameSite=Strict`;
}

/**
 * [auth] is the slice of firebase-admin's Auth the gate uses: verifyIdToken(token, checkRevoked),
 * createSessionCookie(token, {expiresIn}), verifySessionCookie(cookie, checkRevoked).
 * [log] gets (level, message, fields).
 */
function createGate(auth, log = () => {}) {
  // A page load fetches ~15 files, and a revocation-checked verify costs ~300 ms each. Only
  // sessions that passed are cached, briefly, and only in this instance's memory.
  const verified = new Map();

  async function sessionClaims(req) {
    const cookie = readCookie(req.get('cookie'), COOKIE);
    if (!cookie) return null;
    const now = Date.now();
    const hit = verified.get(cookie);
    if (hit && hit.until > now && hit.claims.exp * 1000 > now) return hit.claims;
    try {
      const claims = await auth.verifySessionCookie(cookie, true);
      if (ownerProblem(claims, { requireFreshSignIn: false })) return null;
      if (verified.size > 20) verified.clear();
      verified.set(cookie, { claims, until: now + SESSION_CACHE_MS });
      return claims;
    } catch (_) {
      verified.delete(cookie);
      return null;
    }
  }

  return async function gate(req, res) {
    const method = req.method;
    const urlPath = (req.path || '/').replace(/\/{2,}/g, '/');

    if (urlPath === '/robots.txt' && (method === 'GET' || method === 'HEAD')) {
      return plain(res, 200, 'User-agent: *\nDisallow: /\n');
    }

    if (urlPath === '/session') {
      if (method !== 'POST') return plain(res, 405, 'Method not allowed');
      if (!sameSite(req)) return plain(res, 403, 'Forbidden');
      const idToken = req.body && typeof req.body.idToken === 'string' ? req.body.idToken : null;
      if (!idToken || idToken.length > 4096) return plain(res, 400, 'Bad request');
      let claims;
      try {
        claims = await auth.verifyIdToken(idToken, true);
      } catch (_) {
        return plain(res, 401, 'Sign-in failed');
      }
      const problem = ownerProblem(claims, { requireFreshSignIn: true });
      if (problem) {
        log('warn', 'Refused a session', { problem, email: claims.email || null, uid: claims.uid });
        return plain(res, 403, 'This account is not allowed');
      }
      let cookie;
      try {
        cookie = await auth.createSessionCookie(idToken, { expiresIn: SESSION_MS });
      } catch (e) {
        log('error', 'Could not create a session cookie', { message: e && e.message });
        return plain(res, 500, 'Sign-in failed');
      }
      log('info', 'Session started', { uid: claims.uid });
      return send(res, 204, { ...baseHeaders(), 'Set-Cookie': sessionCookie(cookie, SESSION_MS) }, '');
    }

    if (urlPath === '/logout') {
      if (method !== 'POST') return plain(res, 405, 'Method not allowed');
      if (!sameSite(req)) return plain(res, 403, 'Forbidden');
      // Clearing the cookie is enough to end this session. revokeRefreshTokens would also sign the
      // owner out of the Android app, which shares the account.
      return send(res, 204, { ...baseHeaders(), 'Set-Cookie': sessionCookie('', 0) }, '');
    }

    if (method !== 'GET' && method !== 'HEAD') return plain(res, 405, 'Method not allowed');

    if (urlPath === '/login' || urlPath.startsWith('/login/')) {
      if (urlPath === '/login' || urlPath === '/login/') {
        if (await sessionClaims(req)) return redirect(res, '/');
        const file = resolveFile(LOGIN_DIR, '/');
        return file ? sendFile(req, res, file, 'login') : plain(res, 404, 'Not found');
      }
      const file = resolveFile(LOGIN_DIR, urlPath.slice('/login'.length));
      return file ? sendFile(req, res, file, 'login') : plain(res, 404, 'Not found');
    }

    if (!(await sessionClaims(req))) return redirect(res, '/login');
    const file = resolveFile(APP_DIR, urlPath);
    return file ? sendFile(req, res, file, 'app') : plain(res, 404, 'Not found');
  };
}

module.exports = {
  createGate,
  OWNER_EMAIL,
  SITE_ORIGIN,
  // For tests.
  _internal: { resolveFile, readCookie, ownerProblem, csp, APP_DIR, LOGIN_DIR, MAX_AUTH_AGE_S },
};
