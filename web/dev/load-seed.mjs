#!/usr/bin/env node
// Loads web/dev/seed.json into the local Database emulator and creates the dev Auth users.
// Talks ONLY to 127.0.0.1 emulators ("Bearer owner" is the emulator's admin token and means
// nothing to real Firebase). Run after `firebase emulators:start --config web/dev/firebase.emulator.json --project demo-fitter`.
//
//   node web/dev/load-seed.mjs          # seed data + users
//   node web/dev/load-seed.mjs --empty  # users only, empty database (the "nothing synced yet" state)

import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const PROJECT = 'demo-fitter';
const NS = 'fit-app-319912-default-rtdb'; // namespace the app derives from config.databaseURL
const DB = `http://127.0.0.1:9000`;
const AUTH = `http://127.0.0.1:9099`;
const ADMIN = { Authorization: 'Bearer owner', 'Content-Type': 'application/json' };

// dev.js signs in as one of these by uid (?dev=owner|empty|denied).
const USERS = [
  { localId: 'dev-owner-uid', email: 'dev-owner@fitter.test', displayName: 'Dev Owner' },
  { localId: 'dev-empty-uid', email: 'dev-empty@fitter.test', displayName: 'Dev Empty' },
  { localId: 'dev-stranger-uid', email: 'stranger@fitter.test', displayName: 'Not Allowed' },
];

const empty = process.argv.includes('--empty');
const here = dirname(fileURLToPath(import.meta.url));

async function must(res, what) {
  if (!res.ok) throw new Error(`${what}: HTTP ${res.status} ${await res.text()}`);
  return res;
}

// Users (ignore "already exists").
for (const u of USERS) {
  const res = await fetch(`${AUTH}/identitytoolkit.googleapis.com/v1/projects/${PROJECT}/accounts`, {
    method: 'POST',
    headers: ADMIN,
    body: JSON.stringify({ ...u, emailVerified: true }),
  });
  if (!res.ok) {
    const text = await res.text();
    if (!/DUPLICATE_LOCAL_ID|EMAIL_EXISTS/.test(text)) throw new Error(`create ${u.localId}: ${text}`);
  }
}
console.log(`auth: ${USERS.map((u) => u.localId).join(', ')}`);

// Data: replace the whole namespace.
const body = empty ? '{}' : readFileSync(join(here, 'seed.json'), 'utf8');
await must(await fetch(`${DB}/.json?ns=${NS}`, { method: 'PUT', headers: ADMIN, body }), 'load seed');
console.log(empty ? 'database: emptied' : `database: loaded seed.json into ns=${NS}`);
