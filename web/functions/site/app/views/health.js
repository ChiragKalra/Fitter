// Health (per day): the Health Connect archive at days/{d}/hc — sessions with what each gave the
// Coach's weekly minimums, hourly steps (hourly/{HH}/all), day totals (totals/all), a per-app
// table (totals/bySource — shown side by side, never summed), nutrition and weight records.

import { h } from '../dom.js';
import { dayPart, entries, list } from '../data.js';
import { barChart } from '../charts.js';
import {
  decodeKey, exerciseName, fmtDec, fmtHm, fmtInt, fmtKm, fmtMaxDec, fmtMinutes, fmtPace, fmtTime, humanPascal, humanSnake, num,
  sourceName,
} from '../format.js';
import { card, dayEmpty, dayNav, guarded, note, nothingSynced, stat } from './common.js';
import { breakdownText } from './coach-text.js';

export function renderHealth(container, ctx) {
  const { base, date } = ctx;
  if (!base.synced) {
    container.replaceChildren(nothingSynced());
    return;
  }
  const body = h('div', { class: 'stack' });
  container.replaceChildren(dayNav(date, 'health'), body);
  guarded(body, async () => {
    const hc = await dayPart(date, 'hc');
    if (!hc) {
      return [card(null, dayEmpty('No Health Connect data archived for this day.'),
        h('p', { class: 'muted small' }, 'The phone uploads the last 120 days on its first sync and refreshes the last 21 after that. Older days stay as they were last uploaded.'))];
    }
    return [totalsCard(hc.totals), hourlyCard(hc.hourly), sessionsCard(hc.sessions), sourcesCard(hc.totals), nutritionCard(hc.nutrition), weightCard(hc.weight)].filter(Boolean);
  });
}

function totalsCard(totals) {
  const all = (totals && totals.all) || {};
  return card('Day totals',
    h('div', { class: 'stats' },
      stat('Steps', fmtInt(all.steps)),
      stat('Distance', num(all.distanceM) !== null ? `${fmtKm(all.distanceM / 1000)} km` : '—'),
      stat('Total energy', num(all.totalKcal) !== null ? `${fmtInt(all.totalKcal)} kcal` : '—'),
      stat('Active energy', num(all.activeKcal) !== null ? `${fmtInt(all.activeKcal)} kcal` : '—')),
    note('Health Connect’s own de-duplicated totals: overlaps between apps are resolved by your data-source priority.', 'small'));
}

function hourlyCard(hourly) {
  const points = Array.from({ length: 24 }, (_, hr) => {
    const hh = String(hr).padStart(2, '0');
    const all = hourly && hourly[hh] && hourly[hh].all;
    return { label: hr % 3 === 0 ? String(hr) : '', full: `${hh}:00–${hh}:59`, value: all ? num(all.steps) : null };
  });
  if (!points.some((p) => p.value)) return card('Steps by hour', dayEmpty('No steps recorded.'));
  return card('Steps by hour',
    h('p', { class: 'chart-sub' }, 'Health Connect’s de-duplicated steps, per local hour'),
    barChart({ points, ariaLabel: 'Steps per hour of the day', unit: 'steps', height: 170 }));
}

function sessionsCard(sessions) {
  const rows = entries(sessions).map(([k, v]) => ({ id: decodeKey(k), ...v })).sort((a, b) => (num(a.start) ?? 0) - (num(b.start) ?? 0));
  if (!rows.length) return card('Exercise sessions', dayEmpty('No exercise sessions.'));
  return card('Exercise sessions',
    h('ul', { class: 'session-list' }, rows.map(sessionRow)),
    note('Every app’s own record is kept, so one workout can appear twice — e.g. Google Fit mirrors Garmin runs. The Coach counts overlapping time once.', 'small'));
}

function sessionRow(sess) {
  const name = typeof sess.title === 'string' && sess.title ? sess.title : exerciseName(sess.exerciseType, sess.type);
  const km = num(sess.distanceM) !== null ? sess.distanceM / 1000 : null;
  const metrics = [
    km !== null ? `${fmtKm(km)} km` : null,
    num(sess.paceSecPerKm) !== null ? `${fmtPace(sess.paceSecPerKm)} /km` : null,
    num(sess.durationMin) !== null ? fmtMinutes(sess.durationMin) : null,
  ].filter(Boolean).join(' · ');
  const extra = [
    humanSnake(sess.type),
    typeof sess.recordingMethod === 'string' ? `recorded: ${sess.recordingMethod}` : null,
    list(sess.laps).length ? `${list(sess.laps).length} laps` : null,
    list(sess.segments).length ? `${list(sess.segments).length} segments` : null,
  ].filter(Boolean).join(' · ');
  return h('li', { class: 'session' },
    h('div', { class: 'session-body' },
      h('div', { class: 'session-title' }, name),
      h('div', { class: 'muted small' }, [sourceName(sess.source), `${fmtTime(sess.start)}–${fmtTime(sess.end)}`].join(' · ')),
      metrics ? h('div', { class: 'small' }, metrics) : null,
      coachLine(sess.coach),
      h('div', { class: 'muted small' }, extra),
      typeof sess.notes === 'string' && sess.notes ? h('div', { class: 'small session-notes' }, sess.notes) : null));
}

