// Hand-rolled SVG charts: bars (one series) and lines (one or more series on ONE axis).
// Drawn at the container's real pixel width and redrawn on resize, so text is never stretched.
// Colours come from CSS classes (series-1, series-2, accent), never from inline styles in markup.
// Hover, touch and keyboard (arrow keys on the focused chart) all drive the same readout, and
// every chart carries a data table for readers who don't use the plot.

import { h, s, clear } from './dom.js';
import { fmtInt } from './format.js';

const PAD = { top: 14, right: 12, bottom: 26, left: 44 };

function niceStep(span, ticks) {
  const raw = span / Math.max(1, ticks);
  const mag = 10 ** Math.floor(Math.log10(raw || 1));
  const norm = raw / mag;
  const step = norm <= 1 ? 1 : norm <= 2 ? 2 : norm <= 2.5 ? 2.5 : norm <= 5 ? 5 : 10;
  return step * mag;
}

function scaleY(min, max, ticks = 4) {
  if (!(max > min)) max = min + 1;
  const step = niceStep(max - min, ticks);
  const lo = Math.floor(min / step) * step;
  const hi = Math.ceil(max / step) * step;
  const out = [];
  for (let v = lo; v <= hi + step / 2; v += step) out.push(Math.round(v * 1e6) / 1e6);
  return { lo, hi, ticks: out };
}

/** Which x labels to print so they never collide. */
function labelEvery(n, width) {
  const room = Math.max(1, Math.floor(width / 44));
  return Math.max(1, Math.ceil(n / room));
}

function frame({ ariaLabel, table, draw }) {
  const wrap = h('figure', { class: 'chart' });
  const plot = h('div', { class: 'chart-plot' });
  const tip = h('div', { class: 'chart-tip', role: 'status', 'aria-live': 'polite', hidden: true });
  plot.append(tip);
  wrap.append(plot);
  if (table) {
    wrap.append(
      h('details', { class: 'chart-table' },
        h('summary', null, 'Show data'),
        table),
    );
  }
  let lastWidth = 0;
  const render = () => {
    const width = Math.floor(plot.clientWidth);
    if (!width || width === lastWidth) return;
    lastWidth = width;
    const old = plot.querySelector('svg');
    if (old) old.remove();
    const svg = draw(width, tip, plot);
    svg.setAttribute('role', 'img');
    svg.setAttribute('aria-label', ariaLabel);
    plot.prepend(svg);
  };
  const ro = new ResizeObserver(render);
  ro.observe(plot);
  requestAnimationFrame(render);
  return wrap;
}

function showTip(tip, plot, x, lines) {
  clear(tip);
  lines.forEach((line, i) => {
    const row = h('div', { class: i === 0 ? 'tip-head' : 'tip-row' });
    if (line.cls) row.append(h('span', { class: `tip-key ${line.cls}`, 'aria-hidden': 'true' }));
    if (line.value !== undefined) row.append(h('strong', null, line.value), ' ');
    row.append(h('span', null, line.label));
    tip.append(row);
  });
  tip.hidden = false;
  const w = tip.offsetWidth;
  const left = Math.min(Math.max(4, x - w / 2), plot.clientWidth - w - 4);
  tip.style.left = `${left}px`;
}

function hideTip(tip) {
  tip.hidden = true;
}

function yAxis(svg, sc, y, width, fmt) {
  for (const t of sc.ticks) {
    const yy = y(t);
    svg.append(s('line', { class: 'grid', x1: PAD.left, x2: width - PAD.right, y1: yy, y2: yy }));
    svg.append(s('text', { class: 'tick', x: PAD.left - 6, y: yy, 'text-anchor': 'end', 'dominant-baseline': 'middle' }, fmt(t)));
  }
}

function xLabels(svg, points, xOf, width, height, every) {
  // Count back from the last point, so the most recent day always has its label.
  // Callers that pre-thin their labels (blank strings) get exactly those.
  const last = points.length - 1;
  const preThinned = points.some((p) => p.label === '');
  points.forEach((p, i) => {
    if (!p.label) return;
    if (!preThinned && (last - i) % every !== 0) return;
    svg.append(s('text', { class: 'tick', x: xOf(i), y: height - 8, 'text-anchor': 'middle' }, p.label));
  });
}

