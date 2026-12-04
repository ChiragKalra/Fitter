#!/usr/bin/env node
// Local static server for web/functions/site/app with the production gate's Content-Security-Policy,
// so CSP violations (inline styles/scripts, stray hosts) show up during development.
// The only difference from production: connect-src also allows the local emulators.
//
//   node web/dev/serve.mjs [port]     # default 8080, binds 127.0.0.1 only

import { createServer } from 'node:http';
import { readFile, stat } from 'node:fs/promises';
import { dirname, extname, join, normalize, sep } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', 'functions', 'site', 'app');
const PORT = Number(process.argv[2] || 8080);
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.svg': 'image/svg+xml', '.png': 'image/png', '.ico': 'image/x-icon', '.webmanifest': 'application/manifest+json' };

const CSP = [
  "default-src 'none'",
  "script-src 'self' https://www.gstatic.com https://apis.google.com",
  "style-src 'self'",
  "img-src 'self' data:",
  "font-src 'self'",
  "connect-src 'self' https://identitytoolkit.googleapis.com https://securetoken.googleapis.com https://www.googleapis.com https://*.firebasedatabase.app wss://*.firebasedatabase.app"
    + ' http://127.0.0.1:9099 http://127.0.0.1:9000 ws://127.0.0.1:9000', // dev only: emulators
  'frame-src https://fit-app-319912.firebaseapp.com',
  "manifest-src 'self'",
  "base-uri 'none'",
  "form-action 'self'",
  "frame-ancestors 'none'",
].join('; ');

createServer(async (req, res) => {
  const url = new URL(req.url, 'http://x');
  let p = decodeURIComponent(url.pathname);
  if (p.endsWith('/')) p += 'index.html';
  const file = normalize(join(ROOT, p));
  const type = TYPES[extname(file)];
  if (!file.startsWith(ROOT + sep) || !type || p.split('/').some((s) => s.startsWith('.'))) {
    res.writeHead(404).end('Not found');
    return;
  }
  try {
    if (!(await stat(file)).isFile()) throw new Error();
    const body = await readFile(file);
    res.writeHead(200, { 'Content-Type': type, 'Content-Security-Policy': CSP, 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' });
    res.end(body);
  } catch (_) {
    res.writeHead(404).end('Not found');
  }
}).listen(PORT, '127.0.0.1', () => console.log(`serving ${ROOT} with production CSP on http://127.0.0.1:${PORT}/`));
