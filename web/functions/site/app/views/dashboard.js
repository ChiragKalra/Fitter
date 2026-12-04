// Dashboard: today at a glance and the last 7 or 30 days.
// Per day it reads days/{d}/journal/totals, days/{d}/hc/totals/all, days/{d}/hc/sessions,
// days/{d}/journal/weight and days/{d}/journal/score — never the whole day node.
//
// One source per figure, never two added together (docs/cloud-sync.md):
//  - energy in:  journal/totals/food.kcal
//  - energy out: journal/totals/activity.kcal (Fitter's total, resting included), else
//                hc/totals/all.totalKcal — two estimates of the same thing, so one or the other
//  - steps, distance: hc/totals/all (Health Connect's de-duplicated figures), else journal totals
//  - active minutes: the union of the day's hc/sessions intervals, so a Google Fit mirror of a
//                Garmin run is not counted twice; else journal/totals/activity.durationMs
//  - weight: the day's last journal/weight entry (imported weights are the same records as hc/weight)

import { h } from '../dom.js';
import { dayParts, entries, setting } from '../data.js';
import { barChart, lineChart } from '../charts.js';
import { addDays, fmtDayShort, fmtDec, fmtInt, fmtKm, fmtMinutes, fmtDayMonth, fmtWeekday, num, range, todayKey } from '../format.js';
import { card, guarded, nothingSynced, stat } from './common.js';

let span = 7;

export function renderDashboard(container, ctx) {
  const { base } = ctx;
  if (!base.synced) {
    container.replaceChildren(nothingSynced());
    return;
  }
  const todayBox = h('div');
  const toggle = h('div', { class: 'segmented', role: 'group', 'aria-label': 'Range' });
  const charts = h('div');
  container.replaceChildren(todayBox, h('div', { class: 'filter-row' }, h('h2', { class: 'section-h' }, 'Trends'), toggle), charts);

  const today = todayKey();
  const drawToggle = () => {
    toggle.replaceChildren(...[7, 30].map((n) => h('button', {
      type: 'button',
      class: n === span ? 'seg on' : 'seg',
      'aria-pressed': n === span ? 'true' : 'false',
      on: { click: () => { span = n; drawToggle(); drawCharts(); } },
    }, `${n} days`)));
  };
  const drawCharts = () => guarded(charts, async () => chartsFor(await loadDays(range(addDays(today, -(span - 1)), today)), base.settings, today));
  drawToggle();
  guarded(todayBox, async () => todayTiles(await loadDays(range(addDays(today, -29), today)), base.settings, today));
  drawCharts();
}

async function loadDays(dates) {
  const [totals, hcAll, sessions, weights, scores] = await Promise.all([
    dayParts(dates, 'journal/totals'),
    dayParts(dates, 'hc/totals/all'),
    dayParts(dates, 'hc/sessions'),
    dayParts(dates, 'journal/weight'),
    dayParts(dates, 'journal/score'),
  ]);
  return dates.map((d) => metricsOf(d, totals[d], hcAll[d], sessions[d], weights[d], scores[d]));
}

function unionMinutes(sessions) {
  const spans = entries(sessions)
    .map(([, s]) => [num(s.start), num(s.end)])
    .filter(([a, b]) => a !== null && b !== null && b > a)
    .sort((x, y) => x[0] - y[0]);
  let total = 0;
  let cur = null;
  for (const [a, b] of spans) {
    if (!cur || a > cur[1]) {
      if (cur) total += cur[1] - cur[0];
      cur = [a, b];
    } else cur[1] = Math.max(cur[1], b);
  }
  if (cur) total += cur[1] - cur[0];
  return spans.length ? total / 60000 : null;
}

function metricsOf(date, totals, hcAll, sessions, weight, score) {
  const food = totals && totals.food;
  const act = totals && totals.activity;
  const kin = num(food && food.kcal);
  const outJ = num(act && act.kcal);
  const outHc = num(hcAll && hcAll.totalKcal);
  const w = entries(weight && weight.entries).map(([, v]) => v).filter((v) => num(v.kg) !== null).sort((a, b) => (num(a.timeMs) ?? 0) - (num(b.timeMs) ?? 0));
  const distM = num(hcAll && hcAll.distanceM);
  return {
    date,
    kcalIn: kin,
    kcalOut: outJ ?? outHc,
    outSource: outJ !== null ? 'Fitter' : outHc !== null ? 'Health Connect' : null,
    steps: num(hcAll && hcAll.steps) ?? num(act && act.steps),
    distanceKm: distM !== null ? distM / 1000 : num(act && act.distanceKm),
    activeMin: unionMinutes(sessions) ?? (num(act && act.durationMs) !== null ? act.durationMs / 60000 : null),
    weight: w.length ? w[w.length - 1].kg : null,
    score: num(score && score.total),
  };
}

