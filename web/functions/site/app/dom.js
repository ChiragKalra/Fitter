// DOM construction without HTML parsing. Everything from the database is untrusted (food names
// come from other apps via Health Connect), so text only ever reaches the page as text nodes.
// There is deliberately no innerHTML / insertAdjacentHTML / outerHTML anywhere in this app.

const SVG_NS = 'http://www.w3.org/2000/svg';

// Attributes h() will set. Anything else (on*, style, srcdoc, ...) throws: a bug, not a feature.
const HTML_ATTRS = new Set([
  'class', 'id', 'role', 'type', 'title', 'tabindex', 'for', 'name', 'value', 'min', 'max', 'step',
  'disabled', 'hidden', 'datetime', 'colspan', 'rowspan', 'scope', 'lang', 'dir', 'open',
  'href', 'autocomplete', 'inputmode', 'placeholder', 'aria-current',
]);
const SVG_ATTRS = new Set([
  'class', 'role', 'viewBox', 'width', 'height', 'x', 'y', 'x1', 'y1', 'x2', 'y2', 'cx', 'cy', 'r',
  'rx', 'ry', 'd', 'points', 'transform', 'text-anchor', 'dominant-baseline', 'preserveAspectRatio',
  'focusable', 'tabindex', 'fill', 'stroke', 'stroke-width', 'stroke-linecap', 'stroke-linejoin',
  'stroke-dasharray', 'opacity', 'fill-opacity', 'vector-effect',
]);

function allowed(name, set) {
  return set.has(name) || name.startsWith('aria-') || name.startsWith('data-');
}

/** Only in-app hash links and same-origin relative paths. Never javascript:, data:, or other origins. */
function safeHref(v) {
  const s = String(v);
  if (/^#[\w/\-.%]*$/.test(s)) return s;
  if (/^\/[\w/\-.]*$/.test(s) && !s.startsWith('//')) return s;
  throw new Error('h(): refused href');
}

function applyAttrs(el, attrs, set) {
  if (!attrs) return;
  for (const [k, v] of Object.entries(attrs)) {
    if (v === null || v === undefined || v === false) continue;
    if (k === 'on') {
      for (const [ev, fn] of Object.entries(v)) el.addEventListener(ev, fn);
      continue;
    }
    if (!allowed(k, set)) throw new Error(`h(): refused attribute ${k}`);
    el.setAttribute(k, k === 'href' ? safeHref(v) : v === true ? '' : String(v));
  }
}

function append(el, children) {
  for (const c of children) {
    if (c === null || c === undefined || c === false || c === '') continue;
    if (Array.isArray(c)) append(el, c);
    else if (c instanceof Node) el.appendChild(c);
    else el.appendChild(document.createTextNode(String(c)));
  }
}

/**
 * h('div', { class: 'card', on: { click: fn } }, 'text', child, [more])
 * Strings become text nodes. Event handlers go through addEventListener (no inline handlers).
 */
export function h(tag, attrs, ...children) {
  const el = document.createElement(tag);
  applyAttrs(el, attrs, HTML_ATTRS);
  append(el, children);
  return el;
}

/** SVG twin of h(). <text> content is still text nodes only. */
export function s(tag, attrs, ...children) {
  const el = document.createElementNS(SVG_NS, tag);
  applyAttrs(el, attrs, SVG_ATTRS);
  append(el, children);
  return el;
}

export function clear(el) {
  while (el.firstChild) el.removeChild(el.firstChild);
  return el;
}

export function mount(el, ...children) {
  clear(el);
  append(el, children);
  return el;
}
