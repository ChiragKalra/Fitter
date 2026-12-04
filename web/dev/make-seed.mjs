#!/usr/bin/env node
// Generates web/dev/seed.json: a realistic copy of /fitter/{uid} shaped like docs/cloud-sync.md
// plus the weekly Coach node, for the local Database emulator only. Deterministic apart from the
// end date.
//
//   node web/dev/make-seed.mjs            # ends today (Asia/Kolkata)
//   node web/dev/make-seed.mjs 2026-12-04 # ends on a fixed date
//
// 43 days of full day archives (days/{d}/hc, days/{d}/journal) and 20 weeks of the Coach
// (coach/weeks). The Coach's numbers are not hand-written: every cardio session gets minutes in
// heart-rate zones 0–5, each zone's minutes are weighted into a cardio load, time already covered
// by an earlier session (Google Fit's mirror of a Garmin run) counts once, and the weekly
// minutes, load, minimums met and weekly streak are summed from those.

import { writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

export const OWNER_UID = 'dev-owner-uid';
const TZ = 'Asia/Kolkata';
const OFFSET_MIN = 330; // +05:30, no DST
const OFFSET_ISO = '+05:30';

const PKG = {
  garmin: 'com.garmin.android.apps.connectmobile',
  hevy: 'com.hevy',
  fit: 'com.google.android.apps.fitness',
  fitter: 'com.bruhascended.fitapp',
  phone: 'android',
  mfp: 'com.myfitnesspal.android',
};

// Weekly minimums in minutes; stretch × the minimum is where extra stops adding benefit.
// Hypertrophy in minutes, cardio as weighted load minutes.
const TARGETS = { strength: 120, cardio: 360, stretch: 2 };
// Fixed heart-rate bands: zone i > 0 starts at floors[i - 1]; zone 0 is below floors[0]. One minute
// in zone i adds weights[i] to the cardio load; cardio time with no heart rate counts as zone 0.
const ZONES = { floors: [100, 120, 140, 160, 180], weights: [0.25, 0.5, 1, 2, 3, 4] };
const ZONE_MID_BPM = [92, 110, 130, 150, 170, 186];
const ARCHIVE_DAYS = 43;
const COACH_WEEKS = 20;

// ---- tiny deterministic PRNG ----
let seed = 20260929;
function rnd() {
  seed = (seed * 1664525 + 1013904223) >>> 0;
  return seed / 2 ** 32;
}
const pick = (arr) => arr[Math.floor(rnd() * arr.length)];
const between = (a, b) => a + (b - a) * rnd();
const r1 = (v) => Math.round(v * 10) / 10;
const r3 = (v) => Math.round(v * 1000) / 1000;

// ---- dates ----
function todayKey() {
  return new Intl.DateTimeFormat('en-CA', { timeZone: TZ, year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date());
}
function addDays(key, n) {
  const [y, m, d] = key.split('-').map(Number);
  const t = new Date(Date.UTC(y, m - 1, d + n));
  return t.toISOString().slice(0, 10);
}
function weekday(key) {
  const [y, m, d] = key.split('-').map(Number);
  return (new Date(Date.UTC(y, m - 1, d)).getUTCDay() + 6) % 7; // Mon=0
}
/** Epoch ms of local wall time on day [key]. */
function at(key, h, min = 0) {
  const [y, m, d] = key.split('-').map(Number);
  return Date.UTC(y, m - 1, d, h, min) - OFFSET_MIN * 60000;
}
function iso(ms) {
  const t = new Date(ms + OFFSET_MIN * 60000).toISOString().slice(0, 19);
  return t + OFFSET_ISO;
}
/** Firebase-safe key, as CloudKeys.safe(). */
function safe(raw) {
  let out = '';
  for (const c of raw) {
    const code = c.codePointAt(0);
    if ('.#$[]/%'.includes(c) || code < 0x20 || code === 0x7f) out += '%' + code.toString(16).toUpperCase().padStart(2, '0');
    else out += c;
  }
  return out || '%00';
}
function uuid() {
  const h = () => Math.floor(rnd() * 16).toString(16);
  const s = (n) => Array.from({ length: n }, h).join('');
  return `${s(8)}-${s(4)}-4${s(3)}-a${s(3)}-${s(12)}`;
}

/** Monday of [key]'s week. */
const weekStartOf = (key) => addDays(key, -weekday(key));

// ---- the training plan ----
// A normal week: three Hevy days, an easy run, a tempo run, a long ride and a walk. That meets the
// hypertrophy minimum and leaves the cardio load a little short. "Strong" weeks add two more
const ROTATION = ['push', 'z2run', 'legs', 'tempo', 'pull', 'longride', 'walk']; // Mon..Sun
const STRONG = new Set([1, 2, 3, 6, 7, 11, 12, 15]); // weeks back from this one
const HOLIDAY = 9; // two walks, nothing else
const SICK = 5; // Tue–Thu off
const BIG_LIFT = 4; // two extra arms sessions: hypertrophy past 2×
const NO_HR_WALK = new Set([2, 8]); // the watch stayed home for Sunday's walk

function kindsFor(weeksBack, wd, isToday) {
  if (isToday) return wd === 4 ? ['pull', 'todaywalk'] : ['todaywalk']; // a Friday "today" did its Pull Day before breakfast
  if (weeksBack === HOLIDAY) return wd >= 5 ? ['walk'] : [];
  if (weeksBack === SICK && wd >= 1 && wd <= 3) return [];
  const kinds = [ROTATION[wd]];
  if (STRONG.has(weeksBack) && wd === 2) kinds.push('z2extra');
  if (STRONG.has(weeksBack) && wd === 4) kinds.push('z2spin');
  if (weeksBack === 0 && wd === 2) kinds.push('intervals');
  if (weeksBack === BIG_LIFT && (wd === 3 || wd === 5)) kinds.push('arms');
  return kinds;
}

const HEVY_TITLES = { push: 'Push Day', pull: 'Pull Day', legs: 'Leg Day', arms: 'Arms & Core' };

// Share of a session's heart-rate time in zones 0..5, by kind of session.
const PROFILE = {
  easy: [0.02, 0.12, 0.62, 0.2, 0.04, 0],
  tempo: [0, 0.06, 0.14, 0.32, 0.4, 0.08],
  ride: [0.03, 0.16, 0.52, 0.22, 0.07, 0],
  hardRide: [0.02, 0.1, 0.42, 0.3, 0.14, 0.02],
  elliptical: [0, 0.12, 0.62, 0.22, 0.04, 0],
  spin: [0, 0.08, 0.48, 0.3, 0.12, 0.02],
  hiit: [0.03, 0.12, 0.17, 0.27, 0.3, 0.11],
  walk: [0.55, 0.38, 0.07, 0, 0, 0],
};

/** Minutes in each zone for a [dur]-minute session, [noHr] of them without heart rate. */
function zoneSplit(dur, profile, noHr = 0) {
  const shares = profile.map((p) => p * between(0.8, 1.2));
  const total = shares.reduce((a, b) => a + b, 0);
  return { zones: shares.map((p) => ((dur - noHr) * p) / total), noHr };
}

/** Average and peak bpm (minutes without heart rate don't count). */
function hrStats(hr) {
  const withHr = hr.zones.reduce((a, b) => a + b, 0);
  if (withHr < 1) return null;
  const avg = Math.round(hr.zones.reduce((a, m, i) => a + m * ZONE_MID_BPM[i], 0) / withHr);
  const top = hr.zones.reduce((k, m, i) => (m >= 0.5 ? i : k), 0);
  return { avg, peak: Math.round(ZONE_MID_BPM[top] + between(3, 9)) };
}

function buildDay(key, kinds, { strong = false, noHrWalk = false, dropout = false, bigLift = false } = {}) {
  const sessions = [];
  const add = (s) => {
    const x = { id: uuid(), ...s };
    if (x.hr) x.hrStats = hrStats(x.hr);
    sessions.push(x);
    return x;
  };
  let steps = kinds.length ? Math.round(between(5200, 8800)) : Math.round(between(3800, 6400));

  for (const kind of kinds) {
    if (HEVY_TITLES[kind]) {
      const start = kind === 'arms' ? at(key, 18, Math.round(between(0, 30))) : at(key, 7, Math.round(between(0, 40)));
      const dur = kind === 'arms' ? Math.round(between(40, 48)) : Math.round(bigLift ? between(68, 80) : between(50, 70));
      add({ start, durationMin: dur, exerciseType: 70, type: 'strength_training', source: PKG.hevy, title: HEVY_TITLES[kind], recordingMethod: 'active', notes: kind === 'legs' ? 'Squat PR 110 kg' : undefined });
      steps += 1200;
    }
    if (kind === 'z2run' || kind === 'tempo') {
      const tempo = kind === 'tempo';
      const start = at(key, 6, Math.round(between(0, 30)));
      const dur = tempo ? between(40, 50) : strong ? between(60, 70) : between(48, 62);
      const pace = tempo ? between(300, 330) : between(400, 440);
      const km = (dur * 60) / pace;
      // dropout: the chest strap lost contact for 12 minutes of an easy run.
      const hr = zoneSplit(dur, tempo ? PROFILE.tempo : PROFILE.easy, !tempo && dropout ? 12 : 0);
      add({ start, durationMin: dur, exerciseType: 56, type: 'running', source: PKG.garmin, recordingMethod: 'active', distanceM: km * 1000, laps: true, hr });
      // Google Fit mirrors the Garmin run, without distance of its own.
      const f = (dur - 1.5) / dur;
      add({ start: start + 60000, durationMin: dur - 1.5, exerciseType: 56, type: 'running', source: PKG.fit, recordingMethod: 'automatic', hr: { zones: hr.zones.map((m) => m * f), noHr: hr.noHr * f } });
      steps += Math.round(km * 1300);
    }
    if (kind === 'longride') {
      const start = at(key, 6, Math.round(between(15, 45)));
      const dur = between(80, 100);
      add({ start, durationMin: dur, exerciseType: 8, type: 'biking', source: PKG.garmin, recordingMethod: 'active', distanceM: (dur / 60) * 24000, hr: zoneSplit(dur, strong ? PROFILE.hardRide : PROFILE.ride) });
    }
    if (kind === 'z2extra') {
      const dur = between(55, 65);
      add({ start: at(key, 18, Math.round(between(30, 50))), durationMin: dur, exerciseType: 25, type: 'elliptical', source: PKG.garmin, recordingMethod: 'active', hr: zoneSplit(dur, PROFILE.elliptical) });
    }
    if (kind === 'z2spin') {
      const dur = between(55, 65);
      add({ start: at(key, 19, Math.round(between(0, 20))), durationMin: dur, exerciseType: 9, type: 'biking_stationary', source: PKG.garmin, recordingMethod: 'active', hr: zoneSplit(dur, PROFILE.spin) });
    }
    if (kind === 'intervals') {
      const dur = between(28, 32);
      add({ start: at(key, 18, 45), durationMin: dur, exerciseType: 36, type: 'high_intensity_interval_training', source: PKG.garmin, recordingMethod: 'active', hr: zoneSplit(dur, PROFILE.hiit) });
    }
    if (kind === 'walk') {
      const dur = Math.round(between(55, 80));
      add({ start: at(key, 18, 10), durationMin: dur, exerciseType: 79, type: 'walking', source: PKG.fit, recordingMethod: 'automatic', hr: zoneSplit(dur, PROFILE.walk, noHrWalk ? dur : 0) });
      steps += 7600;
    }
    if (kind === 'todaywalk') {
      steps = 4380;
      add({ start: at(key, 8, 45), durationMin: 24, exerciseType: 79, type: 'walking', source: PKG.fit, recordingMethod: 'automatic', hr: zoneSplit(24, PROFILE.walk) });
    }
    // The phantom rowing session Fitter writes now and then. The Coach ignores Fitter's own sessions.
    if (kind === 'legs' && rnd() < 0.6) {
      add({ start: at(key, 21, 0), durationMin: 9, exerciseType: 53, type: 'rowing_machine', source: PKG.fitter, recordingMethod: 'manual' });
    }
  }
  return { sessions, steps };
}

// ---- the Coach, as the phone works it out ----

const COACH_TYPE = { 70: 'Strength training', 56: 'Running', 79: 'Walking', 8: 'Biking', 9: 'Stationary biking', 25: 'Elliptical', 36: 'HIIT' };
const endOf = (s) => s.start + Math.round(s.durationMin * 60000);

/** Adds [a, b] to a sorted, merged interval list. */
function cover(list, a, b) {
  list.push([a, b]);
  list.sort((x, y) => x[0] - y[0]);
  const merged = [];
  for (const [x, y] of list) {
    const last = merged[merged.length - 1];
    if (last && x <= last[1]) last[1] = Math.max(last[1], y);
    else merged.push([x, y]);
  }
  list.splice(0, list.length, ...merged);
}

/**
 * What each of a day's sessions gives the Coach: Map(session → { kind, counted, overlap, … }).
 * Sessions are taken in start order; time an earlier session already covered counts once.
 */
function coachSessions(sessions) {
  const out = new Map();
  const covered = [];
  for (const s of sessions.filter((x) => x.source !== PKG.fitter).sort((a, b) => a.start - b.start)) {
    const end = endOf(s);
    let overlapMs = 0;
    for (const [a, b] of covered) overlapMs += Math.max(0, Math.min(b, end) - Math.max(a, s.start));
    cover(covered, s.start, end);
    const dur = (end - s.start) / 60000;
    const overlap = Math.min(dur, overlapMs / 60000);
    const f = dur > 0 ? (dur - overlap) / dur : 0;
    const c = { kind: s.exerciseType === 70 ? 'strength' : 'cardio', counted: r1(dur - overlap), overlap: r1(overlap) };
    if (c.kind === 'strength') c.strength = c.counted;
    else {
      const zones = s.hr.zones.map((m) => m * f);
      const noHr = s.hr.noHr * f;
      const load = zones.reduce((a, m, i) => a + m * ZONES.weights[i], 0) + noHr * ZONES.weights[0];
      Object.assign(c, { load: r1(load), zones: zones.map(r1), noHr: r1(noHr) });
    }
    out.set(s, c);
  }
  return out;
}

// ---- build ----
function generate(endKey) {
  const currentWeek = weekStartOf(endKey);
  const coachStart = addDays(currentWeek, -7 * (COACH_WEEKS - 1));
  const archiveStart = addDays(endKey, -(ARCHIVE_DAYS - 1));

  // Pass 1: every day's sessions, oldest first.
  const plan = [];
  for (let key = coachStart; key <= endKey; key = addDays(key, 1)) {
    const weeksBack = Math.round((Date.parse(currentWeek) - Date.parse(weekStartOf(key))) / (7 * 864e5));
    const wd = weekday(key);
    const kinds = kindsFor(weeksBack, wd, key === endKey);
    const opts = { strong: STRONG.has(weeksBack), noHrWalk: NO_HR_WALK.has(weeksBack), dropout: weeksBack === 0 && wd === 1, bigLift: weeksBack === BIG_LIFT };
    plan.push({ key, ...buildDay(key, kinds, opts) });
  }

  // Pass 2: the Coach's weeks.
  const weeks = {};
  for (let w = 0; w < COACH_WEEKS; w++) {
    const start = addDays(coachStart, 7 * w);
    weeks[start] = { start, end: addDays(start, 6), inProgress: start === currentWeek, strength: 0, zones: [0, 0, 0, 0, 0, 0], noHr: 0, sessions: {} };
  }
  const coachOf = new Map();
  for (const d of plan) {
    const wk = weeks[weekStartOf(d.key)];
    for (const [s, c] of coachSessions(d.sessions)) {
      coachOf.set(s, c);
      const end = endOf(s);
      const node = { start: s.start, end, startIso: iso(s.start), day: d.key, kind: c.kind, exerciseType: s.exerciseType, type: COACH_TYPE[s.exerciseType] || 'Workout', source: s.source, counted: c.counted, overlap: c.overlap };
      if (s.title) node.title = s.title;
      if (c.kind === 'strength') {
        node.strength = c.strength;
        wk.strength += c.strength;
      } else {
        Object.assign(node, { load: c.load, zones: c.zones, noHr: c.noHr });
        c.zones.forEach((m, i) => (wk.zones[i] += m));
        wk.noHr += c.noHr;
        if (s.hrStats) Object.assign(node, { avgBpm: s.hrStats.avg, peakBpm: s.hrStats.peak, hrSource: PKG.garmin });
      }
      wk.sessions[safe(s.id)] = node;
    }
  }
  for (const wk of Object.values(weeks)) {
    wk.strength = r1(wk.strength);
    wk.zones = wk.zones.map(r1);
    wk.noHr = r1(wk.noHr);
    // zoneLoad[0] carries the no-heart-rate time at zone 0's weight; the load is their sum.
    wk.zoneLoad = wk.zones.map((m, i) => r1((m + (i === 0 ? wk.noHr : 0)) * ZONES.weights[i]));
    wk.cardio = r1(wk.zoneLoad.reduce((a, b) => a + b, 0));
    wk.met = { strength: wk.strength >= TARGETS.strength, cardio: wk.cardio >= TARGETS.cardio };
    wk.allMet = wk.met.strength && wk.met.cardio;
    if (!Object.keys(wk.sessions).length) delete wk.sessions; // Firebase drops empty nodes
  }
  // Weeks in a row with both minimums met, counting back; this week counts only once met.
  let streakWeeks = 0;
  for (const [i, key] of Object.keys(weeks).sort().reverse().entries()) {
    if (weeks[key].allMet) streakWeeks++;
    else if (i > 0) break;
  }

  // Pass 3: the last 43 days in full.
  const days = {};
  let weight = 78.6;
  const archive = plan.filter((d) => d.key >= archiveStart);
  archive.forEach(({ key, sessions, steps }, i) => {
    const isToday = key === endKey;
    const active = sessions.some((s) => s.source !== PKG.fitter && s.durationMin >= 30);
    const day = {};

    // ---- hc ----
    const hc = { sessions: {}, hourly: {}, totals: { all: {}, bySource: {} } };
    for (const s of sessions) {
      const end = endOf(s);
      const node = {
        start: s.start,
        end,
        startIso: iso(s.start),
        endIso: iso(end),
        durationMin: r1(s.durationMin),
        exerciseType: s.exerciseType,
        type: s.type,
        source: s.source,
        recordingMethod: s.recordingMethod,
      };
      if (s.title) node.title = s.title;
      if (s.notes) node.notes = s.notes;
      const c = coachOf.get(s);
      if (c) {
        // What the session gave the Coach; absent for sessions it ignores (Fitter's own).
        const { overlap, ...rest } = c;
        node.coach = rest;
      }
      if (s.exerciseType === 56) {
        const distanceM = s.distanceM || (sessions.find((o) => o.distanceM && Math.abs(o.start - s.start) < 5 * 60000) || {}).distanceM;
        if (distanceM) {
          node.distanceM = r1(distanceM);
          node.paceSecPerKm = Math.floor((s.durationMin * 60) / (distanceM / 1000));
        }
      } else if (s.distanceM) {
        node.distanceM = r1(s.distanceM);
      }
      if (s.exerciseType === 70) {
        node.segments = [
          { start: s.start + 120000, end: s.start + 600000, segmentType: 8, repetitions: 30 },
          { start: s.start + 720000, end: s.start + 1500000, segmentType: 3, repetitions: 24 },
        ];
      }
      if (s.laps && s.distanceM) {
        const laps = Math.floor(s.distanceM / 1000);
        const lapMs = (s.durationMin * 60000) / (s.distanceM / 1000);
        node.laps = Array.from({ length: laps }, (_, k) => ({ start: Math.round(s.start + k * lapMs), end: Math.round(s.start + (k + 1) * lapMs), lengthM: 1000 }));
      }
      hc.sessions[safe(s.id)] = node;
    }

    // hourly steps over the waking day
    const lastHour = isToday ? 13 : 22;
    const weights = [];
    for (let h = 6; h <= lastHour; h++) weights.push([h, h === 6 || h === 7 || h === 18 ? 3 : between(0.4, 1.6)]);
    const wsum = weights.reduce((a, [, w]) => a + w, 0);
    let allocated = 0;
    const addBucket = (target, b) => {
      for (const [k, v] of Object.entries(b)) target[k] = typeof v === 'number' && Number.isInteger(v) && Number.isInteger(target[k] ?? 0) && k === 'steps' ? (target[k] || 0) + v : r1((target[k] || 0) + v);
    };
    weights.forEach(([h, w], idx) => {
      const st = idx === weights.length - 1 ? steps - allocated : Math.round((steps * w) / wsum);
      allocated += st;
      const hh = String(h).padStart(2, '0');
      const all = { steps: st, distanceM: r1(st * 0.76), totalKcal: r1(80 + st * 0.045), activeKcal: r1(st * 0.04) };
      const garmin = { steps: Math.round(st * 0.98), distanceM: r1(st * 0.75), totalKcal: r1(78 + st * 0.044), activeKcal: r1(st * 0.039) };
      const fit = { steps: Math.round(st * 0.93), distanceM: r1(st * 0.75), activeKcal: r1(st * 0.035) };
      const phone = { steps: Math.round(st * 0.71) };
      hc.hourly[hh] = { all, bySource: { [safe(PKG.garmin)]: garmin, [safe(PKG.fit)]: fit, [safe(PKG.phone)]: phone } };
      addBucket(hc.totals.all, all);
      for (const [src, b] of Object.entries(hc.hourly[hh].bySource)) addBucket((hc.totals.bySource[src] ||= {}), b);
    });
    // hours 0-5: resting energy only
    for (let h = 0; h < 6; h++) {
      const hh = String(h).padStart(2, '0');
      const all = { totalKcal: 72.4 };
      hc.hourly[hh] = { all, bySource: { [safe(PKG.garmin)]: { totalKcal: 72.4 } } };
      addBucket(hc.totals.all, all);
      addBucket(hc.totals.bySource[safe(PKG.garmin)], { totalKcal: 72.4 });
    }

    // ---- journal/food ----
    const food = {};
    const hcNutrition = {};
    const foodTotals = { kcal: 0, nutrientsG: {} };
    const addFood = (entry) => {
      let key = entry.source === 'healthConnect' ? 'hc-' + safe(entry.hcId) : 't' + entry.timeMs;
      while (food[key]) key += '-2';
      food[key] = entry;
      foodTotals.kcal += entry.kcal;
      for (const [n, g] of Object.entries(entry.nutrientsG || {})) foodTotals.nutrientsG[n] = r3((foodTotals.nutrientsG[n] || 0) + g);
    };
    const mealOf = (h) => (h < 5 ? 'Other' : h < 11 ? 'Breakfast' : h < 13 ? 'Brunch' : h < 16 ? 'Lunch' : h < 19 ? 'EveningSnack' : h < 23 ? 'Dinner' : 'LateNightSnack');
    const fitterFood = (h, m, def, quantity, unit) => {
      const t = at(key, h, m);
      const base = def.basePerUnit[unit] * quantity;
      const nutrientsG = {};
      for (const [n, g] of Object.entries(def.gPerBase)) nutrientsG[n] = r3(g * base);
      const entry = { name: def.title || def.key, meal: mealOf(h), quantity, unit, kcal: Math.round(def.kcalPerBase * base), nutrientsG, timeMs: t, time: iso(t), source: 'fitter', food: def };
      addFood(entry);
      const id = uuid();
      hcNutrition[safe(id)] = { time: t, iso: iso(t), end: t + 60000, name: entry.name, mealType: h < 11 ? 'breakfast' : h < 16 ? 'lunch' : h < 19 ? 'snack' : 'dinner', source: PKG.fitter, nutrients: { energyKcal: entry.kcal, proteinG: nutrientsG.Protein || 0, totalCarbohydrateG: nutrientsG.Carbs || 0, totalFatG: nutrientsG.Fat || 0 } };
    };
    const importedFood = (h, m, name, kcal, p, c, f, mealType) => {
      const t = at(key, h, m);
      const id = uuid();
      const def = { key: 'hc:' + id, title: name, kcalPerBase: kcal, basePerUnit: { Gram: 1 }, gPerBase: { Protein: p, Carbs: c, Fat: f } };
      addFood({ name, meal: mealOf(h), quantity: 1, unit: 'Gram', kcal, nutrientsG: { Protein: p, Carbs: c, Fat: f }, timeMs: t, time: iso(t), source: 'healthConnect', hcId: id, food: def });
      hcNutrition[safe(id)] = { time: t, iso: iso(t), end: t + 60000, name, mealType, source: PKG.mfp, nutrients: { energyKcal: kcal, proteinG: p, totalCarbohydrateG: c, totalFatG: f, sugarG: r1(c * 0.12), sodiumG: 0.62 } };
    };
    {
      fitterFood(8, 5, FOODS.oats, 80, 'Gram');
      fitterFood(8, 6, FOODS.milk, 1, 'Cup');
      if (rnd() < 0.7) fitterFood(11, 30, FOODS.banana, 1, 'Whole');
      importedFood(13, 40, pick(['Chicken biryani', 'Paneer tikka wrap', 'Rajma chawal', 'Dal makhani & 2 roti']), Math.round(between(560, 780)), r1(between(24, 42)), r1(between(60, 95)), r1(between(14, 30)), 'lunch');
      if (!isToday) {
        fitterFood(17, 15, FOODS.whey, 1, 'Serving');
        if (i % 9 === 4) importedFood(17, 50, '<img src=x onerror=alert(1)> "Protein" bar & co', 210, 20, 22, 7, 'snack');
        importedFood(20, 30, pick(['Grilled chicken salad', 'Egg curry & rice', 'Palak paneer + rice', 'Masala dosa 🥞']), Math.round(between(520, 720)), r1(between(28, 45)), r1(between(45, 80)), r1(between(15, 28)), 'dinner');
        if (i % 6 === 2) fitterFood(23, 20, FOODS.darkChoc, 2, 'Slice');
      }
    }
    if (Object.keys(food).length) {
      day.journal = { food: { entries: food } };
      hc.nutrition = hcNutrition;
    }

    // ---- journal/activity ----
    {
      const entries = {};
      let totalKcal = 0, totalDur = 0;
      for (const s of sessions) {
        // A mirrored session (Google Fit copying a Garmin run) gets no energy of its own.
        const mirror = s.source === PKG.fit && sessions.some((o) => o !== s && o.source === PKG.garmin && Math.abs(o.start - s.start) < 5 * 60000);
        const kcal = mirror ? 0 : Math.round(s.durationMin * ({ 56: 11, 70: 6, 8: 9, 9: 9, 25: 8, 36: 12 }[s.exerciseType] || 4.5));
        const hcId = `${s.id}:${s.start}`;
        entries['hc-' + safe(hcId)] = {
          type: { 56: 'Running', 70: 'StrengthTraining', 79: 'Walking', 53: 'Rowing', 8: 'Cycling', 9: 'Cycling', 25: 'Elliptical', 36: 'HighIntensityIntervalTraining' }[s.exerciseType] || 'Other',
          kcal,
          startMs: s.start,
          start: iso(s.start),
          durationMs: Math.round(s.durationMin * 60000),
          end: iso(s.start + Math.round(s.durationMin * 60000)),
          source: 'healthConnect',
          hcId,
        };
        totalKcal += kcal;
        totalDur += Math.round(s.durationMin * 60000);
      }
      if (i % 11 === 3) {
        const t = at(key, 19, 30);
        entries['t' + t] = { type: 'Yoga', kcal: 95, startMs: t, start: iso(t), durationMs: 1800000, end: iso(t + 1800000), intensity: 2, source: 'fitter' };
        totalKcal += 95;
        totalDur += 1800000;
      }
      const dayStart = at(key, 0, 0);
      const est = (type, id, kcal) => {
        entries['hc-' + id + ':' + dayStart] = { type, kcal, startMs: dayStart, start: iso(dayStart), source: 'estimate', hcId: id + ':' + dayStart };
        totalKcal += kcal;
      };
      est('ActiveEnergy', 'fitter-active-energy', Math.round(hc.totals.all.activeKcal * 0.55));
      est('PassiveEnergy', 'fitter-passive-energy', isToday ? 1020 : 1810);
      est('ThermicEffectOfFood', 'fitter-tef', Math.round(foodTotals.kcal * 0.1));
      const actTotals = { kcal: r1(totalKcal), durationMs: totalDur, distanceKm: r3(hc.totals.all.distanceM / 1000), steps: hc.totals.all.steps };
      day.journal = day.journal || {};
      day.journal.activity = { entries, totals: actTotals };
      day.journal.totals = { activity: actTotals };
      if (foodTotals.kcal) day.journal.totals.food = foodTotals;
    }

    // ---- weight ----
    weight += between(-0.18, 0.1);
    if (i % 2 === 0) {
      const t = at(key, 7, 2);
      const fromScale = i % 4 === 0;
      const hcW = {};
      if (fromScale) {
        const id = uuid();
        day.journal.weight = { entries: { ['hc-' + safe(id)]: { kg: r3(weight), value: r3(weight), unit: 'Kilogram', timeMs: t, time: iso(t), source: 'healthConnect', hcId: id } } };
        hcW[safe(id)] = { time: t, iso: iso(t), kg: r3(weight), source: PKG.garmin };
        hc.weight = hcW;
      } else {
        const e = { kg: r3(weight), value: r3(weight), unit: 'Kilogram', timeMs: t, time: iso(t), source: 'fitter' };
        if (i % 6 === 2) Object.assign(e, { waist: 33.5, bodyUnit: 'in' });
        day.journal.weight = { entries: { ['t' + t]: e } };
      }
    }

    // ---- score ----
    if (!isToday && i % 7 !== 5) {
      const sc = { fitness: active ? pick([3, 4, 4]) : pick([1, 2]), diet: pick([2, 3, 3, 4]), productivity: pick([2, 3, 4]), passion: pick([1, 2, 3, 4]), wellness: pick([2, 3, 4]) };
      sc.total = (sc.fitness + sc.diet + sc.productivity + sc.passion + sc.wellness) * 5;
      if (i % 5 === 1) sc.note = pick(['Slept well, strong session.', 'Long day at work.', 'Felt tired — kept it light.']);
      sc.dateMs = at(key, 0, 0);
      day.journal.score = sc;
    }

    day.hc = hc;
    days[key] = day;
  });

  const root = {
    meta: {
      schemaVersion: 1,
      email: 'dev-owner@fitter.test',
      displayName: 'Dev Owner',
      lastUploadAt: Date.now() - 38 * 60000,
      timezone: TZ,
      device: 'Google Pixel 8',
      androidSdk: 35,
      appVersion: '3.4.1',
    },
    settings: {
      GOAL_STEPS: { type: 'long', value: 10000 },
      GOAL_CALORIE_CONSUMPTION: { type: 'long', value: 2200 },
      GOAL_CALORIE_BURN: { type: 'long', value: 600 },
      GOAL_PROTEIN: { type: 'long', value: 140 },
      GOAL_CARBS: { type: 'long', value: 250 },
      GOAL_FAT: { type: 'long', value: 70 },
      GOAL_DURATION: { type: 'long', value: 60 },
      GOAL_DISTANCE: { type: 'long', value: 5 },
      PASSIVE_ENERGY_BMR: { type: 'long', value: 1720 },
      PASSIVE_ENERGY_NEET: { type: 'long', value: 90 },
      COACH_ENABLED: { type: 'bool', value: true },
      COACH_TARGET_STRENGTH_MIN: { type: 'long', value: TARGETS.strength },
      COACH_TARGET_CARDIO_MIN: { type: 'long', value: TARGETS.cardio },
      COACH_REMINDER_ENABLED: { type: 'bool', value: true },
      COACH_NUDGE_MINUTES: { type: 'long', value: 1080 },
      APP_COLOR_THEME: { type: 'string', value: 'CYAN' },
      BODY_MEASUREMENT_UNIT: { type: 'string', value: 'in' },
    },
    coach: {
      updatedAt: Date.now() - 40 * 60000,
      today: endKey,
      enabled: true,
      hrAccess: true,
      targets: TARGETS,
      zones: ZONES,
      streakWeeks,
      currentWeek,
      weeks,
    },
    days,
    foods: Object.fromEntries(Object.values(FOODS).map((f) => [safe(f.key), { ...f, name: f.title || f.key }])),
    routines: {
      [safe('0805 Breakfast oats')]: {
        name: 'Breakfast oats', hour: 8, minute: 5, time: '08:05', daysMask: 127, days: ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'],
        startMs: at(archiveStart, 0, 0), startDate: archiveStart, endMs: at(addDays(endKey, 60), 0, 0), endDate: addDays(endKey, 60), enabled: true,
        items: [
          { name: 'Rolled oats', quantity: 80, unit: 'Gram', kcal: 303, food: FOODS.oats },
          { name: 'Milk (toned)', quantity: 1, unit: 'Cup', kcal: 146, food: FOODS.milk },
        ],
      },
    },
  };
  return { fitter: { [OWNER_UID]: root } };
}

const FOODS = {
  oats: { key: 'Rolled oats', kcalPerBase: 3.79, basePerUnit: { Gram: 1, Cup: 81 }, gPerBase: { Carbs: 0.677, Fat: 0.065, Protein: 0.132, SaturatedFat: 0.011, Sodium: 0.00006 } },
  milk: { key: 'Milk (toned)', kcalPerBase: 0.6, basePerUnit: { Milliliter: 1, Cup: 244 }, gPerBase: { Carbs: 0.047, Fat: 0.03, Protein: 0.032, SaturatedFat: 0.019, Sodium: 0.00044 } },
  banana: { key: 'Banana', kcalPerBase: 0.89, basePerUnit: { Gram: 1, Whole: 118 }, gPerBase: { Carbs: 0.228, Fat: 0.003, Protein: 0.011, AddedSugar: 0 } },
  whey: { key: 'whey-gold-std', title: 'Whey protein (1 scoop)', kcalPerBase: 120, basePerUnit: { Serving: 1 }, gPerBase: { Carbs: 3, Fat: 1.5, Protein: 24 } },
  darkChoc: { key: 'Dark chocolate 70%', kcalPerBase: 0.6 * 10, basePerUnit: { Slice: 10, Gram: 0.1 }, gPerBase: { Carbs: 0.46, Fat: 0.43, Protein: 0.078, AddedSugar: 0.24, SaturatedFat: 0.24 } },
};
// darkChoc: base = 1 g, 1 slice = 10 g
FOODS.darkChoc.kcalPerBase = 5.98;
FOODS.darkChoc.basePerUnit = { Slice: 10, Gram: 1 };

const endKey = process.argv[2] || todayKey();
const out = generate(endKey);
const here = dirname(fileURLToPath(import.meta.url));
writeFileSync(join(here, 'seed.json'), JSON.stringify(out, null, 1) + '\n');
const user = out.fitter[OWNER_UID];
const days = Object.keys(user.days);
console.log(`seed.json: days ${days[0]} .. ${days[days.length - 1]} (${days.length}); coach weeks ${Object.keys(user.coach.weeks).length}, streak ${user.coach.streakWeeks}`);
for (const [k, w] of Object.entries(user.coach.weeks).reverse()) {
  console.log(`  ${k}  strength ${String(w.strength).padStart(5)}  cardio ${String(w.cardio).padStart(5)}  zones [${w.zones.join(', ')}]  noHR ${String(w.noHr).padStart(4)}  ${w.allMet ? 'all met' : Object.entries(w.met).filter(([, v]) => !v).map(([n]) => 'missed ' + n).join(', ')}  (${Object.keys(w.sessions || {}).length} sessions)`);
}
