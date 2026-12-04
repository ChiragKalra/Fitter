// Fitter web — a read-only shadow of the Android app, from its Firebase Realtime Database copy.
//
// The server-side gate only serves this page to the signed-in owner. Here we pick up the Firebase
// Auth session that /login persisted on this origin, and read /fitter/{uid} with it.

import {
  initializeApp, initializeAuth, indexedDBLocalPersistence, browserLocalPersistence,
  onAuthStateChanged, signOut, getDatabase,
} from './sdk.js';
import { firebaseConfig } from './config.js';
import { h, s, mount } from './dom.js';
import { AccessDenied, initData, loadBase, onDenied, resetCache } from './data.js';
import { isDayKey, setZone, todayKey } from './format.js';
import { errorCard, loading } from './views/common.js';
import { renderCoach } from './views/coach.js';
import { renderJournal } from './views/journal.js';
import { renderDashboard } from './views/dashboard.js';
import { renderHealth } from './views/health.js';
import { renderSync } from './views/sync.js';

// Local development only: emulators and a fake sign-in. A hostname check and nothing else, so it
// cannot be switched on from a URL, a cookie or storage in production.
const DEV = location.hostname === 'localhost' || location.hostname === '127.0.0.1';

const app = initializeApp(firebaseConfig);
// Same persistence order as getAuth() on /login, without the popup resolver (no iframe needed here).
const auth = initializeAuth(app, { persistence: [indexedDBLocalPersistence, browserLocalPersistence] });
const db = getDatabase(app, firebaseConfig.databaseURL);
const dev = DEV ? await import('./dev.js') : null;
if (dev) dev.connect(auth, db);

const VIEWS = {
  dashboard: { title: 'Dashboard', render: renderDashboard, icon: 'dashboard' },
  journal: { title: 'Journal', render: renderJournal, icon: 'journal', daily: true },
  coach: { title: 'Coach', render: renderCoach, icon: 'coach' },
  health: { title: 'Health', render: renderHealth, icon: 'health', daily: true },
  sync: { title: 'Sync', render: renderSync, icon: 'sync' },
};
const TAB_ORDER = ['dashboard', 'journal', 'coach', 'health', 'sync'];

const el = {
  main: document.getElementById('main'),
  title: document.getElementById('view-title'),
  side: document.getElementById('side-nav'),
  bottom: document.getElementById('bottom-nav'),
  account: document.getElementById('account'),
};

let state = { user: null, base: null, started: false, denied: false, signingOut: false };

// ---- auth ----

async function endServerSession() {
  try {
    await fetch('/logout', { method: 'POST', headers: { 'X-Fitter-CSRF': '1' }, credentials: 'same-origin' });
  } catch (_) {
    // Offline or no gate (local dev): nothing else to clear.
  }
}

async function doSignOut() {
  state.signingOut = true;
  await endServerSession();
  try {
    await signOut(auth);
  } catch (_) {
    // Signing out of a session that is already gone is fine.
  }
  if (dev) {
    mount(el.main, h('section', { class: 'card' }, h('h2', null, 'Signed out (dev mode)'), h('p', null, 'Reload the page to sign in to the Auth emulator again.')));
    return;
  }
  location.replace('/login');
}

onAuthStateChanged(auth, async (user) => {
  if (state.signingOut) return;
  if (!user) {
    if (dev) {
      try {
        await dev.signIn(auth);
      } catch (e) {
        mount(el.main, h('section', { class: 'card error' }, h('h2', null, 'Dev sign-in failed'), h('p', null, 'Start the emulators and load the seed: see web/dev/README.md.')));
      }
      return;
    }
    // A gate cookie without a Firebase session would bounce /login straight back here, so end
    // the server session first; /login then asks for a fresh Google sign-in.
    state.signingOut = true;
    await endServerSession();
    location.replace('/login');
    return;
  }
  if (dev && !dev.isWanted(user)) {
    await signOut(auth);
    return;
  }
  if (state.started && state.user && state.user.uid !== user.uid) {
    location.reload();
    return;
  }
  if (!state.started) start(user);
});

// ---- shell ----

function icon(name) {
  const paths = {
    dashboard: ['M4 4h7v7H4z', 'M13 4h7v4h-7z', 'M13 10h7v10h-7z', 'M4 13h7v7H4z'],
    journal: ['M6 3h11a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6z', 'M6 3v18', 'M10 8h6', 'M10 12h6'],
    coach: ['M12 3c1 3.5 5 5.5 5 10a5 5 0 0 1-10 0c0-2.2 1.2-3.6 2.4-4.6.3 1.6 1 2.6 2.1 3.1C11 9 11 6 12 3z'],
    health: ['M3 12h4l2-5 4 10 2-5h6'],
    sync: ['M20 11a8 8 0 0 0-14.3-4.9L4 8', 'M4 4v4h4', 'M4 13a8 8 0 0 0 14.3 4.9L20 16', 'M20 20v-4h-4'],
    menu: ['M4 7h16', 'M4 12h16', 'M4 17h16'],
  };
  return s('svg', { viewBox: '0 0 24 24', width: 22, height: 22, class: 'icon', 'aria-hidden': 'true' }, (paths[name] || []).map((d) => s('path', { d, class: 'icon-stroke' })));
}

