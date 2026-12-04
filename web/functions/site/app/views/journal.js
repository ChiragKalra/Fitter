// Journal (per day): food by meal with kcal and macros, activity rows (estimates labelled as such),
// weights and the daily score. Reads days/{d}/journal (food, activity, weight, score, totals).

import { h } from '../dom.js';
import { dayPart, entries, setting } from '../data.js';
import {
  fmtDec, fmtInt, fmtKm, fmtMaxDec, fmtMinutes, fmtQuantity, fmtTime, humanPascal, MEALS, mealName, num,
  NUTRIENT_NAMES,
} from '../format.js';
import { card, chip, dayEmpty, dayNav, guarded, note, nothingSynced } from './common.js';

const SOURCE_CHIP = {
  fitter: ['Fitter', 'src-fitter'],
  healthConnect: ['Health Connect', 'src-hc'],
  estimate: ['Estimate', 'src-est'],
};
const sourceChip = (src) => {
  const [t, c] = SOURCE_CHIP[src] || [typeof src === 'string' ? src : 'Unknown', ''];
  return chip(t, c);
};

const ESTIMATES = {
  ActiveEnergy: ['Active energy outside workouts', 'Health Connect active energy not attributed to any session.'],
  PassiveEnergy: ['Resting energy', 'From the BMR and NEAT set in Fitter’s settings — not measured.'],
  ThermicEffectOfFood: ['Digesting food (TEF)', 'Estimated from the day’s food macros.'],
};

export function renderJournal(container, ctx) {
  const { base, date } = ctx;
  if (!base.synced) {
    container.replaceChildren(nothingSynced());
    return;
  }
  const body = h('div', { class: 'stack' });
  container.replaceChildren(dayNav(date, 'journal'), body);
  guarded(body, async () => {
    const j = (await dayPart(date, 'journal')) || {};
    const blocks = [scoreCard(j.score), foodCard(j.food, j.totals, base.settings), activityCard(j.activity), weightCard(j.weight)];
    if (!j.food && !j.activity && !j.weight && !j.score) {
      return [card(null, dayEmpty('Nothing in the journal for this day.'), h('p', { class: 'muted small' }, 'Food, workouts, weights and the daily score logged in Fitter (or imported from Health Connect) show up here.'))];
    }
    return blocks.filter(Boolean);
  });
}

// ---- food ----

function macroLine(nutrients) {
  if (!nutrients || typeof nutrients !== 'object') return null;
  const parts = ['Protein', 'Carbs', 'Fat']
    .filter((k) => num(nutrients[k]) !== null)
    .map((k) => `${k.charAt(0)} ${fmtMaxDec(nutrients[k], 1)} g`);
  return parts.length ? parts.join(' · ') : null;
}