/** Keyboard: arrows move the readout while the chart has focus. */
function keyNav(svg, count, activate, deactivate) {
  let idx = -1;
  svg.setAttribute('tabindex', '0');
  svg.setAttribute('focusable', 'true');
  svg.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowRight' || e.key === 'ArrowLeft') {
      e.preventDefault();
      idx = idx < 0 ? count - 1 : Math.max(0, Math.min(count - 1, idx + (e.key === 'ArrowRight' ? 1 : -1)));
      activate(idx);
    } else if (e.key === 'Escape') {
      deactivate();
    }
  });
  svg.addEventListener('focus', () => {
    if (idx < 0) idx = count - 1;
    activate(idx);
  });
  svg.addEventListener('blur', deactivate);
}

function dataTable(headers, rows) {
  return h('table', null,
    h('thead', null, h('tr', null, headers.map((x) => h('th', { scope: 'col' }, x)))),
    h('tbody', null, rows.map((r) => h('tr', null, r.map((c, i) => (i === 0 ? h('th', { scope: 'row' }, c) : h('td', null, c)))))),
  );
}

/**
 * Columns from a single baseline.
 * points: [{ label, full, value|null }]; goal: optional number drawn as a thin reference line.
 */
export function barChart({ points, ariaLabel, unit = '', fmt = fmtInt, goal = null, goalLabel = 'goal', height = 180, cls = 'accent' }) {
  const values = points.map((p) => p.value).filter((v) => typeof v === 'number');
  const max = Math.max(0, ...values, goal || 0);
  const table = dataTable(['Day', unit ? `Value (${unit})` : 'Value'], points.map((p) => [p.full || p.label, p.value === null || p.value === undefined ? '—' : fmt(p.value)]));

  return frame({
    ariaLabel,
    table,
    draw(width, tip, plot) {
      const svg = s('svg', { width, height, viewBox: `0 0 ${width} ${height}`, class: 'chart-svg' });
      const sc = scaleY(0, max || 1);
      const innerW = width - PAD.left - PAD.right;
      const innerH = height - PAD.top - PAD.bottom;
      const y = (v) => PAD.top + innerH - ((v - sc.lo) / (sc.hi - sc.lo)) * innerH;
      const band = innerW / points.length;
      const barW = Math.max(2, Math.min(24, band - 2, band * 0.7));
      const xOf = (i) => PAD.left + band * i + band / 2;
      yAxis(svg, sc, y, width, fmt === fmtInt ? (v) => fmtCompactTick(v) : fmt);

      const bars = [];
      points.forEach((p, i) => {
        const v = typeof p.value === 'number' ? p.value : null;
        if (v !== null && v > 0) {
          const x0 = xOf(i) - barW / 2;
          const y0 = y(v);
          const base = y(0);
          const r = Math.min(4, barW / 2, base - y0);
          const d = `M${x0},${base} V${y0 + r} Q${x0},${y0} ${x0 + r},${y0} H${x0 + barW - r} Q${x0 + barW},${y0} ${x0 + barW},${y0 + r} V${base} Z`;
          const bar = s('path', { d, class: `bar ${cls}${p.dim ? ' dim' : ''}` });
          svg.append(bar);
          bars[i] = bar;
        }
      });
      svg.append(s('line', { class: 'axis', x1: PAD.left, x2: width - PAD.right, y1: y(0), y2: y(0) }));
      if (goal) {
        const gy = y(goal);
        svg.append(s('line', { class: 'goal', x1: PAD.left, x2: width - PAD.right, y1: gy, y2: gy }));
        svg.append(s('text', { class: 'tick goal-label', x: width - PAD.right, y: gy - 4, 'text-anchor': 'end' }, `${goalLabel} ${fmt(goal)}`));
      }
      xLabels(svg, points, xOf, width, height, labelEvery(points.length, innerW));

      const activate = (i) => {
        bars.forEach((b, j) => b && b.classList.toggle('active', j === i));
        const p = points[i];
        showTip(tip, plot, xOf(i), [{ label: p.full || p.label }, { value: p.value === null || p.value === undefined ? '—' : fmt(p.value), label: unit }]);
      };
      const deactivate = () => {
        bars.forEach((b) => b && b.classList.remove('active'));
        hideTip(tip);
      };
      // Hit targets: the whole band, full height — bigger than the mark.
      points.forEach((p, i) => {
        const hit = s('rect', { class: 'hit', x: PAD.left + band * i, y: PAD.top, width: band, height: innerH });
        hit.addEventListener('pointerenter', () => activate(i));
        hit.addEventListener('pointerdown', () => activate(i));
        svg.append(hit);
      });
      svg.addEventListener('pointerleave', deactivate);
      keyNav(svg, points.length, activate, deactivate);
      return svg;
    },
  });
}

