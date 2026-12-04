// Coach tab: three weekly minimums — hypertrophy, zone 3+ cardio and zone 2 cardio — for one
// Monday–Sunday week, the sessions that fed them, and the recent weeks. Everything comes from the
// phone's `coach` node, loaded with the base; nothing here judges a session, it only shows the
// phone's numbers.
//
// Bars run from 0 to stretch × the minimum (2× by default), with a mark at the minimum. Their
// widths are set through the CSSOM (el.style.width), never a style attribute, so the CSP's
// style-src 'self' holds.

import { h, s } from '../dom.js';
import { setting } from '../data.js';
import { addDays, fmtDayShort, fmtHm, fmtInt, fmtRelative, fmtTime, num, sourceName, todayKey, weekStart, fmtWeekRange } from '../format.js';
import { card, chevron, chip, dayEmpty, nothingSynced, sectionLabel } from './common.js';
import {
  TARGETS, breakdownText, cardioNotes, isDuplicate, isLive, sessionName, streakText, summaryLine, targetState,
  targetsOf, weekOf, zonesLine,
} from './coach-text.js';

const RECENT = 12;
let selected = null; // the week on show, kept for the session so returning to the tab keeps your place
let showAll = false;

export function renderCoach(container, ctx) {
  const { base } = ctx;
  if (!base.synced) {
    container.replaceChildren(nothingSynced());
    return;
  }
  const coach = base.coach && typeof base.coach === 'object' ? base.coach : null;
  const targets = targetsOf(coach && coach.targets, {
    strength: num(setting(base.settings, 'COACH_TARGET_STRENGTH_MIN')),
    zone3: num(setting(base.settings, 'COACH_TARGET_ZONE3_MIN')),
    zone2: num(setting(base.settings, 'COACH_TARGET_ZONE2_MIN')),
  });
  const weeks = Object.entries(coach && coach.weeks && typeof coach.weeks === 'object' ? coach.weeks : {})
    .filter(([k, w]) => /^\d{4}-\d{2}-\d{2}$/.test(k) && w && typeof w === 'object')
    .map(([k, w]) => weekOf(k, w, targets))
    .sort((a, b) => (a.key < b.key ? 1 : -1)); // newest first
  if (!weeks.length) {
    container.replaceChildren(noWeeks(coach), footer(coach, base));
    return;
  }

  const today = todayKey();
  const keys = weeks.map((w) => w.key);
  if (!keys.includes(selected)) selected = keys.includes(coach.currentWeek) ? coach.currentWeek : keys[0];

  const weekBox = h('div', { class: 'stack' });
  const recentBox = h('div');
  const draw = (focus) => {
    const week = weeks[keys.indexOf(selected)];
    weekBox.replaceChildren(weekCard(coach, week, targets, keys, today, go), sessionsCard(week, today));
    recentBox.replaceChildren(recentCard(weeks, targets, today, go));
    if (focus === 'prev' || focus === 'next') {
      const btn = weekBox.querySelector(`.week-${focus}`);
      (btn && !btn.disabled ? btn : weekBox.querySelector('.week-title')).focus({ preventScroll: true });
    } else if (focus === 'title') {
      // Picked from the list: bring the week up (on phones the list sits below it) and move focus there.
      const weekCardEl = weekBox.querySelector('.coach-week');
      weekBox.querySelector('.week-title').focus({ preventScroll: true });
      const bar = document.querySelector('.topbar');
      if (weekCardEl.getBoundingClientRect().top < (bar ? bar.getBoundingClientRect().bottom : 0)) weekCardEl.scrollIntoView({ block: 'start' });
    }
  };
  function go(key, focus) {
    if (!keys.includes(key)) return;
    selected = key;
    draw(focus);
  }

  container.replaceChildren(...[
    coach.enabled === false ? h('p', { class: 'note' }, 'Coach is turned off in Fitter. These are the last numbers it saved.') : null,
    h('div', { class: 'coach-grid' },
      weekBox,
      h('div', { class: 'stack' }, sectionLabel('RECENT WEEKS'), recentBox)),
    footer(coach, base),
  ].filter(Boolean));
  draw();
}

function noWeeks(coach) {
  return h('section', { class: 'card empty' },
    h('h2', null, coach ? 'No weeks yet' : 'No Coach data yet'),
    h('p', null, coach && coach.enabled === false
      ? 'Coach is turned off in Fitter. Turn it on in the app to track three weekly minimums: hypertrophy, zone 3+ and zone 2 cardio.'
      : 'Open Fitter on your phone. Your weekly minimums (hypertrophy, zone 3+ and zone 2 cardio) appear here after its next upload.'));
}

