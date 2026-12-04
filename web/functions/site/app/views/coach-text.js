// The Coach's words and numbers: three weekly minimums (hypertrophy, zone 3+ cardio, zone 2
// cardio), read from the phone's `coach` node. Pure functions only: no DOM, no database, so the
// copy can be checked on its own. Minutes in, calm sentences out.

import {
  addDays, dayKeyOf, diffDays, exerciseName, fmtDayMonth, fmtHm, fmtInt, fmtMaxDec, isDayKey, num, plural,
} from '../format.js';

/** The three targets, in the order the phone shows them. */
export const TARGETS = [
  { key: 'strength', label: 'Hypertrophy', short: 'hypertrophy', col: 'Hyp.' },
  { key: 'zone3', label: 'Zone 3+ cardio', short: 'zone 3+', col: 'Z3+' },
  { key: 'zone2', label: 'Zone 2 cardio', short: 'zone 2', col: 'Z2' },
];

const DEFAULTS = { strength: 120, zone3: 60, zone2: 240, stretch: 2 };
const positive = (...vals) => vals.find((v) => num(v) !== null && v > 0);

/**
 * Weekly minimums in minutes, plus the stretch multiplier (the useful range is 0 → stretch×).
 * coach/targets wins; the settings the phone mirrors (COACH_TARGET_*_MIN) and then the defaults
 * fill any gap.
 */
export function targetsOf(raw, fromSettings = {}) {
  const t = raw && typeof raw === 'object' ? raw : {};
  return {
    strength: positive(t.strength, fromSettings.strength, DEFAULTS.strength),
    zone3: positive(t.zone3, fromSettings.zone3, DEFAULTS.zone3),
    zone2: positive(t.zone2, fromSettings.zone2, DEFAULTS.zone2),
    stretch: positive(t.stretch, DEFAULTS.stretch),
  };
}

const minutes = (v) => Math.max(0, num(v) ?? 0);

/** One coach/weeks/{monday} node, with every optional field filled in. */
export function weekOf(key, raw, targets) {
  const w = raw && typeof raw === 'object' ? raw : {};
  const start = isDayKey(w.start) ? w.start : key;
  const end = isDayKey(w.end) ? w.end : addDays(start, 6);
  const out = {
    key, start, end,
    inProgress: w.inProgress === true,
    strength: minutes(w.strength),
    zone3: minutes(w.zone3),
    zone2: minutes(w.zone2),
    belowZone2: minutes(w.belowZone2),
    noHr: minutes(w.noHr),
  };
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
  if (!week.sessions.length && !week.strength && !week.zone3 && !week.zone2) return 'No sessions recorded';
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
    const bonus = Math.floor(value - target);
    caption = bonus > 0 ? `Minimum done · +${fmtHm(bonus)} bonus` : 'Minimum done';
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
  };
}

/** Cardio minutes that didn't count toward either zone, as quiet notes. */
export function cardioNotes(week, hrAccess) {
  const notes = [];
  if (hrAccess === false) {
    notes.push('Fitter can’t read heart rate on the phone, so cardio can’t be split into zones. Allow heart-rate access for Fitter in Health Connect to count it.');
  } else if (week.noHr >= 0.5) {
    notes.push(`${fmtHm(week.noHr)} of cardio had no heart rate, so it couldn’t be zoned.`);
  }
  if (week.belowZone2 >= 0.5) notes.push(`${fmtHm(week.belowZone2)} of cardio stayed below zone 2.`);
  return notes;
}

/** A session's (or an archived session's coach object's) share: "Z2 31m · Z3+ 14m · easy 3m" / "Hypertrophy 1h 05m". */
export function breakdownText(c) {
  if (!c || typeof c !== 'object') return '';
  if (c.kind === 'strength') return `Hypertrophy ${fmtHm(num(c.strength) ?? num(c.counted) ?? 0)}`;
  const parts = [
    ['Z2', c.zone2],
    ['Z3+', c.zone3],
    ['easy', c.belowZone2],
    ['no HR', c.noHr],
  ].filter(([, v]) => num(v) !== null && v >= 0.5);
  return parts.map(([label, v]) => `${label} ${fmtHm(v)}`).join(' · ');
}

/** counted 0 with some overlap: another app's copy of a session already counted. */
export const isDuplicate = (s) => (num(s.counted) ?? 0) < 0.05 && (num(s.overlap) ?? 0) > 0;

export function sessionName(s) {
  if (typeof s.title === 'string' && s.title.trim()) return s.title;
  return exerciseName(s.exerciseType, s.type);
}

/** "Zone 2: 114–132 bpm · Zone 3+: 133+ bpm · max HR 190 (estimated from your Running on 12 Nov)" */
export function zonesLine(zones) {
  if (!zones || typeof zones !== 'object') return null;
  const z2 = num(zones.zone2From);
  const z3 = num(zones.zone3From);
  const max = num(zones.maxHr);
  if (z2 === null || z3 === null) return null;
  const parts = [`Zone 2: ${fmtInt(z2)}–${fmtInt(z3 - 1)} bpm`, `Zone 3+: ${fmtInt(z3)}+ bpm`];
  if (max !== null) {
    let how = null;
    if (zones.maxHrSource === 'manual') how = 'set manually';
    else if (zones.maxHrSource === 'default') how = 'default';
    else if (zones.maxHrSource === 'estimated') {
      const from = zones.estimatedFrom && typeof zones.estimatedFrom === 'object' ? zones.estimatedFrom : null;
      const what = from && ((typeof from.title === 'string' && from.title) || (typeof from.type === 'string' && from.type));
      const when = from && num(from.start) !== null ? fmtDayMonth(dayKeyOf(from.start)) : null;
      how = what && when ? `estimated from your ${what} on ${when}` : 'estimated from your sessions';
    }
    parts.push(`max HR ${fmtInt(max)}${how ? ` (${how})` : ''}`);
  }
  return parts.join(' · ');
}

export function streakText(weeks) {
  return `${weeks} ${plural(weeks, 'week', 'weeks')} in a row`;
}
