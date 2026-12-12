// The tree height curve's editor: how tall trees grow at six heights from a region's lowest
// land to its highest, as points to drag, with the smooth curve exports plant by between
// them (`flora::height_at` in terrain-core; the maths here is the same).

const SVG = 'http://www.w3.org/2000/svg';
/** The six points' settings, lowest land first. */
export const HEIGHT_IDS = ['height_0', 'height_20', 'height_40', 'height_60', 'height_80', 'height_100'];
const TOP = 1.5; // highest a point can go (150%)

/**
 * The curve through `y` (six values at 0, 0.2 … 1) at `u`: monotone cubic interpolation
 * (Fritsch and Carlson 1980), so it never overshoots its points.
 */
export function heightAt(y, u) {
  const h = 0.2;
  const d = [0, 1, 2, 3, 4].map((k) => (y[k + 1] - y[k]) / h);
  const m = [d[0], 0, 0, 0, 0, d[4]];
  for (let k = 1; k < 5; k++) m[k] = d[k - 1] * d[k] <= 0 ? 0 : 0.5 * (d[k - 1] + d[k]);
  for (let k = 0; k < 5; k++) {
    if (d[k] === 0) {
      m[k] = 0;
      m[k + 1] = 0;
    } else {
      const a = m[k] / d[k], b = m[k + 1] / d[k], s = a * a + b * b;
      if (s > 9) {
        const t = 3 / Math.sqrt(s);
        m[k] = t * a * d[k];
        m[k + 1] = t * b * d[k];
      }
    }
  }
  u = Math.min(1, Math.max(0, u));
  const k = Math.min(4, Math.floor(u / h));
  const t = (u - k * h) / h, t2 = t * t, t3 = t2 * t;
  const v = (2 * t3 - 3 * t2 + 1) * y[k] + (t3 - 2 * t2 + t) * h * m[k] + (-2 * t3 + 3 * t2) * y[k + 1] + (t3 - t2) * h * m[k + 1];
  return Math.max(0, v);
}

const node = (tag, attrs = {}) => {
  const e = document.createElementNS(SVG, tag);
  for (const [k, v] of Object.entries(attrs)) e.setAttribute(k, v);
  return e;
};

/**
 * Draws the editor into `parent`. `get()` gives the six values (or undefined when nothing is
 * selected), `set(values)` keeps them (on release), `band()` the region's land [lowest,
 * highest] in Y if known. Returns its sync function.
 */
export function curveEditor(parent, { get, set, band }) {
  const W = 300, H = 150, L = 34, R = 10, T = 10, B = 26;
  const pw = W - L - R, ph = H - T - B;
  const px = (u) => L + u * pw, py = (v) => T + (1 - v / TOP) * ph;
  const svg = node('svg', { viewBox: `0 0 ${W} ${H}`, class: 'curve', role: 'img', 'aria-label': 'Tree height by altitude' });
  parent.append(svg);
  // Where trees thin out as well as shrink (under a quarter of full height).
  svg.append(node('rect', { x: L, y: py(0.25), width: pw, height: py(0) - py(0.25), class: 'thin' }));
  for (const v of [0, 0.5, 1, 1.5]) {
    svg.append(node('line', { x1: L, x2: L + pw, y1: py(v), y2: py(v), class: v === 1 ? 'grid full' : 'grid' }));
    const t = node('text', { x: L - 5, y: py(v) + 3.5, class: 'tick', 'text-anchor': 'end' });
    t.textContent = `${v * 100}%`;
    svg.append(t);
  }
  const ticks = [0, 0.2, 0.4, 0.6, 0.8, 1].map((u) => {
    const t = node('text', { x: px(u), y: H - 8, class: 'tick', 'text-anchor': u === 0 ? 'start' : u === 1 ? 'end' : 'middle' });
    svg.append(t);
    return t;
  });
  const path = node('path', { class: 'line' });
  svg.append(path);
  const label = node('text', { class: 'value', 'text-anchor': 'middle' });
  svg.append(label);
  const dots = HEIGHT_IDS.map(() => {
    const c = node('circle', { r: 5.5, class: 'dot', tabindex: 0 });
    svg.append(c);
    return c;
  });
  let values = null; // while dragging, the values being shown

  const yAt = (u) => {
    const b = band();
    return b ? Math.round(b[0] + u * (b[1] - b[0])) : null;
  };
  function draw(v) {
    const on = !!v;
    svg.classList.toggle('off', !on);
    const y = v ?? Array(6).fill(1);
    let d = '';
    for (let i = 0; i <= 60; i++) d += `${i ? 'L' : 'M'}${px(i / 60).toFixed(1)},${py(Math.min(TOP, heightAt(y, i / 60))).toFixed(1)}`;
    path.setAttribute('d', d);
    dots.forEach((c, k) => {
      c.setAttribute('cx', px(k * 0.2));
      c.setAttribute('cy', py(y[k]));
    });
    ticks.forEach((t, k) => {
      const yy = yAt(k * 0.2);
      t.textContent = yy == null ? (k === 0 ? 'lowest land' : k === 5 ? 'highest' : '') : `Y ${yy}`;
    });
  }
  const sync = () => {
    if (!values) draw(get());
  };

  // Dragging a point up or down; double-click puts it back to 100%.
  dots.forEach((c, k) => {
    const toValue = (e) => {
      const r = svg.getBoundingClientRect();
      const y = ((e.clientY - r.top) / r.height) * H;
      return Math.round(Math.min(TOP, Math.max(0, (1 - (y - T) / ph) * TOP)) * 100) / 100;
    };
    const show = () => {
      label.setAttribute('x', Math.min(W - 30, Math.max(L + 30, px(k * 0.2))));
      label.setAttribute('y', Math.max(T + 10, py(values[k]) - 10));
      const yy = yAt(k * 0.2);
      label.textContent = `${Math.round(values[k] * 100)}%${yy == null ? '' : ` at Y ${yy}`}`;
    };
    c.addEventListener('pointerdown', (e) => {
      const v = get();
      if (!v) return;
      values = [...v];
      c.setPointerCapture(e.pointerId);
      values[k] = toValue(e);
      draw(values);
      show();
    });
    c.addEventListener('pointermove', (e) => {
      if (!values || !c.hasPointerCapture(e.pointerId)) return;
      values[k] = toValue(e);
      draw(values);
      show();
    });
    const end = () => {
      if (!values) return;
      const v = values;
      values = null;
      label.textContent = '';
      set(v);
      draw(get());
    };
    c.addEventListener('pointerup', end);
    c.addEventListener('pointercancel', end);
    c.addEventListener('dblclick', () => {
      const v = get();
      if (!v) return;
      v[k] = 1;
      set(v);
      draw(get());
    });
    // Arrow keys nudge a focused point by 5%.
    c.addEventListener('keydown', (e) => {
      const v = get();
      if (!v || (e.key !== 'ArrowUp' && e.key !== 'ArrowDown')) return;
      e.preventDefault();
      v[k] = Math.round(Math.min(TOP, Math.max(0, v[k] + (e.key === 'ArrowUp' ? 0.05 : -0.05))) * 100) / 100;
      set(v);
      draw(get());
    });
  });
  sync();
  return sync;
}