function weekTitle(week, today) {
  const thisWeek = weekStart(today);
  const range = fmtWeekRange(week.start, week.end, week.start.slice(0, 4) !== today.slice(0, 4));
  if (week.key === thisWeek) return `This week · ${range}`;
  if (week.key === addDays(thisWeek, -7)) return `Last week · ${range}`;
  return range;
}

// ---- the selected week ----

function weekCard(coach, week, targets, keys, today, go) {
  const i = keys.indexOf(week.key);
  const newer = i > 0 ? keys[i - 1] : null;
  const older = i < keys.length - 1 ? keys[i + 1] : null;
  const isNewest = i === 0;
  const streak = num(coach.streakWeeks) ?? 0;
  const live = isLive(week, today);
  const stale = isNewest && typeof coach.today === 'string' && coach.today < today;

  const notes = cardioNotes(week, coach.hrAccess);
  return h('section', { class: 'card coach-week', 'aria-labelledby': 'coach-week-title' },
    h('div', { class: 'week-head' },
      h('button', { class: 'icon-btn week-prev', type: 'button', 'aria-label': 'Previous week', disabled: !older, on: { click: () => go(older, 'prev') } }, chevron('left')),
      h('div', { class: 'week-head-mid' },
        h('h2', { class: 'week-title', id: 'coach-week-title', tabindex: '-1' }, weekTitle(week, today)),
        h('p', { class: 'week-summary' }, summaryLine(week, today)),
        isNewest && streak > 0 ? chip(streakText(streak), 'streak') : null),
      h('button', { class: 'icon-btn week-next', type: 'button', 'aria-label': 'Next week', disabled: !newer, on: { click: () => go(newer, 'next') } }, chevron('right'))),
    h('ul', { class: 'targets' }, TARGETS.map((t) => targetRow(t, week, targets, live))),
    legend(targets.stretch),
    notes.length ? h('p', { class: 'note coach-note' }, notes.join(' ')) : null,
    stale ? h('p', { class: 'note' }, `The phone last updated the Coach on ${fmtDayShort(coach.today)}. Open Fitter to bring this week up to date.`) : null);
}

function targetRow(t, week, targets, live) {
  const st = targetState(week[t.key], targets[t.key], targets.stretch, week.met[t.key], live);
  return h('li', { class: `target${st.done ? ' done' : ''}` },
    h('div', { class: 'target-head' },
      h('span', { class: 'target-name' }, t.label),
      h('span', { class: 'target-value' }, st.value)),
    bar(st),
    h('div', { class: 'target-caption' }, st.done ? check() : null, st.caption));
}

/** Track 0 → stretch×; fill up to the minimum, a lighter bonus fill past it, and a tick at the minimum. */
function bar(st, cls = '') {
  const fill = h('span', { class: 'tbar-fill' });
  const bonus = h('span', { class: 'tbar-bonus' });
  const mark = h('span', { class: 'tbar-mark' });
  const pct = (f) => `${(Math.max(0, Math.min(1, f)) * 100).toFixed(2)}%`;
  fill.style.width = pct(st.base);
  bonus.style.left = pct(st.mark);
  bonus.style.width = pct(st.bonus);
  mark.style.left = pct(st.mark);
  if (!(st.base > 0)) fill.hidden = true;
  if (!(st.bonus > 0)) bonus.hidden = true;
  return h('div', { class: `tbar ${cls}`.trim(), 'aria-hidden': 'true' }, h('span', { class: 'tbar-track' }, fill, bonus), mark);
}

function legend(stretch) {
  return h('div', { class: 'tbar-legend', 'aria-hidden': 'true' },
    h('span', null, h('span', { class: 'swatch fill' }), 'Toward the minimum'),
    h('span', null, h('span', { class: 'swatch bonus' }), `Bonus, up to ${fmtInt(stretch)}×`),
    h('span', null, h('span', { class: 'swatch mark' }), 'Minimum'));
}

function check() {
  return s('svg', { viewBox: '0 0 16 16', width: 14, height: 14, class: 'icon check', 'aria-hidden': 'true' }, s('path', { d: 'M3.5 8.5l3 3 6-7', class: 'icon-stroke' }));
}

// ---- sessions ----

function sessionsCard(week, today) {
  if (!week.sessions.length) {
    return card('Sessions', dayEmpty(isLive(week, today) ? 'No sessions yet this week.' : 'No sessions recorded this week.'));
  }
  return card('Sessions', h('ul', { class: 'rows' }, week.sessions.map(sessionRow)));
}

