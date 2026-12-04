// Pieces every view uses: cards, empty/error/loading states, the day navigator, chips.

import { h, s } from '../dom.js';
import { AccessDenied } from '../data.js';
import { addDays, fmtDayLong, fmtDayLongYear, isDayKey, todayKey } from '../format.js';

export function card(title, ...children) {
  return h('section', { class: 'card' }, title ? h('h2', { class: 'card-title' }, title) : null, ...children);
}

export function sectionLabel(text, trailing) {
  return h('div', { class: 'section-label' }, h('h2', null, text), h('span', { class: 'section-trailing' }, trailing || ''));
}

export function chip(text, cls = '') {
  return h('span', { class: `chip ${cls}`.trim() }, text);
}

export function stat(label, value, sub, cls = '') {
  return h('div', { class: `stat ${cls}`.trim() },
    h('div', { class: 'stat-label' }, label),
    h('div', { class: 'stat-value' }, value),
    sub ? h('div', { class: 'stat-sub' }, sub) : null);
}

export function note(text, cls = '') {
  return h('p', { class: `note ${cls}`.trim() }, text);
}

export function loading(label = 'Loading…') {
  return h('div', { class: 'loading', role: 'status', 'aria-live': 'polite' }, h('span', { class: 'spinner', 'aria-hidden': 'true' }), label);
}

/** The whole-account empty state: the phone hasn't uploaded anything yet. */
export function nothingSynced() {
  return h('section', { class: 'card empty' },
    h('div', { class: 'empty-icon', 'aria-hidden': 'true' }, cloudIcon()),
    h('h2', null, 'Nothing synced yet'),
    h('p', null, 'Open Fitter on your phone and sign in under Settings → Account & backup. Your Coach weeks, journal and Health Connect history appear here after the first upload.'));
}

export function dayEmpty(text) {
  return h('p', { class: 'day-empty' }, text);
}

export function errorCard(err, retry) {
  if (err instanceof AccessDenied) return h('div');
  return h('section', { class: 'card error', role: 'alert' },
    h('h2', null, 'Couldn’t load this'),
    h('p', null, navigator.onLine === false ? 'You appear to be offline.' : 'The database didn’t answer. Check your connection and try again.'),
    retry ? h('button', { class: 'btn', type: 'button', on: { click: retry } }, 'Try again') : null);
}

/** Prev / date picker / next for a per-day route like #/journal/{date}. */
export function dayNav(date, route) {
  const today = todayKey();
  const go = (d) => {
    if (isDayKey(d) && d <= today) location.hash = `#/${route}/${d}`;
  };
  const input = h('input', { type: 'date', class: 'date-input', value: date, max: today, 'aria-label': 'Pick a day' });
  input.addEventListener('change', () => go(input.value));
  const isToday = date === today;
  return h('div', { class: 'day-nav' },
    h('button', { class: 'icon-btn', type: 'button', 'aria-label': 'Previous day', on: { click: () => go(addDays(date, -1)) } }, chevron('left')),
    h('div', { class: 'day-nav-mid' },
      h('div', { class: 'day-nav-title' }, isToday ? 'Today' : fmtDayLong(date)),
      isToday ? h('div', { class: 'day-nav-sub' }, fmtDayLongYear(date)) : null,
      input),
    h('button', { class: 'icon-btn', type: 'button', 'aria-label': 'Next day', disabled: isToday, on: { click: () => go(addDays(date, 1)) } }, chevron('right')),
    !isToday ? h('button', { class: 'btn text', type: 'button', on: { click: () => go(today) } }, 'Today') : null);
}

export function chevron(dir) {
  const d = dir === 'left' ? 'M15 5l-7 7 7 7' : 'M9 5l7 7-7 7';
  return s('svg', { viewBox: '0 0 24 24', width: 20, height: 20, 'aria-hidden': 'true', class: 'icon' }, s('path', { d, class: 'icon-stroke' }));
}

function cloudIcon() {
  return s('svg', { viewBox: '0 0 24 24', width: 40, height: 40, class: 'icon' },
    s('path', { d: 'M7 18h10a4 4 0 0 0 .6-7.96A6 6 0 0 0 6.1 9.1 4.5 4.5 0 0 0 7 18z', class: 'icon-stroke' }),
    s('path', { d: 'M12 11v5M9.5 13.5L12 11l2.5 2.5', class: 'icon-stroke' }));
}

/** Wraps an async view: shows loading, renders, or shows a retryable error. */
export async function guarded(container, fn) {
  const run = async () => {
    container.replaceChildren(loading());
    try {
      const node = await fn();
      container.replaceChildren(...(Array.isArray(node) ? node : [node]));
    } catch (e) {
      container.replaceChildren(errorCard(e, run));
    }
  };
  await run();
}
