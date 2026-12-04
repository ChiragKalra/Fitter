// The Coach's words and numbers: two weekly minimums — hypertrophy minutes and a zone-weighted
// cardio load — read from the phone's `coach` node. Pure functions only: no DOM, no database, so
// the copy can be checked on its own. Minutes in, calm sentences out.

import { addDays, diffDays, exerciseName, fmtHm, fmtInt, fmtMaxDec, isDayKey, num, plural } from '../format.js';

/** The two targets, in the order the phone shows them. */
export const TARGETS = [
  { key: 'strength', label: 'Hypertrophy', short: 'hypertrophy', col: 'Hyp.' },
  { key: 'cardio', label: 'Cardio load', short: 'cardio load', col: 'Cardio' },
];

const DEFAULTS = { strength: 120, cardio: 360, stretch: 2 };
/** Fixed heart-rate bands: zone i > 0 starts at FLOORS[i - 1]; zone 0 is below FLOORS[0]. */
export const ZONE_COUNT = 6;
const FLOORS = [100, 120, 140, 160, 180];
/** What one minute in each zone adds to the cardio load. Time without heart rate counts as zone 0. */
const WEIGHTS = [0.25, 0.5, 1, 2, 3, 4];

const positive = (...vals) => vals.find((v) => num(v) !== null && v > 0);

/**
 * A per-zone list as numbers by position. Firebase hands a 6-long list back as an array, an array
 * with holes, or a "0".."5" map; list() would close up the holes and shift zones, so read by index.
 */
export function byZone(v, n = ZONE_COUNT) {
  const at = (i) => (Array.isArray(v) ? v[i] : v && typeof v === 'object' ? v[String(i)] : undefined);
  return Array.from({ length: n }, (_, i) => num(at(i)));
}
const minutes6 = (v) => byZone(v).map((x) => Math.max(0, x ?? 0));

/**
 * Weekly minimums in minutes, plus the stretch multiplier (the useful range is 0 → stretch×).
 * coach/targets wins; the settings the phone mirrors (COACH_TARGET_*_MIN) and then the defaults
 * fill any gap.
 */
export function targetsOf(raw, fromSettings = {}) {
  const t = raw && typeof raw === 'object' ? raw : {};
  return {
    strength: positive(t.strength, fromSettings.strength, DEFAULTS.strength),
    cardio: positive(t.cardio, fromSettings.cardio, DEFAULTS.cardio),
    stretch: positive(t.stretch, DEFAULTS.stretch),
  };
}

/** coach/zones, or the fixed defaults when it's missing or malformed. */
export function zonesOf(raw) {
  const z = raw && typeof raw === 'object' ? raw : {};
  const floors = byZone(z.floors, FLOORS.length);
  const weights = byZone(z.weights, WEIGHTS.length);
  const floorsOk = floors.every((f, i) => f !== null && (i === 0 || f > floors[i - 1]));
  const weightsOk = weights.every((w) => w !== null && w >= 0);
  return { floors: floorsOk ? floors : FLOORS, weights: weightsOk ? weights : WEIGHTS };
}

const minutes = (v) => Math.max(0, num(v) ?? 0);
const sum = (a) => a.reduce((x, y) => x + y, 0);

/** One coach/weeks/{monday} node, with every optional field filled in. */
export function weekOf(key, raw, targets, zones) {
  const w = raw && typeof raw === 'object' ? raw : {};
  const start = isDayKey(w.start) ? w.start : key;
  const end = isDayKey(w.end) ? w.end : addDays(start, 6);
  const out = {
    key, start, end,
    strength: minutes(w.strength),
    zones: minutes6(w.zones),
    noHr: minutes(w.noHr),
  };
  // zoneLoad[0] already includes the no-heart-rate time; rebuild it from minutes if it's missing.
  const load = byZone(w.zoneLoad);
  out.zoneLoad = load.some((x) => x !== null)
    ? load.map((x) => Math.max(0, x ?? 0))
    : out.zones.map((m, i) => (m + (i === 0 ? out.noHr : 0)) * zones.weights[i]);
  out.cardio = num(w.cardio) !== null ? minutes(w.cardio) : sum(out.zoneLoad);
  const met = w.met && typeof w.met === 'object' ? w.met : {};
  out.met = {};
  for (const { key: k } of TARGETS) out.met[k] = typeof met[k] === 'boolean' ? met[k] : out[k] >= targets[k];
  out.metCount = TARGETS.filter(({ key: k }) => out.met[k]).length;
  out.allMet = typeof w.allMet === 'boolean' ? w.allMet : out.metCount === TARGETS.length;
  out.sessions = Object.entries(w.sessions && typeof w.sessions === 'object' ? w.sessions : {})
    .filter(([, s]) => s && typeof s === 'object')
    .map(([id, s]) => ({ id, ...s }))
    .sort((a, b) => (num(b.start) ?? 0) - (num(a.start) ?? 0));
  return out;
}

/** Is [week] still running on [today]? The web's own clock decides, so a stale upload can't keep a past week open. */
export function isLive(week, today) {
  return today >= week.start && today <= week.end;
}

/** "a, b and c" */
export function listJoin(items) {
  if (items.length <= 1) return items.join('');
  return `${items.slice(0, -1).join(', ')} and ${items[items.length - 1]}`;
}

