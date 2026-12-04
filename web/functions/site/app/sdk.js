// The ONE place the Firebase JS SDK version is pinned. Every other module imports from here.
// Modular SDK, loaded as ES modules from gstatic (allowed by the CSP's script-src).
export { initializeApp } from 'https://www.gstatic.com/firebasejs/12.19.0/firebase-app.js';
export {
  initializeAuth,
  indexedDBLocalPersistence,
  browserLocalPersistence,
  onAuthStateChanged,
  signOut,
  signInWithCustomToken,
  connectAuthEmulator,
} from 'https://www.gstatic.com/firebasejs/12.19.0/firebase-auth.js';
export {
  getDatabase,
  connectDatabaseEmulator,
  ref,
  get,
  query,
  orderByKey,
  startAt,
  endAt,
} from 'https://www.gstatic.com/firebasejs/12.19.0/firebase-database.js';