function buildNav() {
  const link = (key) => {
    const v = VIEWS[key];
    return h('a', { href: `#/${key}`, class: `nav-link nav-${key}`, 'data-view': key }, icon(v.icon), h('span', { class: 'nav-label' }, v.title));
  };
  mount(el.side, h('div', { class: 'brand' }, h('span', { class: 'brand-mark', 'aria-hidden': 'true' }, '🔥'), 'Fitter'), TAB_ORDER.map(link));
  mount(el.bottom, TAB_ORDER.filter((k) => k !== 'sync').map(link));
}

function buildAccount(user) {
  const email = user.email || user.uid;
  const panel = h('div', { class: 'menu', id: 'account-menu', role: 'menu', hidden: true },
    h('div', { class: 'menu-who' }, h('div', { class: 'muted small' }, 'Signed in as'), h('div', { class: 'menu-email' }, email)),
    h('a', { href: '#/sync', class: 'menu-item', role: 'menuitem' }, 'Sync details'),
    h('button', { type: 'button', class: 'menu-item', role: 'menuitem', on: { click: doSignOut } }, 'Sign out'));
  const button = h('button', {
    type: 'button', class: 'account-btn', 'aria-haspopup': 'menu', 'aria-expanded': 'false', 'aria-controls': 'account-menu', 'aria-label': `Account: ${email}`,
  }, h('span', { class: 'avatar', 'aria-hidden': 'true' }, (email.charAt(0) || '?').toUpperCase()), h('span', { class: 'account-email' }, email));
  const setOpen = (open) => {
    panel.hidden = !open;
    button.setAttribute('aria-expanded', String(open));
    if (open) panel.querySelector('.menu-item').focus();
  };
  button.addEventListener('click', () => setOpen(panel.hidden));
  document.addEventListener('click', (e) => {
    if (!panel.hidden && !el.account.contains(e.target)) setOpen(false);
  });
  el.account.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && !panel.hidden) {
      setOpen(false);
      button.focus();
    }
  });
  panel.addEventListener('click', (e) => {
    if (e.target.closest('.menu-item')) setOpen(false);
  });
  mount(el.account, button, panel);
}

// ---- routing ----

function parseRoute() {
  const parts = location.hash.replace(/^#\/?/, '').split('/').filter(Boolean);
  const view = VIEWS[parts[0]] ? parts[0] : 'coach';
  let date = null;
  if (VIEWS[view].daily) {
    const today = todayKey();
    date = isDayKey(parts[1]) && parts[1] <= today ? parts[1] : today;
    if (parts[1] !== date) {
      history.replaceState(null, '', `#/${view}/${date}`);
    }
  } else if (parts[0] !== view || parts.length > 1) {
    history.replaceState(null, '', `#/${view}`);
  }
  return { view, date };
}

let firstRender = true;
function route() {
  if (!state.base || state.denied) return;
  const { view, date } = parseRoute();
  const v = VIEWS[view];
  document.title = `${v.title} · Fitter`;
  el.title.textContent = v.title;
  for (const a of document.querySelectorAll('.nav-link')) {
    if (a.dataset.view === view) a.setAttribute('aria-current', 'page');
    else a.removeAttribute('aria-current');
  }
  // Keep the day when switching between the two per-day tabs.
  for (const a of document.querySelectorAll('.nav-journal, .nav-health')) {
    a.setAttribute('href', `#/${a.dataset.view}${date ? `/${date}` : ''}`);
  }
  const container = h('div', { class: `view view-${view}` });
  mount(el.main, container);
  v.render(container, { base: state.base, date, user: state.user, reload });
  if (!firstRender) {
    window.scrollTo(0, 0);
    el.main.focus({ preventScroll: true });
  }
  firstRender = false;
}

async function reload() {
  resetCache();
  await loadAll();
}

async function loadAll() {
  mount(el.main, loading());
  let base;
  try {
    base = await loadBase();
  } catch (e) {
    if (!(e instanceof AccessDenied)) mount(el.main, errorCard(e, loadAll));
    return;
  }
  if (base.meta && typeof base.meta.timezone === 'string') setZone(base.meta.timezone);
  state.base = base;
  route();
}

function showDenied() {
  state.denied = true;
  document.body.classList.add('denied');
  el.title.textContent = 'Access denied';
  mount(el.main, h('section', { class: 'card error', role: 'alert' },
    h('h2', null, 'Access denied — this account isn’t allowed'),
    h('p', null, 'Signed in as ', h('strong', null, (state.user && (state.user.email || state.user.uid)) || 'unknown'), '. The database refused to share this data with it.'),
    h('button', { type: 'button', class: 'btn', on: { click: doSignOut } }, 'Sign out')));
}

function start(user) {
  state.started = true;
  state.user = user;
  initData(db, user.uid);
  onDenied(showDenied);
  buildNav();
  buildAccount(user);
  document.body.classList.add('ready');
  window.addEventListener('hashchange', route);
  loadAll();
}
