// Sync: what the phone last uploaded (meta) and who is signed in here.

import { h } from '../dom.js';
import { fmtDateTime, fmtRelative, getZone, num } from '../format.js';
import { card, nothingSynced } from './common.js';

const KNOWN_SCHEMA = 1;

export function renderSync(container, ctx) {
  const { base, user, reload } = ctx;
  const meta = base.meta || null;
  const row = (k, v) => h('div', { class: 'kv-row' }, h('dt', null, k), h('dd', null, v));
  const account = card('Signed in here',
    h('dl', { class: 'kv' },
      row('Account', user.email || '—'),
      row('Firebase uid', h('code', null, user.uid)),
      row('Access', 'Read-only. Nothing on this page can change your data.')));

  const blocks = [];
  if (!meta) {
    blocks.push(nothingSynced());
  } else {
    const schema = num(meta.schemaVersion);
    blocks.push(card('Last upload from the phone',
      h('dl', { class: 'kv' },
        row('Uploaded', num(meta.lastUploadAt) !== null ? h('span', null, h('strong', null, fmtRelative(meta.lastUploadAt)), h('br'), h('span', { class: 'muted small' }, fmtDateTime(meta.lastUploadAt))) : '—'),
        row('Device', typeof meta.device === 'string' ? meta.device : '—'),
        row('Android SDK', num(meta.androidSdk) !== null ? String(meta.androidSdk) : '—'),
        row('Fitter version', typeof meta.appVersion === 'string' ? meta.appVersion : '—'),
        row('Phone timezone', typeof meta.timezone === 'string' ? meta.timezone : '—'),
        row('Schema version', schema !== null ? String(schema) : '—'),
        row('Uploaded by', typeof meta.email === 'string' ? meta.email : '—')),
      schema !== null && schema > KNOWN_SCHEMA ? h('p', { class: 'note warn' }, `The phone writes schema ${schema}; this dashboard was built for ${KNOWN_SCHEMA}, so some parts may be missing.`) : null,
      h('p', { class: 'muted small' }, `Dates and times on this site are shown in ${getZone()}. The phone uploads after changes; meta is written last, so everything up to this time is in.`)));
  }
  blocks.push(account);
  blocks.push(h('div', { class: 'actions' }, h('button', { class: 'btn', type: 'button', on: { click: reload } }, 'Reload data')));
  container.replaceChildren(...blocks);
}
