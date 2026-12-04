import { initializeApp } from './sdk.js';
import {
  getAuth, GoogleAuthProvider, signInWithPopup, signOut, onAuthStateChanged,
} from './sdk-auth.js';
import { firebaseConfig } from './config.js';

// The server checks all of this again; the check here only saves a round trip.
const OWNER_EMAIL = 'arlakgarihc@gmail.com';

const auth = getAuth(initializeApp(firebaseConfig));
const button = document.getElementById('signin');
const status = document.getElementById('status');

function say(text, isError = false) {
  status.textContent = text;
  status.classList.toggle('error', isError);
}

async function startSession(user) {
  const idToken = await user.getIdToken(true);
  const res = await fetch('/session', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'Content-Type': 'application/json', 'X-Fitter-CSRF': '1' },
    body: JSON.stringify({ idToken }),
  });
  if (res.status === 204) {
    location.replace('/');
    return;
  }
  await signOut(auth);
  say(res.status === 403 ? 'This account is not allowed.' : 'Sign-in failed. Try again.', true);
  button.disabled = false;
}

button.addEventListener('click', async () => {
  button.disabled = true;
  say('Signing in…');
  try {
    const provider = new GoogleAuthProvider();
    provider.setCustomParameters({ prompt: 'select_account', login_hint: OWNER_EMAIL });
    const { user } = await signInWithPopup(auth, provider);
    if (user.email !== OWNER_EMAIL || !user.emailVerified) {
      await signOut(auth);
      say('This account is not allowed.', true);
      button.disabled = false;
      return;
    }
    await startSession(user);
  } catch (e) {
    const cancelled = e && (e.code === 'auth/popup-closed-by-user' || e.code === 'auth/cancelled-popup-request');
    say(cancelled ? '' : 'Sign-in failed. Try again.', !cancelled);
    button.disabled = false;
  }
});

// Arriving here with a Firebase session but no cookie (expired or cleared) needs a fresh Google
// sign-in anyway, since the server only accepts sign-ins from the last few minutes.
onAuthStateChanged(auth, () => { button.disabled = false; }, () => { button.disabled = false; });