function todayTiles(days, settings, today) {
  const t = days[days.length - 1];
  const lastWeight = [...days].reverse().find((d) => d.weight !== null);
  const firstWeight = days.find((d) => d.weight !== null);
  const goalIn = num(setting(settings, 'GOAL_CALORIE_CONSUMPTION'));
  const goalSteps = num(setting(settings, 'GOAL_STEPS'));
  const goalMin = num(setting(settings, 'GOAL_DURATION'));
  const net = t.kcalIn !== null && t.kcalOut !== null ? t.kcalIn - t.kcalOut : null;
  const delta = lastWeight && firstWeight && lastWeight !== firstWeight ? lastWeight.weight - firstWeight.weight : null;
  const nothing = [t.kcalIn, t.kcalOut, t.steps, t.distanceKm, t.activeMin].every((v) => v === null);
  return card('Today',
    h('div', { class: 'stats' },
      stat('Eaten', t.kcalIn !== null ? `${fmtInt(t.kcalIn)} kcal` : '—', goalIn ? `goal ${fmtInt(goalIn)}` : null),
      stat('Burned so far', t.kcalOut !== null ? `${fmtInt(t.kcalOut)} kcal` : '—', t.outSource ? `${t.outSource} estimate` : null),
      stat('Net', net !== null ? `${net > 0 ? '+' : net < 0 ? '−' : ''}${fmtInt(Math.abs(net))} kcal` : '—', net !== null ? 'eaten − burned' : null),
      stat('Steps', fmtInt(t.steps), goalSteps ? `goal ${fmtInt(goalSteps)}` : null),
      stat('Distance', t.distanceKm !== null ? `${fmtKm(t.distanceKm)} km` : '—'),
      stat('Active', t.activeMin !== null ? fmtMinutes(t.activeMin) : '—', goalMin ? `goal ${fmtMinutes(goalMin)}` : null),
      stat('Weight', lastWeight ? `${fmtDec(lastWeight.weight, 1)} kg` : '—', lastWeight ? (lastWeight.date === today ? 'today' : fmtDayShort(lastWeight.date)) + (delta !== null ? ` · ${delta > 0 ? '+' : delta < 0 ? '−' : '±'}${fmtDec(Math.abs(delta), 1)} kg in 30 days` : '') : 'none in 30 days')),
    nothing ? h('p', { class: 'muted small' }, 'Nothing recorded yet today.') : null);
}

function chartsFor(days, settings, today) {
  const n = days.length;
  const points = days.map((d) => ({
    label: n <= 7 ? fmtWeekday(d.date) : fmtDayMonth(d.date),
    full: fmtDayShort(d.date) + (d.date === today ? ' (so far)' : ''),
    dim: d.date === today,
  }));
  const with_ = (key) => days.map((d, i) => ({ ...points[i], value: d[key] }));
  const has = (key) => days.some((d) => d[key] !== null);
  if (!['kcalIn', 'kcalOut', 'steps', 'distanceKm', 'activeMin', 'weight', 'score'].some(has)) {
    return card(null, h('p', { class: 'day-empty' }, `Nothing recorded in the last ${n} days.`));
  }
  const avg = (key) => {
    const v = days.filter((d) => d.date !== today && d[key] !== null).map((d) => d[key]);
    return v.length ? v.reduce((a, b) => a + b, 0) / v.length : null;
  };
  const weights = days.filter((d) => d.weight !== null);
  const wDelta = weights.length > 1 ? weights[weights.length - 1].weight - weights[0].weight : null;
  const sub = (text) => h('p', { class: 'chart-sub' }, text);

  return h('div', { class: 'chart-grid' },
    card('Energy in vs out',
      sub(`kcal per day · average eaten ${fmtInt(avg('kcalIn'))}, burned ${fmtInt(avg('kcalOut'))} (full days only)`),
      lineChart({
        points,
        series: [
          { name: 'Eaten', cls: 'series-2', values: days.map((d) => d.kcalIn) },
          { name: 'Burned', cls: 'series-1', values: days.map((d) => d.kcalOut) },
        ],
        ariaLabel: `Energy eaten and burned per day, last ${n} days`,
        unit: 'kcal',
      }),
      h('p', { class: 'muted small' }, 'Burned is Fitter’s estimate of total energy out (workouts, active and resting energy, digestion). Today is still in progress.')),
    card('Steps',
      sub(`Health Connect’s de-duplicated count · average ${fmtInt(avg('steps'))}`),
      barChart({ points: with_('steps'), ariaLabel: `Steps per day, last ${n} days`, unit: 'steps', goal: num(setting(settings, 'GOAL_STEPS')) })),
    card('Distance',
      sub(`km per day · average ${fmtKm(avg('distanceKm'))} km`),
      barChart({ points: with_('distanceKm'), ariaLabel: `Distance per day in km, last ${n} days`, unit: 'km', fmt: (v) => fmtKm(v) })),
    card('Active minutes',
      sub('time in recorded sessions, overlaps counted once'),
      barChart({ points: with_('activeMin'), ariaLabel: `Active minutes per day, last ${n} days`, unit: 'min', goal: num(setting(settings, 'GOAL_DURATION')) })),
    card('Weight',
      sub(wDelta !== null ? `kg · ${wDelta > 0 ? '+' : wDelta < 0 ? '−' : '±'}${fmtDec(Math.abs(wDelta), 1)} kg over ${n} days` : weights.length ? 'kg' : 'no weights in this range'),
      weights.length ? lineChart({ points, series: [{ name: 'Weight', cls: 'series-1', values: days.map((d) => d.weight) }], ariaLabel: `Weight in kg, last ${n} days`, unit: 'kg', fmt: (v) => fmtDec(v, 1), zero: false, connect: true }) : null),
    card('Daily score',
      sub('0–100, as scored in Fitter'),
      barChart({ points: with_('score'), ariaLabel: `Daily score, last ${n} days`, unit: 'points', cls: 'series-3' })),
  );
}