function foodCard(food, totals, settings) {
  const list = entries(food && food.entries).map(([k, v]) => ({ key: k, ...v }));
  if (!list.length) return card('Food', dayEmpty('No food logged.'));

  // Day totals: journal/totals/food when present (Fitter keeps it current), else the entries' sum.
  let kcal = num(totals && totals.food && totals.food.kcal);
  let nutrients = totals && totals.food && totals.food.nutrientsG;
  if (kcal === null) {
    kcal = list.reduce((a, e) => a + (num(e.kcal) ?? 0), 0);
    nutrients = {};
    for (const e of list) for (const [n, g] of Object.entries(e.nutrientsG || {})) if (num(g) !== null) nutrients[n] = (nutrients[n] || 0) + g;
  }
  const goalKcal = num(setting(settings, 'GOAL_CALORIE_CONSUMPTION'));
  const goals = { Protein: num(setting(settings, 'GOAL_PROTEIN')), Carbs: num(setting(settings, 'GOAL_CARBS')), Fat: num(setting(settings, 'GOAL_FAT')) };

  const macroTiles = ['Protein', 'Carbs', 'Fat'].map((n) => {
    const g = nutrients && num(nutrients[n]);
    return h('div', { class: 'macro' },
      h('div', { class: 'stat-label' }, n),
      h('div', { class: 'macro-value' }, g === null ? '—' : `${fmtMaxDec(g, 0)} g`),
      goals[n] ? h('div', { class: 'stat-sub' }, `of ${fmtInt(goals[n])} g`) : null);
  });
  const extras = Object.entries(nutrients || {})
    .filter(([n, g]) => !['Protein', 'Carbs', 'Fat'].includes(n) && num(g) !== null && g > 0)
    .map(([n, g]) => `${NUTRIENT_NAMES[n] || humanPascal(n)} ${fmtMaxDec(g, n === 'Sodium' ? 2 : 1)} g`);

  const byMeal = new Map();
  for (const e of list) {
    const m = MEALS.includes(e.meal) ? e.meal : 'Other';
    if (!byMeal.has(m)) byMeal.set(m, []);
    byMeal.get(m).push(e);
  }
  const groups = MEALS.filter((m) => byMeal.has(m)).map((m) => {
    const items = byMeal.get(m).sort((a, b) => (num(a.timeMs) ?? 0) - (num(b.timeMs) ?? 0));
    const sum = items.reduce((a, e) => a + (num(e.kcal) ?? 0), 0);
    return h('section', { class: 'meal' },
      h('div', { class: 'meal-head' }, h('h3', null, mealName(m)), h('span', { class: 'muted small' }, `${fmtInt(sum)} kcal`)),
      h('ul', { class: 'rows' }, items.map(foodRow)));
  });

  return card('Food',
    h('div', { class: 'food-total' },
      h('div', null,
        h('div', { class: 'stat-label' }, 'Eaten'),
        h('div', { class: 'big-value' }, `${fmtInt(kcal)} kcal`),
        goalKcal ? h('div', { class: 'stat-sub' }, `goal ${fmtInt(goalKcal)} kcal`) : null),
      h('div', { class: 'macros' }, macroTiles)),
    extras.length ? h('p', { class: 'muted small' }, extras.join(' · ')) : null,
    groups,
    note('Imported entries are the same records as the Health Connect archive’s nutrition list — they aren’t added twice.', 'small'));
}

function foodRow(e) {
  const name = typeof e.name === 'string' && e.name ? e.name : (e.food && typeof e.food.key === 'string' ? e.food.key : 'Food');
  const qty = e.source === 'healthConnect' ? '1 meal' : fmtQuantity(e.quantity, e.unit);
  return h('li', { class: 'row' },
    h('div', { class: 'row-main' },
      h('div', { class: 'row-title' }, name),
      h('div', { class: 'muted small' }, [qty, fmtTime(num(e.timeMs))].filter(Boolean).join(' · ')),
      macroLine(e.nutrientsG) ? h('div', { class: 'small' }, macroLine(e.nutrientsG)) : null),
    h('div', { class: 'row-side' }, h('div', { class: 'row-value' }, `${fmtInt(e.kcal)} kcal`), sourceChip(e.source)));
}

// ---- activity ----

function activityCard(activity) {
  const list = entries(activity && activity.entries).map(([k, v]) => ({ key: k, ...v }));
  if (!list.length) return card('Activity', dayEmpty('No activity recorded.'));
  const workouts = list.filter((e) => e.source !== 'estimate').sort((a, b) => (num(a.startMs) ?? 0) - (num(b.startMs) ?? 0));
  const estimates = list.filter((e) => e.source === 'estimate');
  const t = activity.totals || {};

  const tiles = h('div', { class: 'stats' },
    statTile('Energy out', num(t.kcal) !== null ? `${fmtInt(t.kcal)} kcal` : '—', 'rows added up, resting included'),
    statTile('Duration', num(t.durationMs) !== null ? fmtMinutes(t.durationMs / 60000) : '—'),
    statTile('Distance', num(t.distanceKm) !== null ? `${fmtKm(t.distanceKm)} km` : '—'),
    statTile('Steps', num(t.steps) !== null ? fmtInt(t.steps) : '—'));

  return card('Activity',
    tiles,
    workouts.length ? h('h3', { class: 'sub-head' }, 'Workouts') : null,
    workouts.length ? h('ul', { class: 'rows' }, workouts.map(workoutRow)) : dayEmpty('No workouts.'),
    estimates.length ? h('h3', { class: 'sub-head' }, 'Energy estimates') : null,
    estimates.length ? note('Fitter’s estimates, not workouts: they fill in the rest of the day’s energy so the total covers everything you burned.', 'small') : null,
    estimates.length ? h('ul', { class: 'rows' }, estimates.map(estimateRow)) : null);
}

