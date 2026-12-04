#!/usr/bin/env node
// Screenshots every view at phone and desktop sizes through headless Chrome (DevTools Protocol),
// and reports console errors, exceptions and failed requests. Needs the emulators + seed and the
// static server from README.md.
//
//   node web/dev/shots.mjs <out-dir> [base-url]          # default base http://localhost:8080/
//   node web/dev/shots.mjs <out-dir> "" --only coach     # a subset

import { spawn } from 'node:child_process';
import { mkdirSync, writeFileSync, mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const CHROME = process.env.CHROME || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
const out = process.argv[2] || 'shots';
const base = process.argv[3] || 'http://localhost:8080/';
const onlyIdx = process.argv.indexOf('--only');
const only = onlyIdx > 0 ? process.argv[onlyIdx + 1].split(',') : null;
mkdirSync(out, { recursive: true });

const today = process.env.TODAY || new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(new Date());
const addDays = (k, n) => new Date(Date.parse(k + 'T00:00:00Z') + n * 864e5).toISOString().slice(0, 10);

const SIZES = [
  { name: 'phone', width: 390, height: 844, mobile: true, scale: 2 },
  { name: 'desktop', width: 1280, height: 800, mobile: false, scale: 1 },
];
const PAGES = [
  { name: 'coach', path: '#/coach' },
  { name: 'coach-past', path: '#/coach', action: 'pastWeek' },
  { name: 'journal', path: `#/journal/${addDays(today, -1)}` },
  { name: 'journal-xss', path: `#/journal/${addDays(today, -2)}` },
  { name: 'dashboard', path: '#/dashboard' },
  { name: 'dashboard-30', path: '#/dashboard', action: 'thirty' },
  { name: 'health', path: `#/health/${addDays(today, -1)}` },
  { name: 'sync', path: '#/sync' },
  { name: 'empty-coach', path: '#/coach', dev: 'empty' },
  { name: 'empty-journal', path: `#/journal/${today}`, dev: 'empty' },
  { name: 'empty-dashboard', path: '#/dashboard', dev: 'empty' },
  { name: 'empty-health', path: `#/health/${today}`, dev: 'empty' },
  { name: 'empty-sync', path: '#/sync', dev: 'empty' },
  { name: 'denied', path: '#/coach', dev: 'denied' },
  { name: 'light-coach', path: '#/coach', light: true },
  { name: 'light-dashboard', path: '#/dashboard', light: true },
].filter((p) => !only || only.includes(p.name));

const profile = mkdtempSync(join(tmpdir(), 'fitter-shots-'));
const chrome = spawn(CHROME, ['--headless=new', '--remote-debugging-port=9333', `--user-data-dir=${profile}`, '--no-first-run', '--no-default-browser-check', '--hide-scrollbars', 'about:blank'], { stdio: 'ignore' });

async function waitJson(url, tries = 50) {
  for (let i = 0; i < tries; i++) {
    try {
      return await (await fetch(url)).json();
    } catch (_) {
      await new Promise((r) => setTimeout(r, 200));
    }
  }
  throw new Error('chrome did not start');
}

function connect(wsUrl) {
  const ws = new WebSocket(wsUrl);
  let id = 0;
  const pending = new Map();
  const listeners = [];
  ws.onmessage = (m) => {
    const msg = JSON.parse(m.data);
    if (msg.id && pending.has(msg.id)) {
      const { resolve, reject } = pending.get(msg.id);
      pending.delete(msg.id);
      msg.error ? reject(new Error(msg.error.message)) : resolve(msg.result);
    } else if (msg.method) listeners.forEach((fn) => fn(msg));
  };
  return new Promise((resolve) => {
    ws.onopen = () => resolve({
      send: (method, params = {}, sessionId) => new Promise((res, rej) => {
        const i = ++id;
        pending.set(i, { resolve: res, reject: rej });
        ws.send(JSON.stringify({ id: i, method, params, sessionId }));
      }),
      on: (fn) => listeners.push(fn),
      close: () => ws.close(),
    });
  });
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const report = [];

try {
  const ver = await waitJson('http://127.0.0.1:9333/json/version');
  const cdp = await connect(ver.webSocketDebuggerUrl);
  for (const size of SIZES) {
    for (const page of PAGES) {
      const { targetId } = await cdp.send('Target.createTarget', { url: 'about:blank' });
      const { sessionId } = await cdp.send('Target.attachToTarget', { targetId, flatten: true });
      const send = (m, p) => cdp.send(m, p, sessionId);
      const problems = [];
      cdp.on((msg) => {
        if (msg.sessionId !== sessionId) return;
        if (msg.method === 'Runtime.exceptionThrown') problems.push('exception: ' + (msg.params.exceptionDetails.exception?.description || msg.params.exceptionDetails.text));
        if (msg.method === 'Runtime.consoleAPICalled' && ['error', 'warning', 'log'].includes(msg.params.type)) problems.push(`console.${msg.params.type}: ` + msg.params.args.map((a) => a.value ?? a.description ?? '').join(' '));
        if (msg.method === 'Log.entryAdded' && ['error', 'warning'].includes(msg.params.entry.level)) problems.push(`log.${msg.params.entry.level}: ${msg.params.entry.text} ${msg.params.entry.url || ''}`);
        if (msg.method === 'Network.loadingFailed' && !msg.params.canceled) problems.push(`net failed: ${msg.params.errorText}`);
        if (msg.method === 'Network.responseReceived' && msg.params.response.status >= 400) problems.push(`http ${msg.params.response.status}: ${msg.params.response.url}`);
      });
      await send('Runtime.enable');
      await send('Log.enable');
      await send('Network.enable');
      await send('Emulation.setDeviceMetricsOverride', { width: size.width, height: size.height, deviceScaleFactor: size.scale, mobile: size.mobile });
      await send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: page.light ? 'light' : 'dark' }] });
      const url = `${base}${page.dev ? `?dev=${page.dev}` : ''}${page.path}`;
      await send('Page.enable');
      await send('Page.navigate', { url });
      // Wait until no spinner has been visible for a while.
      let quiet = 0;
      for (let i = 0; i < 80 && quiet < 4; i++) {
        await sleep(250);
        const r = await send('Runtime.evaluate', { expression: 'document.body.classList.contains("ready") || document.body.classList.contains("denied") ? document.querySelectorAll(".spinner").length : -1', returnByValue: true });
        quiet = r.result.value === 0 ? quiet + 1 : 0;
      }
      if (page.action === 'pastWeek') {
        // Pick the 5th recent week (a past one), as a reader would from the list.
        await send('Runtime.evaluate', { expression: 'document.querySelectorAll(".wk-row")[4]?.click()' });
        await sleep(300);
      }
      if (page.action === 'thirty') {
        await send('Runtime.evaluate', { expression: '[...document.querySelectorAll(".seg")].find(b => b.textContent.startsWith("30"))?.click()' });
        await sleep(2500);
      }
      await sleep(400);
      // Untrusted names must stay text: no element may come from data (the seed has an <img onerror> food).
      const inj = await send('Runtime.evaluate', { expression: 'document.querySelectorAll("main img, main script, main iframe").length + ":" + [...document.querySelectorAll(".row-title")].some(e => e.textContent.includes("<img"))', returnByValue: true });
      if (page.name === 'journal-xss') problems.push(`xss check (injected elements:shown as text) = ${inj.result.value}`);
      else if (!inj.result.value.startsWith('0:')) problems.push(`injected elements: ${inj.result.value}`);
      // Horizontal overflow check at this width.
      const ov = await send('Runtime.evaluate', { expression: 'document.documentElement.scrollWidth - window.innerWidth', returnByValue: true });
      if (ov.result.value > 0) problems.push(`horizontal overflow ${ov.result.value}px`);
      const full = !page.action || page.action === 'thirty' || page.action === 'pastWeek';
      const metrics = await send('Page.getLayoutMetrics');
      const h = full ? Math.min(Math.ceil(metrics.cssContentSize.height), 6000) : size.height;
      const shot = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: full, clip: { x: 0, y: 0, width: size.width, height: h, scale: 1 } });
      const file = join(out, `${size.name}-${page.name}.png`);
      writeFileSync(file, Buffer.from(shot.data, 'base64'));
      report.push({ file, problems });
      await cdp.send('Target.closeTarget', { targetId });
    }
  }
  cdp.close();
} finally {
  chrome.kill();
  await sleep(300);
  rmSync(profile, { recursive: true, force: true });
}

for (const r of report) console.log(`${r.problems.length ? 'WARN' : 'ok  '} ${r.file}${r.problems.length ? '\n     ' + [...new Set(r.problems)].join('\n     ') : ''}`);