function sessionRow(sess) {
  const dup = isDuplicate(sess);
  const counted = num(sess.counted) ?? 0;
  const overlap = num(sess.overlap) ?? 0;
  const day = typeof sess.day === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(sess.day) ? fmtDayShort(sess.day) : null;
  const hr = num(sess.avgBpm) !== null
    ? `avg ${fmtInt(sess.avgBpm)}${num(sess.peakBpm) !== null ? ` · peak ${fmtInt(sess.peakBpm)}` : ''} bpm${typeof sess.hrSource === 'string' && sess.hrSource && sess.hrSource !== sess.source ? ` (${sourceName(sess.hrSource)})` : ''}`
    : null;
  const meta = [day, num(sess.start) !== null ? fmtTime(sess.start) : null, sourceName(sess.source), dup ? null : hr].filter(Boolean).join(' · ');
  const breakdown = dup ? null : breakdownText(sess);
  return h('li', { class: `row csession${dup ? ' dup' : ''}` },
    h('div', { class: 'row-main' },
      h('div', { class: 'row-title' }, sessionName(sess)),
      h('div', { class: 'muted small' }, meta),
      dup ? h('div', { class: 'small muted' }, 'Overlaps another session — not counted again')
        : breakdown ? h('div', { class: 'small' }, breakdown) : null,
      !dup && overlap >= 0.5 ? h('div', { class: 'small muted' }, `${fmtHm(overlap)} overlapped another session and counted once`) : null),
    h('div', { class: 'row-side' }, h('div', { class: 'row-value' }, dup ? '—' : fmtHm(counted))));
}

// ---- recent weeks ----

function recentCard(weeks, targets, today, go) {
  const selIndex = weeks.findIndex((w) => w.key === selected);
  const all = showAll || selIndex >= RECENT;
  const shown = all ? weeks : weeks.slice(0, RECENT);
  const more = weeks.length > RECENT && !all
    ? h('button', { class: 'btn text', type: 'button', on: { click: (e) => { showAll = true; e.currentTarget.closest('.recent').replaceWith(recentCard(weeks, targets, today, go)); } } }, `Show all ${weeks.length} weeks`)
    : null;
  return h('section', { class: 'card recent', 'aria-label': 'Recent weeks' },
    h('div', { class: 'wk-grid wk-cols', 'aria-hidden': 'true' },
      h('span', null, 'Week'), TARGETS.map((t) => h('span', null, t.col)), h('span')),
    h('ul', { class: 'wk-list' }, shown.map((w) => h('li', null, weekRow(w, targets, today, go)))),
    more ? h('div', { class: 'wk-more' }, more) : null);
}

function weekRow(week, targets, today, go) {
  const live = isLive(week, today);
  const thisWeek = weekStart(today);
  const range = fmtWeekRange(week.start, week.end, week.start.slice(0, 4) !== today.slice(0, 4));
  const sub = week.key === thisWeek ? 'This week' : week.key === addDays(thisWeek, -7) ? 'Last week' : null;
  const states = TARGETS.map((t) => [t, targetState(week[t.key], targets[t.key], targets.stretch, week.met[t.key], live)]);
  const label = `${sub ? `${sub}, ` : ''}${range}: ${states.map(([t, st]) => `${t.short} ${st.value}`).join(', ')}. ${summaryLine(week, today)}.`;
  return h('button', {
    type: 'button',
    class: 'wk-grid wk-row',
    'aria-current': week.key === selected ? 'true' : null,
    'aria-label': label,
    on: { click: () => go(week.key, 'title') },
  },
  h('span', { class: 'wk-range' }, range, sub ? h('span', { class: 'wk-sub' }, sub) : null),
  states.map(([, st]) => bar(st, 'mini')),
  h('span', { class: 'wk-status' }, week.allMet ? check() : h('span', { class: 'wk-count' }, `${week.metCount}/${TARGETS.length}`)));
}

// ---- footer ----

function footer(coach, base) {
  const zones = coach ? zonesLine(coach.zones) : null;
  const when = num(coach && coach.updatedAt) ?? num(base.meta && base.meta.lastUploadAt);
  const rel = when !== null ? fmtRelative(when) : null;
  return h('div', null,
    zones ? h('p', { class: 'footer-note' }, zones) : null,
    h('p', { class: 'footer-note' },
      rel ? `Last synced ${rel.charAt(0).toLowerCase()}${rel.slice(1)}` : 'No sync time recorded', ' · ', h('a', { href: '#/sync' }, 'Sync details')));
}