function fmtCompactTick(v) {
  if (Math.abs(v) >= 1000) return `${Math.round((v / 1000) * 10) / 10}k`;
  return fmtInt(v);
}

/**
 * Lines on one shared y axis. series: [{ name, cls, values: [number|null] }] aligned to points.
 * connect: join across missing values (for sparse measurements like weight).
 */
export function lineChart({ points, series, ariaLabel, unit = '', fmt = fmtInt, zero = true, connect = false, height = 190 }) {
  const all = series.flatMap((se) => se.values.filter((v) => typeof v === 'number'));
  let min = zero ? 0 : Math.min(...all);
  let max = Math.max(...all);
  if (!all.length) {
    min = 0;
    max = 1;
  } else if (!zero) {
    const pad = Math.max((max - min) * 0.15, 0.3);
    min -= pad;
    max += pad;
  }
  const table = dataTable(['Day', ...series.map((se) => (unit ? `${se.name} (${unit})` : se.name))], points.map((p, i) => [p.full || p.label, ...series.map((se) => (typeof se.values[i] === 'number' ? fmt(se.values[i]) : '—'))]));

  const wrap = frame({
    ariaLabel,
    table,
    draw(width, tip, plot) {
      const svg = s('svg', { width, height, viewBox: `0 0 ${width} ${height}`, class: 'chart-svg' });
      const sc = scaleY(min, max);
      const innerW = width - PAD.left - PAD.right;
      const innerH = height - PAD.top - PAD.bottom;
      const y = (v) => PAD.top + innerH - ((v - sc.lo) / (sc.hi - sc.lo)) * innerH;
      const n = points.length;
      const xOf = (i) => (n === 1 ? PAD.left + innerW / 2 : PAD.left + (innerW * i) / (n - 1));
      yAxis(svg, sc, y, width, fmt === fmtInt ? fmtCompactTick : fmt);
      xLabels(svg, points, xOf, width, height, labelEvery(n, innerW));

      for (const se of series) {
        let d = '';
        let pen = false;
        se.values.forEach((v, i) => {
          if (typeof v !== 'number') {
            if (!connect) pen = false;
            return;
          }
          d += `${pen ? 'L' : 'M'}${xOf(i).toFixed(1)},${y(v).toFixed(1)} `;
          pen = true;
        });
        if (d) svg.append(s('path', { d, class: `line ${se.cls}` }));
        se.values.forEach((v, i) => {
          if (typeof v !== 'number') return;
          const lonely = !connect && typeof se.values[i - 1] !== 'number' && typeof se.values[i + 1] !== 'number';
          if (connect || lonely || i === n - 1 || n <= 10) svg.append(s('circle', { class: `dot ${se.cls}`, cx: xOf(i), cy: y(v), r: 4 }));
        });
      }
      const cross = s('line', { class: 'crosshair', x1: 0, x2: 0, y1: PAD.top, y2: PAD.top + innerH, opacity: 0 });
      svg.append(cross);
      const activate = (i) => {
        const x = xOf(i);
        cross.setAttribute('x1', x);
        cross.setAttribute('x2', x);
        cross.setAttribute('opacity', 1);
        showTip(tip, plot, x, [
          { label: points[i].full || points[i].label },
          ...series.map((se) => ({ cls: se.cls, value: typeof se.values[i] === 'number' ? fmt(se.values[i]) : '—', label: `${se.name}${unit ? ' · ' + unit : ''}` })),
        ]);
      };
      const deactivate = () => {
        cross.setAttribute('opacity', 0);
        hideTip(tip);
      };
      const hit = s('rect', { class: 'hit', x: PAD.left - 8, y: PAD.top, width: innerW + 16, height: innerH });
      const nearest = (e) => {
        const rect = svg.getBoundingClientRect();
        const px = e.clientX - rect.left;
        return n === 1 ? 0 : Math.max(0, Math.min(n - 1, Math.round(((px - PAD.left) / innerW) * (n - 1))));
      };
      hit.addEventListener('pointermove', (e) => activate(nearest(e)));
      hit.addEventListener('pointerdown', (e) => activate(nearest(e)));
      svg.append(hit);
      svg.addEventListener('pointerleave', deactivate);
      keyNav(svg, n, activate, deactivate);
      return svg;
    },
  });
  if (series.length > 1) {
    wrap.prepend(h('div', { class: 'legend' }, series.map((se) => h('span', { class: 'legend-item' }, h('span', { class: `legend-line ${se.cls}`, 'aria-hidden': 'true' }), se.name))));
  }
  return wrap;
}
