// LOCAL DEVELOPMENT ONLY. app.js imports this module only when the page is served from
// localhost / 127.0.0.1, so it never runs in production (where the CSP would also block the
// emulator hosts). It points Auth and the Database at the Firebase emulators and signs in with
// the Auth emulator's fake custom token — no password or key involved; real Firebase rejects it.
//
// ?dev=owner (default) → seeded data, ?dev=empty → an allowed user with no data,
// ?dev=denied → a user the dev rules refuse (the "access denied" state).

import { connectAuthEmulator, connectDatabaseEmulator, signInWithCustomToken } from './sdk.js';

const USERS = {
  owner: 'dev-owner-uid',
  empty: 'dev-empty-uid',
  denied: 'dev-stranger-uid',
};

function wantedUid() {
  const which = new URLSearchParams(location.search).get('dev');
  return USERS[which] || USERS.owner;
}

export function connect(auth, db) {
  connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
  connectDatabaseEmulator(db, '127.0.0.1', 9000);
}

export function isWanted(user) {
  return user.uid === wantedUid();
}

export function signIn(auth) {
  // The Auth emulator accepts a strict-JSON "custom token" and trusts its uid.
  return signInWithCustomToken(auth, JSON.stringify({ uid: wantedUid() }));
}
