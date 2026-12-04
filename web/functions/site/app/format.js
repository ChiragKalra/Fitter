// Dates, numbers and display names. Every date and time is shown in the phone's timezone
// (meta/timezone), falling back to the browser's, so day keys and clock times agree with the app.

let zone = Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';

export function setZone(tz) {
  if (typeof tz !== 'string' || !tz) return;
  try {
    new Intl.DateTimeFormat('en', { timeZone: tz }).format(0);
    zone = tz;
  } catch (_) {
    // Unknown zone id: keep the browser's.
  }
}
export const getZone = () => zone;

// ---- day keys (yyyy-MM-dd, the phone's local calendar day) ----

const KEY_RE = /^\d{4}-\d{2}-\d{2}$/;
export const isDayKey = (k) => typeof k === 'string' && KEY_RE.test(k) && !Number.isNaN(keyToUtc(k));

/** Calendar arithmetic on keys runs in UTC, where every day is 24 h, so DST never shifts a key. */
function keyToUtc(k) {
  const [y, m, d] = k.split('-').map(Number);
  const t = Date.UTC(y, m - 1, d);
  const back = new Date(t);
  return back.getUTCFullYear() === y && back.getUTCMonth() === m - 1 && back.getUTCDate() === d ? t : NaN;
}
function utcToKey(t) {
  return new Date(t).toISOString().slice(0, 10);
}
export const addDays = (k, n) => utcToKey(keyToUtc(k) + n * 86400000);
export const diffDays = (a, b) => Math.round((keyToUtc(b) - keyToUtc(a)) / 86400000);
/** Monday = 0 … Sunday = 6, the app's week. */
export const weekdayIndex = (k) => (new Date(keyToUtc(k)).getUTCDay() + 6) % 7;
export const weekStart = (k) => addDays(k, -weekdayIndex(k));
export function range(from, to) {
  const out = [];
  for (let k = from; k <= to; k = addDays(k, 1)) out.push(k);
  return out;
}