/** The calm line under the week's title. */
export function summaryLine(week, today) {
  const live = isLive(week, today);
  if (week.allMet) return live ? 'All minimums done — the rest is bonus' : 'All minimums done';
  if (live) {
    const left = diffDays(today, week.end) + 1;
    const days = left <= 1 ? 'last day' : `${left} days left`;
    return `${week.metCount} of ${TARGETS.length} minimums done · ${days}`;
  }
  if (!week.sessions.length && !week.strength && !week.cardio) return 'No sessions recorded';
  return `Missed: ${listJoin(TARGETS.filter(({ key }) => !week.met[key]).map((t) => t.short))}`;
}

/**
 * Where one target stands: the caption under its bar and the numbers to draw it.
 * Progress rounds down and what's left rounds up, so "2h / 2h" never sits beside "to go".
 */
export function targetState(value, target, stretch, met, live) {
  const cap = target * stretch;
  const done = met || value >= target;
  let caption;
  if (value >= cap) caption = `${fmtMaxDec(stretch, 1)}× reached`;
  else if (done) {
    const extra = Math.floor(value - target);
    caption = extra > 0 ? `Minimum done · +${fmtHm(extra)} extra` : 'Minimum done';
  } else {
    caption = `${fmtHm(Math.max(target - value, 0.01), 'ceil')} ${live ? 'to go' : 'short'}`;
  }
  return {
    done,
    caption,
    value: `${fmtHm(value, 'floor')} / ${fmtHm(target)}`,
    // Fractions of the whole bar (0 → stretch × target).
    base: Math.min(value, target) / cap,
    bonus: Math.max(0, Math.min(value, cap) - target) / cap,
    mark: 1 / stretch,
    cap,
  };
}

/** ×¼, ×½, ×1 … */
export function weightText(w) {
  return { 0.25: '¼', 0.5: '½', 0.75: '¾' }[w] || fmtMaxDec(w, 2);
}

/**
 * The cardio bar's segments, one per zone with load, as fractions of the whole bar, and what
 * each zone holds: [{ zone, time, load, from, width, title }]. Zone 0's time includes no-HR time.
 */
export function cardioSegments(week, zones, cap) {
  const out = [];
  let from = 0;
  week.zoneLoad.forEach((load, i) => {
    const time = week.zones[i] + (i === 0 ? week.noHr : 0);
    if (!(load > 0) && !(time >= 0.5)) return;
    const width = Math.max(0, Math.min(load / cap, 1 - from));
    out.push({
      zone: i, time, load, from, width,
      title: `Z${i} · ${fmtHm(time)} × ${weightText(zones.weights[i])} = ${fmtHm(load)}${i === 0 && week.noHr >= 0.5 ? ` (${fmtHm(week.noHr)} with no heart rate)` : ''}`,
    });
    from += width;
  });
  return out;
}

/** Quiet notes about heart rate. */
export function cardioNotes(week, hrAccess) {
  if (hrAccess === false) {
    return ['Fitter can’t read heart rate on the phone, so cardio can’t be split into zones and all of it counts as zone 0. Allow heart-rate access for Fitter in Health Connect to count it fully.'];
  }
  return week.noHr >= 0.5 ? [`${fmtHm(week.noHr)} of cardio had no heart rate and counted as zone 0.`] : [];
}

/**
 * A session's (or an archived session's coach object's) share: "Load 42m · Z1 12m · Z2 20m ·
 * no HR 5m" / "Hypertrophy 57m". Null for shapes this Coach doesn't know (older uploads).
 */
export function breakdownText(c) {
  if (!c || typeof c !== 'object') return null;
  if (c.kind === 'strength') return `Hypertrophy ${fmtHm(num(c.strength) ?? num(c.counted) ?? 0)}`;
  if (c.kind !== 'cardio' || num(c.load) === null) return null;
  const parts = [`Load ${fmtHm(c.load)}`];
  minutes6(c.zones).forEach((m, i) => {
    if (m >= 0.5) parts.push(`Z${i} ${fmtHm(m)}`);
  });
  if (minutes(c.noHr) >= 0.5) parts.push(`no HR ${fmtHm(c.noHr)}`);
  return parts.join(' · ');
}

/** counted 0 with some overlap: another app's copy of a session already counted. */
export const isDuplicate = (s) => (num(s.counted) ?? 0) < 0.05 && (num(s.overlap) ?? 0) > 0;

export function sessionName(s) {
  if (typeof s.title === 'string' && s.title.trim()) return s.title;
  return exerciseName(s.exerciseType, s.type);
}

/** "Zones: Z0 <100 · Z1 100–119 · … · Z5 180+ bpm · each minute counts ×¼ ×½ ×1 ×2 ×3 ×4" */
export function zonesLine(zones) {
  const { floors, weights } = zones;
  const bands = weights.map((_, i) => {
    if (i === 0) return `Z0 <${fmtInt(floors[0])}`;
    if (i === weights.length - 1) return `Z${i} ${fmtInt(floors[i - 1])}+`;
    return `Z${i} ${fmtInt(floors[i - 1])}–${fmtInt(floors[i] - 1)}`;
  });
  return `Zones: ${bands.join(' · ')} bpm · each minute counts ${weights.map((w) => `×${weightText(w)}`).join(' ')}`;
}

export function streakText(weeks) {
  return `${weeks} ${plural(weeks, 'week', 'weeks')} in a row`;
}