function statTile(label, value, sub) {
  return h('div', { class: 'stat' }, h('div', { class: 'stat-label' }, label), h('div', { class: 'stat-value' }, value), sub ? h('div', { class: 'stat-sub' }, sub) : null);
}

function workoutRow(e) {
  const meta = [
    fmtTime(num(e.startMs)),
    num(e.durationMs) !== null ? fmtMinutes(e.durationMs / 60000) : null,
    num(e.distanceKm) !== null ? `${fmtKm(e.distanceKm)} km` : null,
    num(e.steps) !== null ? `${fmtInt(e.steps)} steps` : null,
    num(e.intensity) !== null ? `intensity ${e.intensity}/5` : null,
  ].filter(Boolean).join(' · ');
  return h('li', { class: 'row' },
    h('div', { class: 'row-main' },
      h('div', { class: 'row-title' }, humanPascal(e.type)),
      h('div', { class: 'muted small' }, meta),
      e.source === 'healthConnect' ? h('div', { class: 'muted small' }, 'active energy only') : null),
    h('div', { class: 'row-side' }, h('div', { class: 'row-value' }, `${fmtInt(e.kcal)} kcal`), sourceChip(e.source)));
}

function estimateRow(e) {
  const [title, why] = ESTIMATES[e.type] || [humanPascal(e.type), 'Estimated by Fitter.'];
  return h('li', { class: 'row estimate' },
    h('div', { class: 'row-main' }, h('div', { class: 'row-title' }, title), h('div', { class: 'muted small' }, why)),
    h('div', { class: 'row-side' }, h('div', { class: 'row-value' }, `≈ ${fmtInt(e.kcal)} kcal`), sourceChip('estimate')));
}

// ---- weight ----

function weightCard(weight) {
  const list = entries(weight && weight.entries).map(([k, v]) => ({ key: k, ...v })).sort((a, b) => (num(a.timeMs) ?? 0) - (num(b.timeMs) ?? 0));
  if (!list.length) return null;
  return card('Weight', h('ul', { class: 'rows' }, list.map((w) => {
    const asEntered = w.unit === 'Pound' && num(w.value) !== null ? `${fmtDec(w.value, 1)} lb entered` : null;
    const unit = w.bodyUnit === 'cm' || w.bodyUnit === 'in' ? w.bodyUnit : '';
    const body = [num(w.chest) !== null ? `chest ${fmtMaxDec(w.chest, 1)} ${unit}` : null, num(w.waist) !== null ? `waist ${fmtMaxDec(w.waist, 1)} ${unit}` : null].filter(Boolean).join(' · ');
    return h('li', { class: 'row' },
      h('div', { class: 'row-main' },
        h('div', { class: 'row-title' }, `${fmtDec(w.kg, 1)} kg`),
        h('div', { class: 'muted small' }, [fmtTime(num(w.timeMs)), asEntered, body || null].filter(Boolean).join(' · '))),
      h('div', { class: 'row-side' }, sourceChip(w.source)));
  })));
}

// ---- score ----

const SCORE_PARTS = [['fitness', 'Fitness'], ['diet', 'Diet'], ['productivity', 'Productivity'], ['passion', 'Passion'], ['wellness', 'Wellness']];

function scoreCard(score) {
  if (!score || typeof score !== 'object') return null;
  const total = num(score.total);
  return card('Daily score',
    h('div', { class: 'score' },
      h('div', { class: 'score-total' }, h('span', { class: 'big-value' }, total === null ? '—' : fmtInt(total)), h('span', { class: 'muted' }, ' / 100')),
      h('ul', { class: 'score-parts' }, SCORE_PARTS.map(([k, label]) => {
        const v = num(score[k]);
        return h('li', null,
          h('span', { class: 'score-label' }, label),
          h('span', { class: 'score-dots', role: 'img', 'aria-label': `${label} ${v ?? 0} of 4` }, [0, 1, 2, 3].map((i) => h('span', { class: v !== null && i < v ? 'sdot on' : 'sdot' }))),
          h('span', { class: 'small muted' }, v === null ? '—' : `${v}/4`));
      }))),
    typeof score.note === 'string' && score.note ? h('blockquote', { class: 'score-note' }, score.note) : null,
    total !== null ? h('p', { class: 'muted small' }, 'Five parts, 0–4 each; the total is their sum × 5.') : null);
}
