// Read-only access to /fitter/{uid}. This module only ever calls get(); there is no set, update,
// push or remove anywhere in the app.
//
// Reads are cached in memory for the session (never in localStorage). Day data is fetched by the
// narrowest path a view needs (e.g. days/{d}/journal/totals), because a whole day node carries the
// hourly per-source Health Connect archive (~20 KB) that most views don't use.

import { ref, get, query, orderByKey, startAt, endAt } from './sdk.js';
import { isDayKey } from './format.js';

let db = null;
let root = null;
const cache = new Map();

export class AccessDenied extends Error {
  constructor() {
    super('Access denied');
    this.name = 'AccessDenied';
  }
}

const deniedListeners = new Set();
export const onDenied = (fn) => deniedListeners.add(fn);

function isDenied(e) {
  const text = String((e && (e.code || '')) + ' ' + (e && e.message ? e.message : ''));
  return /permission[_ ]denied/i.test(text);
}

export function initData(database, uid) {
  if (typeof uid !== 'string' || !/^[A-Za-z0-9_-]{1,128}$/.test(uid)) throw new Error('bad uid');
  db = database;
  root = `fitter/${uid}`;
  cache.clear();
}

export function resetCache() {
  cache.clear();
}

/** Paths are built only from fixed segments and validated day keys. */
function checkPath(path) {
  const parts = path.split('/');
  for (const p of parts) {
    if (!/^[A-Za-z0-9_-]+$/.test(p) && !isDayKey(p)) throw new Error('bad path');
  }
}

function fail(e) {
  if (isDenied(e)) {
    const err = new AccessDenied();
    deniedListeners.forEach((fn) => fn(err));
    throw err;
  }
  throw e;
}

/** One node under the user's root, e.g. read('meta'). Resolves to the value or null. */
export function read(path) {
  checkPath(path);
  if (!cache.has(path)) {
    const p = get(ref(db, `${root}/${path}`))
      .then((snap) => snap.val())
      .catch((e) => {
        cache.delete(path);
        return fail(e);
      });
    cache.set(path, p);
  }
  return cache.get(path);
}

/** days/{date}/{part}, e.g. dayPart('2026-09-28', 'hc/sessions'). */
export function dayPart(date, part) {
  if (!isDayKey(date)) return Promise.reject(new Error('bad date'));
  return read(part ? `days/${date}/${part}` : `days/${date}`);
}

/** The same part for many days, in parallel over the one connection: { date: value|null }. */
export async function dayParts(dates, part) {
  const values = await Promise.all(dates.map((d) => dayPart(d, part)));
  const out = {};
  dates.forEach((d, i) => (out[d] = values[i]));
  return out;
}

/**
 * Whole day nodes for [from, to] by key range, one query. Each day is also cached under its own
 * path so a later dayPart(d) for the same day is free.
 */
export async function dayRange(from, to) {
  if (!isDayKey(from) || !isDayKey(to)) throw new Error('bad range');
  const key = `range:${from}:${to}`;
  if (!cache.has(key)) {
    const p = get(query(ref(db, `${root}/days`), orderByKey(), startAt(from), endAt(to)))
      .then((snap) => {
        const out = {};
        snap.forEach((child) => {
          if (isDayKey(child.key)) {
            out[child.key] = child.val();
            cache.set(`days/${child.key}`, Promise.resolve(out[child.key]));
          }
        });
        return out;
      })
      .catch((e) => {
        cache.delete(key);
        return fail(e);
      });
    cache.set(key, p);
  }
  return cache.get(key);
}

/**
 * The root nodes the views share. `coach` is the phone's whole weekly Coach (targets, zones and
 * up to ~26 weeks of sessions, tens of KB): the Coach tab is the landing view, so it comes up front.
 */
export async function loadBase() {
  const [meta, coach, settings] = await Promise.all([
    read('meta'),
    read('coach'),
    read('settings'),
  ]);
  return { meta, coach, settings, synced: !!(meta || coach) };
}

/** A setting's value from settings/{KEY} = { type, value }. */
export function setting(settings, key) {
  const v = settings && settings[key];
  return v && typeof v === 'object' && 'value' in v ? v.value : undefined;
}

/** Firebase returns a list either as an array (with holes) or as a map keyed "0", "1", … */
export function list(v) {
  if (Array.isArray(v)) return v.filter((x) => x !== null && x !== undefined);
  if (v && typeof v === 'object') {
    return Object.keys(v)
      .filter((k) => /^\d+$/.test(k))
      .sort((a, b) => a - b)
      .map((k) => v[k])
      .filter((x) => x !== null && x !== undefined);
  }
  return [];
}

/** Object values of a keyed node, as [key, value] pairs that are objects. */
export function entries(v) {
  if (!v || typeof v !== 'object') return [];
  return Object.entries(v).filter(([, x]) => x && typeof x === 'object');
}