export function todayKey() {
  return dayKeyOf(Date.now());
}
export function dayKeyOf(ms) {
  const parts = new Intl.DateTimeFormat('en-CA', { timeZone: zone, year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(new Date(ms));
  const get = (t) => parts.find((p) => p.type === t).value;
  return `${get('year')}-${get('month')}-${get('day')}`;
}

// Formatting a day key: render the UTC noon of that date in UTC, so the label is the key's own date.
function keyFmt(k, opts) {
  return new Intl.DateTimeFormat(undefined, { timeZone: 'UTC', ...opts }).format(new Date(keyToUtc(k) + 12 * 3600000));
}
export const fmtDayLong = (k) => keyFmt(k, { weekday: 'long', day: 'numeric', month: 'long' });
export const fmtDayLongYear = (k) => keyFmt(k, { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' });
export const fmtDayShort = (k) => keyFmt(k, { weekday: 'short', day: 'numeric', month: 'short' });
export const fmtWeekday = (k) => keyFmt(k, { weekday: 'short' });
export const fmtWeekdayNarrow = (k) => keyFmt(k, { weekday: 'narrow' });
export const fmtDayMonth = (k) => keyFmt(k, { day: 'numeric', month: 'short' });
/** A Monday–Sunday week: "30 Nov – 6 Dec" (the browser's locale decides the order). */
export function fmtWeekRange(from, to, withYear = false) {
  const f = new Intl.DateTimeFormat(undefined, { timeZone: 'UTC', day: 'numeric', month: 'short', ...(withYear ? { year: 'numeric' } : {}) });
  const a = new Date(keyToUtc(from) + 12 * 3600000);
  const b = new Date(keyToUtc(to) + 12 * 3600000);
  return typeof f.formatRange === 'function' ? f.formatRange(a, b) : `${f.format(a)} – ${f.format(b)}`;
}

// ---- instants (epoch ms) in the phone's zone ----

const validMs = (ms) => typeof ms === 'number' && Number.isFinite(ms);
export function fmtTime(ms) {
  if (!validMs(ms)) return '—';
  return new Intl.DateTimeFormat(undefined, { timeZone: zone, hour: 'numeric', minute: '2-digit' }).format(new Date(ms));
}
export function fmtDateTime(ms) {
  if (!validMs(ms)) return '—';
  return new Intl.DateTimeFormat(undefined, {
    timeZone: zone, weekday: 'short', day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit', timeZoneName: 'short',
  }).format(new Date(ms));
}
export function fmtRelative(ms) {
  if (!validMs(ms)) return '—';
  const sec = Math.round((ms - Date.now()) / 1000);
  const rtf = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' });
  const abs = Math.abs(sec);
  if (abs < 45) return rtf.format(0, 'second').replace(/^\w/, (c) => c.toUpperCase());
  if (abs < 3600) return rtf.format(Math.round(sec / 60), 'minute');
  if (abs < 86400) return rtf.format(Math.round(sec / 3600), 'hour');
  return rtf.format(Math.round(sec / 86400), 'day');
}

// ---- numbers ----

export const num = (v) => (typeof v === 'number' && Number.isFinite(v) ? v : null);
export function fmtInt(v) {
  const n = num(v);
  return n === null ? '—' : new Intl.NumberFormat(undefined, { maximumFractionDigits: 0 }).format(n);
}
export function fmtDec(v, digits = 1) {
  const n = num(v);
  return n === null ? '—' : new Intl.NumberFormat(undefined, { minimumFractionDigits: digits, maximumFractionDigits: digits }).format(n);
}
export function fmtMaxDec(v, digits = 1) {
  const n = num(v);
  return n === null ? '—' : new Intl.NumberFormat(undefined, { maximumFractionDigits: digits }).format(n);
}
export function fmtCompact(v) {
  const n = num(v);
  return n === null ? '—' : new Intl.NumberFormat(undefined, { notation: 'compact', maximumFractionDigits: 1 }).format(n);
}
/** 480 → "8:00" */
export function fmtPace(sec) {
  const n = num(sec);
  if (n === null) return '—';
  const s = Math.round(n);
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}
/** 74.2 → "1h 14m" / 42 → "42 min" */
export function fmtMinutes(min) {
  const n = num(min);
  if (n === null) return '—';
  const m = Math.round(n);
  if (m < 60) return `${m} min`;
  return `${Math.floor(m / 60)}h ${String(m % 60).padStart(2, '0')}m`;
}
/**
 * Compact minutes, as the Coach words them: 35 → "35m", 120 → "2h", 65 → "1h 05m".
 * round: 'round' (default), 'floor' (progress, so 119.6 never reads as "2h") or 'ceil' (time to go).
 */
export function fmtHm(min, round = 'round') {
  const n = num(min);
  if (n === null) return '—';
  const m = Math.max(0, Math[round](n));
  if (m < 60) return `${m}m`;
  const rest = m % 60;
  return rest ? `${Math.floor(m / 60)}h ${String(rest).padStart(2, '0')}m` : `${m / 60}h`;
}
export const fmtKm = (km) => fmtMaxDec(km, 2);

// ---- names ----

const SOURCES = {
  'com.garmin.android.apps.connectmobile': 'Garmin',
  'com.hevy': 'Hevy',
  'com.google.android.apps.fitness': 'Google Fit',
  'com.strava': 'Strava',
  'com.bruhascended.fitapp': 'Fitter',
  android: 'Phone',
  'com.myfitnesspal.android': 'MyFitnessPal',
  'com.sec.android.app.shealth': 'Samsung Health',
};
export function sourceName(pkg) {
  if (typeof pkg !== 'string' || !pkg) return 'Unknown app';
  return SOURCES[pkg] || pkg;
}

/** CloudKeys.unsafe(): "%00" is the empty string, %XX (uppercase hex) is one char. */
export function decodeKey(key) {
  if (key === '%00') return '';
  return String(key).replace(/%([0-9A-F]{2})/g, (_, hex) => String.fromCharCode(parseInt(hex, 16)));
}

/** "strength_training" → "Strength training" */
export function humanSnake(v) {
  if (typeof v !== 'string' || !v) return 'Workout';
  const t = v.replace(/_/g, ' ').trim();
  return t.charAt(0).toUpperCase() + t.slice(1);
}
/** "StrengthTraining" → "Strength training" */
export function humanPascal(v) {
  if (typeof v !== 'string' || !v) return '—';
  const t = v.replace(/([a-z0-9])([A-Z])/g, '$1 $2').replace(/([A-Z])([A-Z][a-z])/g, '$1 $2');
  return t.charAt(0).toUpperCase() + t.slice(1).toLowerCase();
}

/** Short names for HC exercise types (CoachDayDetailMapper.typeName). */
const EXERCISE_NAMES = { 56: 'Run', 57: 'Treadmill run', 70: 'Strength session', 81: 'Strength session', 13: 'Strength session', 79: 'Walk', 8: 'Ride', 9: 'Ride', 37: 'Hike', 74: 'Swim', 73: 'Swim', 83: 'Yoga', 36: 'HIIT' };
/** The type's short name, else the given type string ("strength_training" or "StrengthTraining"). */
export function exerciseName(type, fallback) {
  if (EXERCISE_NAMES[type]) return EXERCISE_NAMES[type];
  if (typeof fallback !== 'string' || !fallback) return 'Workout';
  return /[_\s]/.test(fallback) || fallback === fallback.toLowerCase() ? humanSnake(fallback) : humanPascal(fallback);
}

export const MEALS = ['Breakfast', 'Brunch', 'Lunch', 'EveningSnack', 'Dinner', 'LateNightSnack', 'Other'];
const MEAL_NAMES = { Breakfast: 'Breakfast', Brunch: 'Brunch', Lunch: 'Lunch', EveningSnack: 'Evening snack', Dinner: 'Dinner', LateNightSnack: 'Late-night snack', Other: 'Other' };
export const mealName = (m) => MEAL_NAMES[m] || 'Other';

const UNITS = { Whole: 'whole', Serving: 'serving', Slice: 'slice', Cup: 'cup', Can: 'can', Gram: 'g', Milliliter: 'ml', Kilogram: 'kg', Liter: 'l', Gallon: 'gal', Tablespoon: 'tbsp', Teaspoon: 'tsp', Pound: 'lb', Pint: 'pt' };
const PLURAL = new Set(['Whole', 'Serving', 'Slice', 'Cup', 'Can']);
export function fmtQuantity(q, unit) {
  const n = num(q);
  const u = UNITS[unit] || (typeof unit === 'string' ? unit : '');
  if (n === null) return u;
  const plural = PLURAL.has(unit) && n !== 1 && unit !== 'Whole' ? 's' : '';
  return `${fmtMaxDec(n, 2)} ${u}${plural}`.trim();
}

export const NUTRIENT_NAMES = { Protein: 'Protein', Carbs: 'Carbs', Fat: 'Fat', AddedSugar: 'Added sugar', SaturatedFat: 'Saturated fat', Sodium: 'Sodium', Thc: 'THC', Alcohol: 'Alcohol' };

export const plural = (n, one, many) => (n === 1 ? one : many);