/**
 * What the session gave the Coach's weekly minimums. Absent for sessions the Coach ignores
 * (e.g. ones Fitter wrote itself), and for days archived before the weekly Coach, whose old
 * per-day verdicts no longer mean anything.
 */
function coachLine(c) {
  if (!c || typeof c !== 'object' || (c.kind !== 'strength' && c.kind !== 'cardio')) return null;
  const counted = num(c.counted) ?? 0;
  if (counted < 0.05) return h('span', { class: 'verdict muted' }, 'Coach: overlaps another session — counted once');
  return h('span', { class: 'verdict' }, `Coach: ${breakdownText(c) || fmtHm(counted)}`);
}

function sourcesCard(totals) {
  const rows = entries(totals && totals.bySource).map(([k, v]) => ({ src: decodeKey(k), ...v })).sort((a, b) => (num(b.steps) ?? -1) - (num(a.steps) ?? -1));
  if (!rows.length) return null;
  const cell = (v, f) => h('td', { class: 'num' }, num(v) === null ? '—' : f(v));
  return card('By app',
    h('p', { class: 'overlap', role: 'note' }, h('strong', null, 'Sources overlap — don’t add these up. '), 'Garmin, Google Fit and the phone count the same steps, and Google Fit mirrors Garmin’s distance. Use the day totals above, or the highest single app.'),
    h('div', { class: 'table-wrap' },
      h('table', { class: 'data' },
        h('thead', null, h('tr', null,
          h('th', { scope: 'col' }, 'App'),
          h('th', { scope: 'col', class: 'num' }, 'Steps'),
          h('th', { scope: 'col', class: 'num' }, 'km'),
          h('th', { scope: 'col', class: 'num' }, 'Total kcal'),
          h('th', { scope: 'col', class: 'num' }, 'Active kcal'))),
        h('tbody', null, rows.map((r) => h('tr', null,
          h('th', { scope: 'row' }, sourceName(r.src)),
          cell(r.steps, fmtInt),
          cell(r.distanceM, (v) => fmtKm(v / 1000)),
          cell(r.totalKcal, fmtInt),
          cell(r.activeKcal, fmtInt)))))));
}

const NUTRIENTS_SHOWN = [['proteinG', 'P'], ['totalCarbohydrateG', 'C'], ['totalFatG', 'F']];

function nutritionCard(nutrition) {
  const rows = entries(nutrition).map(([, v]) => v).sort((a, b) => (num(a.time) ?? 0) - (num(b.time) ?? 0));
  if (!rows.length) return null;
  return card('Nutrition records',
    h('ul', { class: 'rows' }, rows.map((n) => {
      const nut = n.nutrients && typeof n.nutrients === 'object' ? n.nutrients : {};
      const macros = NUTRIENTS_SHOWN.filter(([k]) => num(nut[k]) !== null).map(([k, l]) => `${l} ${fmtMaxDec(nut[k], 1)} g`).join(' · ');
      const others = Object.keys(nut).filter((k) => k !== 'energyKcal' && !NUTRIENTS_SHOWN.some(([x]) => x === k)).length;
      return h('li', { class: 'row' },
        h('div', { class: 'row-main' },
          h('div', { class: 'row-title' }, typeof n.name === 'string' && n.name ? n.name : 'Unnamed meal'),
          h('div', { class: 'muted small' }, [fmtTime(num(n.time)), typeof n.mealType === 'string' ? humanPascal(n.mealType) : null, sourceName(n.source)].filter(Boolean).join(' · ')),
          macros ? h('div', { class: 'small' }, macros + (others ? ` · +${others} more nutrients` : '')) : null),
        h('div', { class: 'row-side' }, h('div', { class: 'row-value' }, num(nut.energyKcal) !== null ? `${fmtInt(nut.energyKcal)} kcal` : '—')));
    })),
    note('Fitter writes its own food log to Health Connect, and imports other apps’ meals into its journal, so these overlap with the Journal’s food list.', 'small'));
}

function weightCard(weight) {
  const rows = entries(weight).map(([, v]) => v).sort((a, b) => (num(a.time) ?? 0) - (num(b.time) ?? 0));
  if (!rows.length) return null;
  return card('Weight records', h('ul', { class: 'rows' }, rows.map((w) => h('li', { class: 'row' },
    h('div', { class: 'row-main' }, h('div', { class: 'row-title' }, `${fmtDec(w.kg, 1)} kg`), h('div', { class: 'muted small' }, [fmtTime(num(w.time)), sourceName(w.source)].join(' · ')))))));
}
