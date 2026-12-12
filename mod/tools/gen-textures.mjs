// Draws the mod's own textures, deterministically: foliage for the trees (32×32, for planes
// two blocks across) and ground plants (16×16; 16×32 for tall plants, whole or split into halves).
// A texture art/ has, drawn by hand, is left to it (tools/written.mjs). Run from the mod folder after
// changing them:
//
//   node tools/gen-textures.mjs [preview folder]
//
// With a folder, also writes previews there: every texture scaled up on a background, and each
// foliage texture stamped at random as its planes overlap in a crown.
//
// The look: lacy, see-through crowns of individual leaves, feathery conifer sprays, fine grasses
// in several shades. It is pixel art drawn from small primitives (blades, leaves, needles, twigs)
// with seeded randomness, so it is ours to ship.
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { deflateSync } from 'node:zlib';
import { Written } from './written.mjs';

const MOD = join(dirname(fileURLToPath(import.meta.url)), '..');
// The mod's resources: mod/common's where the loaders are subprojects, else mod's own.
const OUT = join(MOD, ...(existsSync(join(MOD, 'common')) ? ['common'] : []), 'src', 'main', 'resources', 'assets', 'terraintool', 'textures', 'block');

// --- PNG ---
const CRC = new Uint32Array(256).map((_, n) => {
  let c = n;
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  return c >>> 0;
});
const crc32 = (buf) => {
  let c = 0xffffffff;
  for (const b of buf) c = CRC[(c ^ b) & 255] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
};
function chunk(type, data) {
  const out = Buffer.alloc(12 + data.length);
  out.writeUInt32BE(data.length, 0);
  out.write(type, 4, 'ascii');
  data.copy(out, 8);
  out.writeUInt32BE(crc32(out.subarray(4, 8 + data.length)), 8 + data.length);
  return out;
}
/** RGBA pixels (w × h × 4) to a PNG file. */
function png(w, h, rgba) {
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(w, 0);
  ihdr.writeUInt32BE(h, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 6; // RGBA
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) {
    raw[y * (w * 4 + 1)] = 0;
    rgba.copy(raw, y * (w * 4 + 1) + 1, y * w * 4, (y + 1) * w * 4);
  }
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk('IHDR', ihdr),
    chunk('IDAT', deflateSync(raw)),
    chunk('IEND', Buffer.alloc(0)),
  ]);
}

// --- drawing ---
function rng(seed) {
  let s = seed >>> 0;
  const r = () => {
    s = (s + 0x6d2b79f5) >>> 0;
    let t = s;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
  r.range = (a, b) => a + (b - a) * r();
  r.sym = (a) => (r() * 2 - 1) * a;
  r.pick = (list) => list[Math.floor(r() * list.length) % list.length];
  return r;
}
const hex = (h) => [parseInt(h.slice(1, 3), 16), parseInt(h.slice(3, 5), 16), parseInt(h.slice(5, 7), 16)];
const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
const smooth = (a, b, x) => {
  const t = clamp((x - a) / (b - a), 0, 1);
  return t * t * (3 - 2 * t);
};
/** A colour from a dark-to-light palette by t in [0, 1]. */
const shade = (pal, t) => pal[clamp(Math.round(t * (pal.length - 1)), 0, pal.length - 1)];
/** A grey, for textures the game tints (grass): v in [0, 1]. */
const grey = (v) => {
  const g = Math.round(clamp(v, 0, 1) * 255);
  return [g, g, g];
};

class Canvas {
  constructor(w, h) {
    this.w = w;
    this.h = h;
    this.px = Buffer.alloc(w * h * 4);
  }
  inside(x, y) {
    return x >= 0 && y >= 0 && x < this.w && y < this.h;
  }
  set(x, y, colour) {
    x = Math.round(x);
    y = Math.round(y);
    if (!this.inside(x, y)) return;
    const [r, g, b] = typeof colour === 'string' ? hex(colour) : colour;
    this.px.set([r, g, b, 255], (y * this.w + x) * 4);
  }
  /** Only where nothing is drawn yet: draws behind what is there. */
  under(x, y, colour) {
    if (!this.has(x, y)) this.set(x, y, colour);
  }
  has(x, y) {
    x = Math.round(x);
    y = Math.round(y);
    return this.inside(x, y) && this.px[(y * this.w + x) * 4 + 3] > 0;
  }
  /** A 1-pixel line; `colour` may be a function of the position along it (0..1). */
  line(x0, y0, x1, y1, colour, put = 'set') {
    const n = Math.max(1, Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0))));
    for (let i = 0; i <= n; i++) {
      const t = i / n;
      this[put](x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, typeof colour === 'function' ? colour(t) : colour);
    }
  }
  /** Share of pixels drawn within radius r of the centre. */
  coverage(r) {
    let n = 0, on = 0;
    for (let y = 0; y < this.h; y++) {
      for (let x = 0; x < this.w; x++) {
        if ((x + 0.5 - this.w / 2) ** 2 + (y + 0.5 - this.h / 2) ** 2 > r * r) continue;
        n++;
        on += this.has(x, y);
      }
    }
    return on / n;
  }
  /** Rows [y0, y1) as a new canvas. */
  slice(y0, y1) {
    const c = new Canvas(this.w, y1 - y0);
    this.px.copy(c.px, 0, y0 * this.w * 4, y1 * this.w * 4);
    return c;
  }
  /** Replaces a share of the drawn pixels with `colour` (speckles: berries, rust, dead needles). */
  speckle(r, rate, colour) {
    for (let y = 0; y < this.h; y++) {
      for (let x = 0; x < this.w; x++) {
        if (this.has(x, y) && r() < rate) this.set(x, y, typeof colour === 'function' ? colour() : colour);
      }
    }
  }
}

/**
 * One leaf: an ellipse `len` long and `wid` wide reaching from its stalk at (x, y) along
 * `angle` (radians, y down). Lit from above: its upper side a shade lighter than `tone`.
 */
function leaf(c, x, y, angle, len, wid, pal, tone, put = 'set') {
  const [ax, ay] = [Math.cos(angle), Math.sin(angle)];
  const [mx, my] = [x + (ax * len) / 2, y + (ay * len) / 2];
  if (len < 1.6) {
    c[put](mx, my, shade(pal, tone));
    return;
  }
  const R = Math.ceil(len / 2 + 1);
  for (let py = Math.floor(my) - R; py <= Math.ceil(my) + R; py++) {
    for (let px = Math.floor(mx) - R; px <= Math.ceil(mx) + R; px++) {
      const [dx, dy] = [px - mx, py - my];
      const u = dx * ax + dy * ay;
      const v = -dx * ay + dy * ax;
      if ((u / (len / 2)) ** 2 + (v / (wid / 2)) ** 2 > 1.05) continue;
      // Upper side lighter, lower side and stalk end darker.
      const lit = dy < -0.3 ? 0.2 : dy > 0.4 ? -0.12 : 0;
      const tip = u > len * 0.2 ? 0.06 : u < -len * 0.25 ? -0.08 : 0;
      c[put](px, py, shade(pal, tone + lit + tip));
    }
  }
}

/** Points the direction `angle` partway (`k` in [0, 1]) toward straight down. */
function droopAngle(angle, k) {
  const [x, y] = [Math.cos(angle) * (1 - k), Math.sin(angle) * (1 - k) + k];
  return Math.atan2(y, x);
}

/**
 * Broad-leaved foliage: sprigs of twig reaching in from the edge, leaves along them and
 * scattered between, densest in the middle and thinning to nothing at the edges, in three
 * layers from dark (behind) to light (in front). About half the middle is covered, so crowns
 * built of crossing planes stay see-through.
 */
function broadleaf({ seed, pal, twig, count = 150, len = [2.2, 3.6], wid = [1.3, 2.1], droop = 0.15, sprigs = 5, flat = 0, size = 32 }) {
  const c = new Canvas(size, size);
  const r = rng(seed);
  const C = size / 2;
  const mask = (x, y) => smooth(1.0, 0.45, Math.hypot(x - C, (y - C) * (1 + flat)) / C);
  const anchors = [];
  const twigs = [];
  for (let k = 0; k < sprigs; k++) {
    const a = (k / sprigs) * Math.PI * 2 + r.sym(0.5);
    const r0 = C * r.range(0.5, 0.72);
    const [x0, y0] = [C + Math.cos(a) * r0, C + Math.sin(a) * r0 * (1 - flat * 0.5)];
    const a1 = a + Math.PI + r.sym(0.6);
    const L = C * r.range(0.55, 0.95);
    const [x1, y1] = [x0 + Math.cos(a1) * L, y0 + Math.sin(a1) * L];
    twigs.push([x0, y0, x1, y1]);
    for (let t = 0.05; t <= 1; t += 0.07) anchors.push([x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, a1]);
    // A side twig.
    const t = r.range(0.3, 0.7);
    const [sx, sy] = [x0 + (x1 - x0) * t, y0 + (y1 - y0) * t];
    const a2 = a1 + (r() < 0.5 ? 1 : -1) * r.range(0.6, 1.0);
    const L2 = L * r.range(0.3, 0.5);
    twigs.push([sx, sy, sx + Math.cos(a2) * L2, sy + Math.sin(a2) * L2]);
    for (let s = 0.2; s <= 1; s += 0.15) anchors.push([sx + Math.cos(a2) * L2 * s, sy + Math.sin(a2) * L2 * s, a2]);
  }
  // Twigs were only remembered; leaves go first and twigs show through the gaps behind them.
  c.px.fill(0);
  const layers = [[0.42, 0.18], [0.33, 0.48], [0.25, 0.78]];
  for (const [share, tone] of layers) {
    for (let i = 0; i < count * share; i++) {
      let x, y, angle;
      if (r() < 0.6) {
        const [ax, ay, aa] = r.pick(anchors);
        [x, y] = [ax + r.sym(1.5), ay + r.sym(1.5)];
        angle = aa + (r() < 0.5 ? 1 : -1) * r.range(0.5, 1.4);
      } else {
        [x, y] = [r() * size, r() * size];
        angle = r() * Math.PI * 2;
      }
      if (r() > mask(x, y)) continue;
      angle = droopAngle(angle, droop);
      if (flat) angle = Math.atan2(Math.sin(angle) * (1 - flat), Math.cos(angle));
      // Leaves high in the crown catch more light.
      const t = tone + r.sym(0.14) + (y < C ? 0.06 : -0.04);
      leaf(c, x, y, angle, r.range(...len), r.range(...wid), pal, t);
    }
  }
  for (const [x0, y0, x1, y1] of twigs) c.line(x0, y0, x1, y1, twig, 'under');
  return c;
}

/**
 * A conifer spray seen from the side: a branch from the trunk (left edge) to its tip (right),
 * drooping, with branchlets hanging below it and shorter ones above, each a fishbone of
 * needles; dark inside, light new growth at the tips.
 */
function needleSpray({ seed, pal, wood, size = 32, axisY = 0.3, droop = 7, hang = 1, up = 1, needle = 1.7, density = 0.85, step = [1.6, 2.5] }) {
  const c = new Canvas(size, size);
  const r = rng(seed);
  const axis = (x) => size * axisY + droop * (x / size) ** 1.6;
  const branchlets = [];
  for (let x = 3; x < size - 2; x += r.range(...step)) {
    const t = x / size;
    const reach = clamp(1.15 - Math.abs(t - 0.45) * 1.5, 0.35, 1);
    branchlets.push([x, axis(x), r.range(0.6, 1.25), hang * r.range(5, 12) * reach]);
    if (r() < 0.8) branchlets.push([x, axis(x), -r.range(0.45, 1.0), up * r.range(2.5, 6) * reach]);
  }
  const needles = (x, y, ang, len, light) => {
    const n = Math.ceil(len);
    for (let s = 0; s <= n; s++) {
      const [px, py] = [x + Math.cos(ang) * s, y + Math.sin(ang) * s];
      const tip = s / Math.max(1, n);
      for (const side of [-1, 1]) {
        if (r() > density) continue;
        const na = ang + side * r.range(0.55, 1.0);
        const nl = needle * r.range(0.8, 1.35);
        const tone = light + 0.45 * tip + r.sym(0.16);
        c.line(px, py, px + Math.cos(na) * nl, py + Math.sin(na) * nl, shade(pal, tone));
      }
    }
  };
  // Behind: the branch and the branchlet stems; then needles, darker ones first.
  c.line(0, axis(0), size - 1, axis(size - 1), (t) => (t < 0.55 ? wood : shade(pal, 0.15)));
  for (const [x, y, ang, len] of branchlets) {
    c.line(x, y, x + Math.cos(ang) * len, y + Math.sin(ang) * len, shade(pal, 0.05));
  }
  for (const [x, y, ang, len] of branchlets) needles(x, y, ang, len, 0.22);
  needles(size * 0.5, axis(size * 0.5), Math.atan2(axis(size - 1) - axis(size * 0.5), size * 0.5), size * 0.5 - 1, 0.4);
  for (const [x, y, ang, len] of branchlets) c.set(x + Math.cos(ang) * len, y + Math.sin(ang) * len, shade(pal, 1));
  return c;
}

/**
 * Pine needles in brushes: short twigs across the plane, each ending in a dense brush of long
 * needles fanning forward (up and out), dark inside and light at the tips.
 */
function pineTufts({ seed, pal, wood, size = 32, tufts = 6, needle = [5, 8], count = 30, spread = 0.85 }) {
  const c = new Canvas(size, size);
  const r = rng(seed);
  const C = size / 2;
  const brushes = [];
  for (let k = 0; k < tufts; k++) {
    // Spread over the disc, pointing away from the middle and upward.
    const a = (k / tufts) * Math.PI * 2 + r.sym(0.4);
    const d = C * r.range(0.15, 0.45);
    const [x, y] = [C + Math.cos(a) * d, C + Math.sin(a) * d + 3];
    const dir = Math.atan2(Math.sin(a) * 0.5 - 1, Math.cos(a));
    brushes.push([x, y, dir]);
  }
  for (const [x, y, dir] of brushes) c.line(x - Math.cos(dir) * 4, y - Math.sin(dir) * 4, x, y, wood);
  for (const pass of [0, 1, 2]) {
    for (const [x, y, dir] of brushes) {
      for (let i = 0; i < count / 3; i++) {
        const na = dir + r.sym(spread);
        const nl = r.range(...needle) * (1 - 0.3 * Math.abs(na - dir) / spread);
        const tone = 0.15 + pass * 0.28 + r.sym(0.1);
        c.line(x, y, x + Math.cos(na) * nl, y + Math.sin(na) * nl + 0.12 * nl, (t) => shade(pal, tone + 0.25 * t));
      }
    }
  }
  return c;
}

/** Weeping willow: strands hanging from the top edge, narrow leaves along them. */
function willow({ seed, pal, wood, size = 32, strands = 9 }) {
  const c = new Canvas(size, size);
  const r = rng(seed);
  for (let k = 0; k < strands; k++) {
    const x0 = 2 + ((k + 0.5) / strands) * (size - 4) + r.sym(1.5);
    const y0 = r.range(0, 5);
    const L = r.range(size * 0.55, size - 1 - y0);
    const [amp, freq, phase] = [r.range(0.5, 1.6), r.range(0.15, 0.3), r() * 6];
    const x = (y) => x0 + amp * Math.sin((y - y0) * freq + phase) + (y - y0) * 0.06;
    for (let y = y0; y < y0 + L; y++) c.set(x(y), y, (y - y0) / L < 0.3 ? wood : shade(pal, 0.1));
    for (let y = y0 + 1; y < y0 + L; y += r.range(1.2, 2.0)) {
      const side = r() < 0.5 ? -1 : 1;
      const a = Math.PI / 2 + side * r.range(0.35, 0.8);
      leaf(c, x(y), y, a, r.range(2.6, 4), 1.1, pal, 0.35 + r.sym(0.25) + (y < size / 2 ? 0.12 : 0));
    }
  }
  return c;
}

/** One grass blade from the bottom row up `h` px, leaning `lean` (px per px) with a curve. */
function blade(c, x0, h, lean, colour, curve = 1.7, bottom = c.h - 1) {
  for (let i = 0; i <= h; i++) {
    const t = i / Math.max(1, h);
    c.set(x0 + lean * h * t ** curve, bottom - i, colour(t));
  }
  return [x0 + lean * h, bottom - h];
}

/**
 * Grass in several shades, tinted by the game (grey) unless `colour` is given: `n` blades,
 * each its own shade, lighter toward the tip, curving out and some bending over. Returns the
 * blade tips, for seed heads.
 */
function grassBlades(c, r, { n, h, lean = 0.45, dark = 0.38, light = 0.95, colour = null }) {
  const tips = [];
  for (let k = 0; k < n; k++) {
    const x0 = r.range(1, c.w - 2);
    const height = Math.round(r.range(...h));
    const l = r.sym(lean) + ((x0 - c.w / 2) / c.w) * 0.4;
    const base = dark + (light - dark) * r.range(0.05, 0.75);
    const col = colour ? (t) => colour(base, t) : (t) => grey(base + 0.25 * t);
    // Some blades bend over near the tip.
    const bend = r() < 0.3 ? r.range(1.5, 3) * Math.sign(l || 1) : 0;
    let [tx, ty] = [x0, c.h - 1];
    for (let i = 0; i <= height; i++) {
      const t = i / Math.max(1, height);
      [tx, ty] = [x0 + l * height * t ** 1.8 + bend * Math.max(0, t - 0.7) / 0.3, c.h - 1 - i + Math.max(0, t - 0.8) * bend * 1.5];
      c.set(tx, ty, col(t));
    }
    tips.push([tx, ty]);
  }
  return tips;
}

/** A seed head on a blade tip: a small drooping spray of grains. */
function seedHead(c, r, x, y, pal, size = 3) {
  const lean = r() < 0.5 ? -1 : 1;
  for (let i = 0; i < size + 1; i++) {
    c.set(x + (i > 1 ? lean * Math.floor(i / 2) * 0.6 : 0), y + i - 1, r.pick(pal));
    if (i > 0 && r() < 0.6) c.set(x + lean * (Math.floor(i / 2) + 1), y + i, r.pick(pal));
  }
}

/**
 * A stretch of palm frond: the midrib along the top edge (v = 0), leaflets leaving it every
 * couple of pixels and slanting toward the tip (+u), longest in the middle, some browned at
 * their tips; see-through between them.
 */
function palmFrond({ seed, pal, rib, size = 32 }) {
  const c = new Canvas(size, size);
  const r = rng(seed);
  for (let x = 0; x < size; x++) c.set(x, 0, rib);
  for (let x = 0.5; x < size; x += r.range(1.7, 2.3)) {
    const len = (size - 4) * r.range(0.8, 1.0);
    const ang = r.range(0.95, 1.2); // from the midrib, toward the tip
    const [dx, dy] = [Math.cos(ang), Math.sin(ang)];
    const brown = r() < 0.12;
    const n = Math.ceil(len);
    for (let s = 1; s <= n; s++) {
      const t = s / n;
      const col = brown && t > 0.75 ? '#8a7a3c' : shade(pal, 0.25 + 0.55 * t + r.sym(0.06));
      c.set((x + dx * s) % size, 1 + dy * s, col);
    }
  }
  return c;
}

/**
 * A fan palm's leaf: from the top of its stalk at the bottom middle, stiff pleated segments
 * fanning out over a little more than a half circle, each splitting at its tip into two
 * hanging threads; see-through between the tips.
 */
function fanLeaf({ seed, pal, size = 32 }) {
  const c = new Canvas(size, size);
  const r = rng(seed);
  const [cx, cy] = [size / 2, size - 3];
  for (let y = cy; y < size; y++) c.set(cx, y, pal[1]);
  for (let a = -1.75; a <= 1.75; a += r.range(0.12, 0.16)) {
    const len = size * 0.47 * r.range(0.85, 1.0);
    const [dx, dy] = [Math.sin(a), -Math.cos(a)];
    const fold = Math.round(a / 0.14) % 2 === 0 ? 0.08 : -0.06;
    c.line(cx, cy, cx + dx * len, cy + dy * len, (t) => shade(pal, 0.3 + 0.45 * t + fold));
    // The segment widens outward; its tip splits and hangs.
    c.line(cx + dx * len * 0.35 + 0.6, cy + dy * len * 0.35, cx + dx * len * 0.9 + 0.6, cy + dy * len * 0.9, (t) => shade(pal, 0.35 + 0.4 * t + fold));
    const [tx, ty] = [cx + dx * len, cy + dy * len];
    for (const side of [-0.35, 0.35]) {
      const b = a + side;
      c.line(tx, ty, tx + Math.sin(b) * 2.5, ty - Math.cos(b) * 2.5 + 1.8, shade(pal, 0.85));
    }
  }
  return c;
}

// --- foliage (32×32) ---
const FOLIAGE = {
  // Sugar maple: mid green, broad lobed leaves in big clusters.
  foliage_maple: broadleaf({ seed: 0x3a91, pal: ['#22381a', '#2f4b20', '#3e6128', '#517a31', '#67923d', '#82aa4c', '#9fbe62'],
    twig: '#4a3f33', count: 170, len: [2.4, 3.8], wid: [1.6, 2.4] }),
  // Red oak: darker, glossier, leaves a little longer.
  foliage_oak: broadleaf({ seed: 0x0a4c, pal: ['#1d3016', '#28401c', '#355424', '#45692b', '#587f34', '#6f9641', '#8aac52'],
    twig: '#4b3d30', count: 160, len: [2.6, 4.0], wid: [1.4, 2.2], sprigs: 6 }),
  // Birch: small, light, yellow-green leaves hanging from fine drooping twigs; sparse.
  foliage_birch: broadleaf({ seed: 0xb1c4, pal: ['#2e4a1c', '#3f6124', '#52782d', '#679037', '#7ea544', '#98ba55', '#b4cd6c'],
    twig: '#5b4f43', count: 135, len: [1.8, 2.8], wid: [1.2, 1.7], droop: 0.45, sprigs: 7 }),
  // Beech: fresh bright green, oval leaves in flat sprays, dense.
  foliage_beech: broadleaf({ seed: 0xbeec, pal: ['#26401a', '#335521', '#436d2a', '#578735', '#6ea041', '#89b852', '#a6cb68'],
    twig: '#5a5048', count: 185, len: [2.4, 3.4], wid: [1.5, 2.1], droop: 0.1, flat: 0.25 }),
  // Aspen: round leaves, golden yellow with some still green.
  foliage_aspen: broadleaf({ seed: 0xa59e, pal: ['#4a4a1e', '#6a6424', '#8c8030', '#ab9a3a', '#c6b048', '#dcc65c', '#ecd97a'],
    twig: '#5d564a', count: 150, len: [2.0, 3.0], wid: [1.7, 2.3], droop: 0.25 }),
  // Hawthorn: small, dark, crowded leaves, a few red haws.
  foliage_hawthorn: (() => {
    const c = broadleaf({ seed: 0x4a77, pal: ['#1a2c14', '#24391a', '#2f4920', '#3c5c27', '#4c7030', '#5f853a', '#789b48'],
      twig: '#3f362e', count: 220, len: [1.8, 2.6], wid: [1.2, 1.7], sprigs: 8 });
    c.speckle(rng(0x4a78), 0.025, '#8e2a22');
    return c;
  })(),
  // Dark oak (and the like): deep green, heavy.
  foliage_dark_oak: broadleaf({ seed: 0xd0a4, pal: ['#16260f', '#1f3315', '#2a431c', '#365524', '#43682c', '#557d37', '#6c9345'],
    twig: '#3b3129', count: 175, len: [2.4, 3.6], wid: [1.5, 2.2] }),
  // Acacia: tiny feathery leaflets in flat layers, olive.
  foliage_acacia: broadleaf({ seed: 0xacac, pal: ['#2c3618', '#3a4720', '#4b5a29', '#5e6f33', '#73853e', '#8a9b4c', '#a3b25f'],
    twig: '#4d4033', count: 260, len: [1.2, 2.0], wid: [1.0, 1.3], droop: 0, flat: 0.6, sprigs: 7 }),
  // Juniper: scale-leaved, dense, dark blue-green, pale blue berries.
  foliage_juniper: (() => {
    const c = broadleaf({ seed: 0x1a17, pal: ['#16271f', '#1e3427', '#284430', '#33553a', '#406746', '#4f7a53', '#628d63'],
      twig: '#4a3b2f', count: 300, len: [1.2, 2.0], wid: [1.0, 1.4], droop: 0.05, sprigs: 8 });
    const r = rng(0x1a19);
    c.speckle(rng(0x1a18), 0.02, () => (r() < 0.5 ? '#7d8fae' : '#97a6c2'));
    return c;
  })(),
  // Willow: narrow leaves on hanging strands, yellow-green.
  foliage_willow: willow({ seed: 0x3170, pal: ['#3b4a1e', '#4e6026', '#627730', '#788f3b', '#8ea648', '#a5ba5a', '#bccd72'], wood: '#6b5c3c' }),
  // Spruce: dark sprays, reddish-brown flecks, light new growth.
  foliage_spruce: (() => {
    const c = needleSpray({ seed: 0x59ce, pal: ['#16261a', '#1f3421', '#2a4429', '#365532', '#45683a', '#5b7f44', '#77984f', '#95b05e'],
      wood: '#4a382c', droop: 8, hang: 1.0 });
    const r = rng(0x59d0);
    c.speckle(rng(0x59cf), 0.035, () => (r() < 0.5 ? '#6e4232' : '#5a3a2c'));
    return c;
  })(),
  // Balsam fir: flatter, denser, darker, short needles.
  foliage_fir: needleSpray({ seed: 0xf1a5, pal: ['#112016', '#182c1d', '#203a25', '#2a4a2e', '#355c38', '#466f45', '#5d8654'],
    wood: '#3e3128', droop: 3, hang: 0.55, up: 0.9, needle: 1.4, density: 0.95, step: [1.3, 2.0], axisY: 0.42 }),
  // Larch: soft tufts of short, light yellow-green needles on drooping shoots (the bald
  // cypress's feathery sprays too).
  foliage_larch: needleSpray({ seed: 0x1a6c, pal: ['#3a4a18', '#4c6020', '#5f7628', '#748c31', '#8aa23c', '#a2b84a', '#bccd60'],
    wood: '#5a4232', droop: 10, hang: 0.9, up: 0.7, needle: 1.2, density: 0.7, step: [1.4, 2.2] }),
  // Pines: long needles in tufts, grey-green.
  // Mangrove: thick, glossy, oval leaves, bright yellow-green.
  foliage_mangrove: broadleaf({ seed: 0x3a96, pal: ['#1f3414', '#2c4a1a', '#3c6222', '#4e7a2a', '#629234', '#79a83f', '#93bd52'],
    twig: '#5a3a2e', len: [2.6, 3.9], wid: [1.5, 2.3] }),
  // Palm fronds: leaflets from a midrib along the top edge, slanting toward the tip (right).
  foliage_palm: palmFrond({ seed: 0x9a1f, pal: ['#1f3a14', '#2c5019', '#3a6620', '#4a7d28', '#5d9432', '#74a940', '#8cbd52'], rib: '#9fa05a' }),
  // A fan palm's leaf: stiff segments fanning out from the top of its stalk, split at the tips.
  foliage_fan_palm: fanLeaf({ seed: 0xfa9f, pal: ['#1e3818', '#2a4c1e', '#376226', '#46792f', '#578f39', '#6aa345', '#80b656'] }),
  foliage_pine: pineTufts({ seed: 0x9a1e, pal: ['#172619', '#203424', '#2b4430', '#38563b', '#476947', '#5a7d56', '#729468'],
    wood: '#5b4433', tufts: 7, needle: [5, 9], count: 66, spread: 0.75 }),
};
// Hand-tuned seeds can give one texture too little cover; report it.
for (const [name, c] of Object.entries(FOLIAGE)) {
  const cov = c.coverage(12);
  if (cov < 0.3 || cov > 0.75) console.warn(`${name}: ${Math.round(cov * 100)}% cover in the middle`);
}

// --- ground plants (16×16) ---
const GROUND = {};

// Heather (ling): a low, wide mound of woody stems crowded with tiny dark olive leaves, the
// upper shoots carrying a few spikes of small dusky-mauve flowers.
GROUND.heather = (() => {
  const c = new Canvas(16, 16);
  const r = rng(0x4ea7);
  const wood = ['#4b3a2a', '#5a4632'];
  const leafPal = ['#3f4c2a', '#4c5a32', '#56643a', '#5f6b3c', '#68703f'];
  const flower = ['#93628d', '#a7759f', '#81547b', '#b386ab'];
  for (let k = 0; k < 11; k++) {
    const x0 = 1.5 + k * 1.3 + r.sym(0.4);
    const lean = ((x0 - 7.5) / 7.5) * 0.7 + r.sym(0.12);
    const top = 8 + Math.abs(x0 - 7.5) * 0.45 + r() * 1.5;
    const flowering = r() < 0.6;
    let x = x0;
    const n = 15 - top;
    for (let y = 15, i = 0; y >= top; y--, i++) {
      x += lean * 0.3 + r.sym(0.2);
      const f = i / n;
      const bloom = flowering && f > 0.65 && r() < 0.6;
      c.set(x, y, f < 0.2 ? r.pick(wood) : bloom ? r.pick(flower) : r.pick(leafPal));
      if (f > 0.15 && r() < 0.85) {
        const dx = (i + Math.round(x)) % 2 ? -1 : 1;
        c.under(x + dx, y, bloom && r() < 0.4 ? r.pick(flower) : r.pick(leafPal));
      }
    }
  }
  return c;
})();

// Cotton grass (bog cotton): a tuft of slender sedge leaves, and two stalks tipped with white
// cotton.
GROUND.cotton_grass = (() => {
  const c = new Canvas(16, 16);
  const r = rng(0xc077);
  const bladePal = ['#6c7a3a', '#5d6a33', '#7a8645', '#556030', '#80803f'];
  for (let k = 0; k < 8; k++) {
    const x0 = 4 + r() * 8;
    blade(c, x0, Math.round(r.range(4, 7)), ((x0 - 8) / 8) * 0.4 + r.sym(0.2), () => r.pick(bladePal), 1.3);
  }
  for (const [x0, top] of [[6 + r() * 1.5, 5 + r()], [9 + r() * 1.5, 6.5 + r()]]) {
    const [x, y] = blade(c, x0, Math.round(15 - top - 2), r.sym(0.06), () => r.pick(['#7a8048', '#6e7440']), 1);
    for (const [dx, dy] of [[0, -2], [0, -1], [0, 0], [1, -1], [r() < 0.5 ? -1 : 1, -2]]) {
      c.set(x + dx, y + dy, r.pick(['#f6f6f0', '#ebebe2', '#ffffff', '#dddcd2']));
    }
  }
  return c;
})();

// Meadow grass: fine blades in several shades, tinted by the biome. Its seed heads are a
// separate, untinted texture drawn over it.
{
  const c = new Canvas(16, 16), heads = new Canvas(16, 16);
  const r = rng(0x6a55);
  const tips = grassBlades(c, r, { n: 18, h: [4, 12] });
  for (const [x, y] of tips) if (y < 6 && r() < 0.4) seedHead(heads, r, x, y, ['#b9ac84', '#a0926c', '#cfc49d', '#8d8060'], 3);
  GROUND.meadow_grass = c;
  GROUND.meadow_grass_heads = heads;
}

// Tall grasses stand under eye height (a block and a half at most), so you see over a field of
// them, in three heights the model picks among by position. Each is the whole plant, 16×32 from
// the ground up, drawn by the lower block. Blade heights in px:
const TALL_HEIGHTS = [[8, 15], [10, 18], [12, 21]];

// Tall meadow grass: taller blades, flowering plumes on many.
const MEADOW_HEADS = ['#b4a27c', '#998763', '#cdbf96', '#86775a', '#a89a8a'];
TALL_HEIGHTS.forEach((h, v) => {
  const c = new Canvas(16, 32), heads = new Canvas(16, 32);
  const r = rng(0x7a11 + v);
  const tips = grassBlades(c, r, { n: 18, h, lean: 0.32 });
  for (const [x, y] of tips) if (y < 31 - h[0] - 2 && r() < 0.55) seedHead(heads, r, x, y, MEADOW_HEADS, 4);
  GROUND[`tall_meadow_grass_${v}`] = c;
  GROUND[`tall_meadow_grass_heads_${v}`] = heads;
});
{
  const c = new Canvas(16, 16);
  const r = rng(0x7a10);
  const tips = grassBlades(c, r, { n: 16, h: [7, 14], lean: 0.32 });
  for (const [x, y] of tips) if (y < 5 && r() < 0.5) seedHead(c, r, x, y, MEADOW_HEADS, 3);
  GROUND.tall_meadow_grass_icon = c;
}

// Golden grass: dry, straw-coloured, feathery heads (untinted).
const STRAW = ['#5e5834', '#77703f', '#8f844a', '#a69756', '#bba963', '#cdb973', '#dcc988'];
const STRAW_HEADS = ['#d6c590', '#c4b07c', '#e2d4a6', '#b9a571'];
const straw = (base, t) => shade(STRAW, (base - 0.38) / 0.57 + 0.25 * t);
{
  const c = new Canvas(16, 16);
  const r = rng(0x9017);
  const tips = grassBlades(c, r, { n: 16, h: [5, 15], lean: 0.5, colour: straw });
  for (const [x, y] of tips) if (y < 7 && r() < 0.5) seedHead(c, r, x, y, STRAW_HEADS, 3);
  GROUND.golden_grass = c;
}
TALL_HEIGHTS.forEach((h, v) => {
  const c = new Canvas(16, 32);
  const r = rng(0x9018 + v);
  const tips = grassBlades(c, r, { n: 18, h, lean: 0.38, colour: straw });
  for (const [x, y] of tips) if (y < 31 - h[0] - 2 && r() < 0.6) seedHead(c, r, x, y, STRAW_HEADS, 4);
  GROUND[`tall_golden_grass_${v}`] = c;
});
{
  const c = new Canvas(16, 16);
  const r = rng(0x9010);
  const tips = grassBlades(c, r, { n: 16, h: [7, 14], lean: 0.38, colour: straw });
  for (const [x, y] of tips) if (y < 5 && r() < 0.6) seedHead(c, r, x, y, STRAW_HEADS, 3);
  GROUND.tall_golden_grass_icon = c;
}

// Reeds (common reed): tall straight stems, long ribbon leaves arching out and down, and
// drooping purple-brown plumes.
{
  const c = new Canvas(16, 32);
  const r = rng(0x4eed);
  const stem = ['#7e8c48', '#8d9a52', '#9ca85c'];
  const leafPal = ['#556f2e', '#647f35', '#748f3e', '#87a24a', '#9bb45a'];
  const plume = ['#6f5a4a', '#87705a', '#9e876c', '#b39e80', '#c7b495'];
  const stems = [[3.5, 30], [7.5, 26], [11.5, 28], [5.5, 22]].map(([x, h]) => [x + r.sym(0.8), Math.round(h + r.sym(2))]);
  for (const [x0, h] of stems) {
    const lean = r.sym(0.05);
    const at = (i) => [x0 + lean * i, 31 - i];
    for (let i = 0; i <= h; i++) c.set(...at(i), r.pick(stem));
    // Leaves from nodes: out at 30-50 degrees, arching over.
    for (let i = 3 + r.range(0, 2); i < h - 6; i += r.range(4, 6)) {
      const [x, y] = at(i);
      const side = r() < 0.5 ? -1 : 1;
      const L = r.range(6, 9);
      let [lx, ly] = [x, y];
      for (let s = 1; s <= L; s++) {
        const t = s / L;
        const [nx, ny] = [x + side * s * 0.5, y - s * 0.95 + t * t * L * 1.1];
        c.line(lx, ly, nx, ny, shade(leafPal, 0.3 + 0.55 * t + r.sym(0.08)));
        [lx, ly] = [nx, ny];
      }
    }
    // A plume nodding to one side.
    const [tx, ty] = at(h);
    const side = r() < 0.5 ? -1 : 1;
    for (let i = 0; i < 8; i++) {
      const w = i < 2 ? 1 : i < 6 ? 2 : 1;
      const x = tx + side * (i > 3 ? (i - 3) * 0.5 : 0);
      for (let k = 0; k < w; k++) c.set(x + k * side * -1, ty + i - 1, shade(plume, 0.25 + 0.6 * r() - i * 0.04));
    }
  }
  GROUND.reeds_top = c.slice(0, 16);
  GROUND.reeds_bottom = c.slice(16, 32);
}

/**
 * Fern fronds (bracken): stems curving up and out from the bottom, leaflets in pairs along
 * them with gaps between, longest low down and shortening to the tip.
 */
function fronds(seed, pal, stemColour, count = 3, h = [11, 15]) {
  const c = new Canvas(16, 16);
  const r = rng(seed);
  for (let k = 0; k < count; k++) {
    const x0 = 8 + r.sym(2.5);
    const side = k % 2 ? 1 : -1;
    const H = r.range(...h);
    const reach = r.range(3, 6);
    const at = (t) => [x0 + side * reach * t ** 1.3, 15 - H * (t - 0.3 * t * t * t)];
    for (let i = 0; i <= 20; i++) c.set(...at(i / 20), stemColour);
    for (let t = 0.3; t < 0.97; t += 0.11 + r.sym(0.02)) {
      const [x, y] = at(t);
      const L = 1 + (1 - t) * 3.2;
      for (const s of [-1, 1]) {
        const [ex, ey] = [x + s * L, y + L * 0.35];
        c.line(x, y, ex, ey, (u) => shade(pal, 0.3 + 0.55 * u + r.sym(0.1)));
      }
    }
  }
  return c;
}
GROUND.bracken = fronds(0xb4ac, ['#2e4a1e', '#3b5e25', '#4a722d', '#5c8836', '#71a043', '#8bb655'], '#5d6b34', 2);
GROUND.dead_bracken = fronds(0xdeab, ['#5e3e1e', '#764e24', '#8d5f2c', '#a67236', '#bb8542', '#cf9c58'], '#6a4a2a', 2);

// Sedge: a dark green tuft of arching blades.
{
  const c = new Canvas(16, 16);
  const r = rng(0x5ed6);
  const pal = ['#33482a', '#3f5730', '#4b6637', '#5a773f', '#6a8848'];
  for (let k = 0; k < 14; k++) {
    const x0 = 8 + r.sym(2.5);
    const h = Math.round(r.range(6, 13));
    const lean = r.sym(0.9);
    const tone = 0.2 + 0.7 * (k / 14);
    for (let i = 0; i <= h; i++) {
      const t = i / h;
      // Arching: out, then over.
      c.set(x0 + lean * h * t ** 1.3, 15 - i + Math.max(0, t - 0.75) * Math.abs(lean) * 6, shade(pal, tone + 0.2 * t + r.sym(0.1)));
    }
  }
  GROUND.sedge = c;
}

// Lupine: palmate leaves low down, spikes of blue-violet flowers.
{
  const c = new Canvas(16, 16);
  const r = rng(0x10b1);
  const leafPal = ['#2f4f2a', '#3b6233', '#4a753c', '#5c8a48'];
  const flower = ['#4c4596', '#5e55ad', '#7268c4', '#8a80d6', '#a59de6', '#b892cf'];
  for (let k = 0; k < 4; k++) {
    const [cx, cy] = [3 + k * 3.3 + r.sym(0.8), 13 + r.sym(1)];
    for (let a = 0; a < 7; a++) {
      const ang = Math.PI + (a / 6) * Math.PI + r.sym(0.15);
      c.line(cx, cy, cx + Math.cos(ang) * 2.4, cy + Math.sin(ang) * 2.0, (t) => shade(leafPal, 0.2 + 0.7 * t));
    }
  }
  for (const [x0, top] of [[5 + r.sym(1), 1 + r() * 2], [10.5 + r.sym(1), 3 + r() * 2]]) {
    const [x, y] = blade(c, x0, Math.round(15 - top), r.sym(0.05), () => '#4a6a36', 1);
    for (let i = 0; i < 9; i++) {
      const t = i / 9;
      const col = shade(flower, 0.85 - 0.6 * t + r.sym(0.12));
      c.set(x, y + i, col);
      if (i > 0) c.set(x + (i % 2 ? 1 : -1), y + i, shade(flower, 0.7 - 0.6 * t + r.sym(0.12)));
    }
  }
  GROUND.lupine = c;
}

// Bilberry: a knee-high twiggy shrub, small oval leaves, a few dark blue berries.
{
  const c = new Canvas(16, 16);
  const r = rng(0xb11b);
  const leafPal = ['#2a4a22', '#335a29', '#3e6a31', '#4c7c3a', '#5e8f45'];
  for (let k = 0; k < 9; k++) {
    const x0 = 8 + r.sym(5);
    const h = Math.round(r.range(4, 9));
    const lean = r.sym(0.5);
    for (let i = 0; i <= h; i++) {
      const [x, y] = [x0 + lean * i * 0.5, 15 - i];
      c.set(x, y, '#5a6a32');
      if (i > 1 && r() < 0.8) leaf(c, x, y, r() < 0.5 ? Math.PI * 1.15 : -0.15, r.range(1.6, 2.6), 1.2, leafPal, 0.3 + r.sym(0.25));
    }
  }
  const berries = rng(0xb11d);
  c.speckle(rng(0xb11c), 0.03, () => (berries() < 0.5 ? '#2c2f55' : '#3a3d6b'));
  GROUND.bilberry = c;
}

// Water lily: a round pad with a notch (seen from above) and a white flower.
{
  const c = new Canvas(16, 16);
  const r = rng(0x111e);
  const pal = ['#2c5226', '#36612c', '#417033', '#4f803c', '#5f9047'];
  for (let y = 0; y < 16; y++) {
    for (let x = 0; x < 16; x++) {
      const [dx, dy] = [x - 7.5, y - 7.5];
      const d = Math.hypot(dx, dy);
      const notch = dy < 0 && Math.abs(dx) < -dy * 0.22 + 0.3;
      if (d > 7.2 || notch) continue;
      const vein = Math.abs(Math.atan2(dy, dx) * 4 / Math.PI % 1) < 0.08;
      c.set(x, y, shade(pal, 0.55 + (vein ? 0.3 : 0) - d / 30 + r.sym(0.1)));
    }
  }
  GROUND.water_lily_pad = c;
  const f = new Canvas(16, 16);
  const petals = ['#d8d8cc', '#e8e8de', '#f6f6f0', '#ffffff'];
  for (let i = 0; i < 9; i++) {
    const a = (i / 9) * Math.PI * 2;
    f.line(8, 11, 8 + Math.cos(a) * 4, 11 + Math.sin(a) * 2.2 - 1.5, (t) => shade(petals, 0.4 + 0.6 * t));
  }
  for (const [dx, dy] of [[0, 0], [1, 0], [0, -1], [1, -1]]) f.set(7.5 + dx, 10 + dy, r.pick(['#e2bf3a', '#cfa92c', '#efd25a']));
  GROUND.water_lily_flower = f;
}

// --- desert plants ---

// Saguaro: vertical ribs, a groove between each, pale spines in tufts along the crests.
const SAGUARO = ['#2c452f', '#3b5a3b', '#4b6d47', '#5b7f53', '#6b8f60'];
{
  const c = new Canvas(16, 16);
  const r = rng(0x5a6a);
  for (let y = 0; y < 16; y++) {
    for (let x = 0; x < 16; x++) {
      const k = x % 4; // groove, flank, crest, flank
      const base = [0.05, 0.45, 0.8, 0.5][k];
      c.set(x, y, shade(SAGUARO, base + r.sym(0.12)));
    }
  }
  for (let x = 2; x < 16; x += 4) {
    const phase = Math.floor(r() * 3);
    for (let y = phase; y < 16; y += 3) {
      c.set(x, y, r() < 0.55 ? r.pick(['#d6cfae', '#c9c09a', '#e4dec4']) : '#4a4632');
    }
  }
  GROUND.saguaro = c;
  // Top: ribs running in to a crown of felted areoles, a few creamy blossoms.
  const t = new Canvas(16, 16);
  for (let y = 0; y < 16; y++) {
    for (let x = 0; x < 16; x++) {
      const [dx, dy] = [x + 0.5 - 8, y + 0.5 - 8];
      const d = Math.hypot(dx, dy), a = Math.atan2(dy, dx);
      const rib = Math.sin(a * 12) > 0.2 ? 0.7 : 0.25;
      t.set(x, y, d < 2.6 ? r.pick(['#8f8566', '#a0967a', '#7c7358']) : shade(SAGUARO, rib - 0.1 * (d / 8) + r.sym(0.1)));
    }
  }
  for (let i = 0; i < 4; i++) {
    const a = r() * Math.PI * 2, d = r.range(2.8, 4.2);
    const [x, y] = [8 + Math.cos(a) * d, 8 + Math.sin(a) * d];
    t.set(x, y, '#f4f0dc');
    t.set(x + 1, y, '#ece6cc');
    t.set(x + 0.5, y + 0.5, '#e6c84a');
  }
  GROUND.saguaro_top = t;
  // The item: a trunk with an arm either side.
  const it = new Canvas(16, 16);
  const col = (x0, x1, y0, y1) => {
    for (let y = y0; y <= y1; y++) for (let x = x0; x <= x1; x++) it.set(x, y, shade(SAGUARO, (x - x0) % 2 ? 0.65 : 0.3));
  };
  col(6, 9, 1, 15);
  col(2, 4, 4, 9);
  col(11, 13, 2, 8);
  for (let x = 3; x <= 5; x++) {
    it.set(x, 9, SAGUARO[2]);
    it.set(x, 10, SAGUARO[1]);
  }
  for (let x = 10; x <= 12; x++) {
    it.set(x, 8, SAGUARO[2]);
    it.set(x, 9, SAGUARO[1]);
  }
  GROUND.saguaro_item = it;
}

// Prickly pear: flat oval pads stacked on each other's rims, dotted with areoles, a few
// magenta fruits and a yellow flower on the top edges.
{
  const c = new Canvas(16, 16);
  const r = rng(0x9e6a);
  const pal = ['#2f5a2a', '#3e6b34', '#4e7f3f', '#5f924a', '#73a557'];
  const pad = (cx, cy, rx, ry, tilt, tone) => {
    for (let y = Math.floor(cy - ry - 1); y <= cy + ry + 1; y++) {
      for (let x = Math.floor(cx - rx - 1); x <= cx + rx + 1; x++) {
        const [u, v] = [x + 0.5 - cx, y + 0.5 - cy];
        const [ru, rv] = [u * Math.cos(tilt) + v * Math.sin(tilt), -u * Math.sin(tilt) + v * Math.cos(tilt)];
        const e = (ru / rx) ** 2 + (rv / ry) ** 2;
        if (e > 1) continue;
        const edge = e > 0.7 ? -0.25 : 0;
        const lit = rv < -ry * 0.3 ? 0.12 : 0;
        c.set(x, y, shade(pal, tone + edge + lit + r.sym(0.06)));
        if ((x + 2 * y) % 3 === 0 && e < 0.75 && r() < 0.5) c.set(x, y, r.pick(['#c9c38a', '#b5ad78']));
      }
    }
  };
  const pads = [[8, 12.5, 3.2, 3.6, 0, 0.45], [5, 7.5, 2.6, 3.1, -0.45, 0.55], [11, 7, 2.6, 3, 0.4, 0.6], [8.5, 3.6, 2.2, 2.6, 0.15, 0.7], [3, 2.8, 1.8, 2.2, -0.7, 0.62]];
  for (const [cx, cy, rx, ry, tilt, tone] of pads) pad(cx, cy, rx, ry, tilt, tone);
  for (const [x, y] of [[6.5, 4.3], [12.5, 3.6], [10, 0.8]]) {
    c.set(x, y, '#a8234a');
    c.set(x, y + 1, '#c2365c');
    c.set(x + 1, y, '#8e1c3e');
  }
  for (const [dx, dy, col] of [[0, 0, '#f0d040'], [1, 0, '#f6e070'], [0, -1, '#e8c230'], [1, -1, '#f0d040'], [0.5, -0.5, '#c88a20']]) c.set(2.5 + dx, 0.8 + dy, col);
  GROUND.prickly_pear = c;
}

// Barrel cactus: fat ribs crossed by hooked red spines; the top a dome ringed with flowers.
{
  const r = rng(0xba22);
  const pal = ['#2e5230', '#3f6a3a', '#567f45', '#6a9454'];
  const c = new Canvas(16, 16);
  for (let y = 0; y < 16; y++) {
    for (let x = 0; x < 16; x++) {
      const k = x % 3;
      c.set(x, y, shade(pal, [0.1, 0.6, 0.85][k] + r.sym(0.1)));
    }
  }
  for (let x = 1; x < 16; x += 3) {
    for (let y = r() < 0.5 ? 0 : 1; y < 16; y += 2) {
      if (r() < 0.75) c.set(x + (r() < 0.5 ? -1 : 1), y, r.pick(['#c0503a', '#a83c2c', '#d8b060']));
    }
  }
  GROUND.barrel_cactus_side = c;
  const t = new Canvas(16, 16);
  for (let y = 0; y < 16; y++) {
    for (let x = 0; x < 16; x++) {
      const [dx, dy] = [x + 0.5 - 8, y + 0.5 - 8];
      const d = Math.hypot(dx, dy), a = Math.atan2(dy, dx);
      let col = shade(pal, (Math.sin(a * 10) > 0 ? 0.7 : 0.3) + r.sym(0.1));
      if (d > 2.2 && d < 4 && r() < 0.8) col = r.pick(['#f0b030', '#e8961e', '#f6c64a', '#d87818']);
      if (d < 2.2) col = r.pick(['#8a7a52', '#9c8c60', '#c0503a']);
      t.set(x, y, col);
    }
  }
  GROUND.barrel_cactus_top = t;
}

// Cholla (teddy-bear): a short dark trunk carrying jointed branches so thick with pale gold
// spines that they glow against the light.
{
  const c = new Canvas(16, 16);
  const r = rng(0xc401);
  const fuzz = ['#cbbd84', '#d8cf9a', '#e6dcb0', '#f2ead0'];
  c.line(8, 15, 8, 10, (t) => (t < 0.6 ? '#4a4030' : '#5c5038'));
  const branch = (x0, y0, x1, y1) => {
    const n = Math.ceil(Math.hypot(x1 - x0, y1 - y0));
    for (let i = 0; i <= n; i++) {
      const [x, y] = [x0 + ((x1 - x0) * i) / n, y0 + ((y1 - y0) * i) / n];
      for (const [dx, dy] of [[0, 0], [1, 0], [-1, 0], [0, -1], [0, 1]]) if (r() < 0.85) c.set(x + dx, y + dy, r.pick(fuzz));
    }
  };
  branch(8, 11, 8, 4);
  branch(8, 9, 4, 6);
  branch(4, 6, 3, 2);
  branch(8, 8, 12, 5);
  branch(12, 5, 12.5, 1.5);
  branch(8, 5, 10, 2);
  c.speckle(r, 0.06, () => r.pick(['#8a7a4a', '#ffffff']));
  GROUND.cholla = c;
}

// Brittlebush: a dome of silvery grey-green leaves with yellow daisies held above it.
{
  const c = new Canvas(16, 16);
  const r = rng(0xb417);
  const leaves = ['#6e7d62', '#7b8a6e', '#8a9a7c', '#9aab8a', '#a8b898'];
  for (let k = 0; k < 70; k++) {
    const a = r() * Math.PI, d = Math.sqrt(r()) * 7;
    const [x, y] = [8 + Math.cos(a) * d * 1.05, 15 - Math.sin(a) * d * 0.95];
    leaf(c, x, y, r() * Math.PI * 2, r.range(1.6, 2.6), 1.2, leaves, r.range(0.1, 0.8));
  }
  for (let k = 0; k < 7; k++) {
    const x = r.range(2.5, 13.5);
    const top = r.range(1.5, 5);
    c.line(x, 8, x + r.sym(0.8), top + 1, '#7d8a5e');
    for (const [dx, dy] of [[0, 0], [1, 0], [0, 1], [1, 1]]) c.set(x + dx - 0.5, top + dy - 0.5, r.pick(['#f2c62a', '#e8b31c', '#f6d850']));
    c.set(x, top, '#a8711a');
  }
  GROUND.brittlebush = c;
}

// Ocotillo: a fan of long whips from one base, grey-green, set with small leaves after rain,
// and tipped with tongues of red-orange flowers.
{
  const c = new Canvas(16, 32);
  const r = rng(0x0c07);
  const stems = ['#4f5a40', '#5f6a4e', '#6f7b5c'];
  for (let k = 0; k < 9; k++) {
    const lean = (k - 4) / 4;
    const x1 = 8 + lean * 7 + r.sym(0.8), y1 = r.range(1, 6);
    const n = 30;
    let last = [8, 31];
    for (let i = 0; i <= n; i++) {
      const t = i / n;
      const x = 8 + (x1 - 8) * Math.pow(t, 0.8) + r.sym(0.15), y = 31 - (31 - y1) * t;
      c.set(x, y, r.pick(stems));
      if (t > 0.15 && t < 0.85 && r() < 0.35) c.set(x + (r() < 0.5 ? -1 : 1), y, r.pick(['#6f9a46', '#5f8a3a', '#7aa852']));
      last = [x, y];
    }
    for (let i = 0; i < 3; i++) c.set(last[0] + r.sym(0.6), last[1] + i - 1, r.pick(['#e0482a', '#f06a30', '#c83a22']));
  }
  GROUND.ocotillo_top = c.slice(0, 16);
  GROUND.ocotillo_bottom = c.slice(16, 32);
}

// --- woodland, meadow and wetland plants (our own in place of vanilla's) ---

const FERN = ['#2a5220', '#356428', '#427632', '#52883c', '#64994a', '#78aa58'];

/** A fern frond from (x0, y0) arching to (x1, y1): a rachis with alternate leaflets, longest in the middle. */
function frond(c, r, x0, y0, x1, y1, arch, len, tone) {
  const n = Math.ceil(Math.hypot(x1 - x0, y1 - y0) * 1.5);
  for (let i = 0; i <= n; i++) {
    const t = i / n;
    // Arches over: the middle rises above the straight line, the tip droops.
    const x = x0 + (x1 - x0) * t;
    const y = y0 + (y1 - y0) * t - arch * Math.sin(Math.PI * t);
    c.set(x, y, shade(FERN, tone - 0.15));
    if (i % 2 === 0 && t > 0.08) {
      const l = len * Math.sin(Math.PI * Math.min(1, t * 1.15)) * (0.6 + 0.4 * r());
      const side = (i / 2) % 2 ? 1 : -1;
      // Leaflets at right angles to the rachis, bending toward the tip.
      const [dx, dy] = [x1 - x0, y1 - y0 - arch * Math.PI * Math.cos(Math.PI * t)];
      const d = Math.hypot(dx, dy) || 1;
      const [px, py] = [(-dy / d) * side, (dx / d) * side];
      for (let k = 1; k <= Math.round(l); k++) c.set(x + px * k + (dx / d) * k * 0.35, y + py * k + (dy / d) * k * 0.35, shade(FERN, tone + 0.1 * r() + (k === 1 ? -0.05 : 0.08)));
    }
  }
}

// Lady fern: a shuttlecock of lacy fronds arching out from the crown.
{
  const c = new Canvas(16, 16);
  const r = rng(0xfe41);
  for (const [x1, y1, arch, tone] of [[1, 6, 2, 0.45], [15, 5, 2, 0.5], [4, 1.5, 1.5, 0.65], [12, 1, 1.5, 0.7], [8, 0.5, 0.5, 0.8]]) frond(c, r, 8, 15, x1, y1, arch, 2.2, tone);
  GROUND.lady_fern = c;
}

// Ostrich fern: tall, upright fronds in a vase, waist high, in three heights.
[[11, 14], [13, 17], [15, 20]].forEach(([lo, hi], v) => {
  const c = new Canvas(16, 32);
  const r = rng(0xfe50 + v);
  for (let k = 0; k < 6; k++) {
    const h = r.range(lo, hi);
    const lean = (k - 2.5) / 2.5;
    frond(c, r, 8 + lean * 0.8, 31, 8 + lean * 6.5 + r.sym(0.5), 31 - h, 1.2, 2.4, 0.4 + 0.1 * k + r.sym(0.05));
  }
  GROUND[`ostrich_fern_${v}`] = c;
});
{
  const c = new Canvas(16, 16);
  const r = rng(0xfe5f);
  for (let k = 0; k < 5; k++) {
    const lean = (k - 2) / 2;
    frond(c, r, 8 + lean * 0.6, 15, 8 + lean * 6, r.range(1, 3), 1, 1.8, 0.45 + 0.1 * k);
  }
  GROUND.ostrich_fern_icon = c;
}

/** A clump of field flowers: thin stems with a few leaves, each topped by `flower(c, r, x, y)`. */
function flowerClump(seed, n, height, flower, leafPal = ['#4c7a30', '#5a8a38', '#3f6a28']) {
  const c = new Canvas(16, 16);
  const r = rng(seed);
  // Basal leaves and some grass among them.
  grassBlades(c, r, { n: 6, h: [2, 5], lean: 0.6, colour: (b, t) => shade(leafPal, 0.2 + b * 0.5 + 0.3 * t) });
  for (let k = 0; k < n; k++) {
    const x0 = 2.5 + (k + r()) * (11 / n);
    const top = 15 - r.range(...height);
    const sway = r.sym(1.5);
    let [x, y] = [x0, 15];
    for (let yy = 15; yy >= top; yy--) {
      const t = (15 - yy) / (15 - top);
      x = x0 + sway * t * t;
      y = yy;
      c.set(x, y, t < 0.2 ? '#4a6a2c' : '#5e7c38');
      if (r() < 0.12 && t > 0.2 && t < 0.7) c.set(x + (r() < 0.5 ? -1 : 1), y, r.pick(leafPal));
    }
    flower(c, r, x, y);
  }
  return c;
}

// Field poppies: scarlet cups with black hearts, and nodding buds.
GROUND.poppies = flowerClump(0x9099, 5, [7, 12], (c, r, x, y) => {
  if (r() < 0.15) {
    c.set(x, y, '#5e7c38');
    c.set(x + 0.5, y + 1, '#6f8a42');
    return;
  }
  for (const [dx, dy] of [[-1, 0], [0, -1], [1, 0], [0, 0], [-1, -1], [1, -1], [0, 1]]) c.set(x + dx, y + dy, r.pick(['#d42a1e', '#e8402a', '#c42218', '#ec5236']));
  c.set(x, y, '#1a1410');
});

// Oxeye daisies: white rays round a yellow disc.
GROUND.daisies = flowerClump(0xda15, 4, [6, 11], (c, r, x, y) => {
  for (const [dx, dy] of [[-1, 0], [1, 0], [0, -1], [0, 1], [-1, -1], [1, 1], [1, -1], [-1, 1]]) c.set(x + dx, y + dy, r.pick(['#f2f2ea', '#ffffff', '#e4e2d6']));
  c.set(x, y, r.pick(['#e8b820', '#f0c830']));
});

// Cornflowers: ragged bright blue heads.
GROUND.cornflowers = flowerClump(0xc0f1, 4, [6, 11], (c, r, x, y) => {
  for (const [dx, dy] of [[-1, 0], [1, 0], [0, -1], [-1, -1], [1, -1], [0, 0], [0, 1]]) if (r() < 0.9) c.set(x + dx, y + dy, r.pick(['#3a5fc8', '#4f74e0', '#2c4aa8', '#5a82ea']));
  c.set(x, y, '#4a2e8a');
});

// Buttercups: small glossy yellow cups on branching stems.
GROUND.buttercups = flowerClump(0xb077, 6, [4, 9], (c, r, x, y) => {
  for (const [dx, dy] of [[0, 0], [1, 0], [0, -1], [1, -1]]) c.set(x + dx - 0.5, y + dy, r.pick(['#f4d020', '#ffe040', '#e8c018']));
});

// Wood anemone: low lobed leaves and white stars, the spring floor of a beech wood.
{
  const c = new Canvas(16, 16);
  const r = rng(0xa4e0);
  const leaves = ['#2e5a24', '#3a6a2c', '#467a34', '#548a3e'];
  for (let k = 0; k < 9; k++) {
    const x0 = r.range(1.5, 14.5);
    const h = r.range(3, 7);
    c.line(x0, 15, x0 + r.sym(1), 15 - h, '#5a7a3a');
    for (let j = 0; j < 4; j++) leaf(c, x0 + r.sym(2), 15 - h + r.range(0, 2), r() * Math.PI * 2, r.range(1.6, 2.4), 1.4, leaves, r.range(0.2, 0.8));
  }
  for (let k = 0; k < 5; k++) {
    const [x, y] = [r.range(2, 14), r.range(6, 10)];
    for (const [dx, dy] of [[-1, 0], [1, 0], [0, -1], [0, 1]]) c.set(x + dx, y + dy, r.pick(['#f6f6f0', '#ffffff', '#ece8f4']));
    c.set(x, y, '#e6c84a');
  }
  GROUND.wood_anemone = c;
}

// Soft rush: a dense tuft of dark green round stems, brown flower clusters out to one side.
{
  const c = new Canvas(16, 16);
  const r = rng(0x5045);
  for (let k = 0; k < 22; k++) {
    const x0 = r.range(3, 13);
    const h = r.range(9, 15);
    const lean = (x0 - 8) / 8 * 0.35 + r.sym(0.1);
    for (let i = 0; i <= h; i++) c.set(x0 + lean * i, 15 - i, r.pick(['#2f4a22', '#3a5a2a', '#456a30', '#4e7434']));
    if (r() < 0.35) {
      const [x, y] = [x0 + lean * h * 0.65, 15 - h * 0.65];
      c.set(x + 1, y, '#7a5a32');
      c.set(x + 1, y + 1, '#8a6a3a');
      c.set(x + 2, y, '#6a4a28');
    }
  }
  GROUND.rushes = c;
}

// Bulrush (cattail): long ribbon leaves, a stiff stem and the brown velvet head with its spike.
{
  const c = new Canvas(16, 32);
  const r = rng(0xca77);
  const leafPal = ['#4f6f30', '#5f8038', '#6f9044', '#7a9a4c'];
  for (let k = 0; k < 9; k++) {
    const x0 = r.range(4, 12);
    const h = r.range(14, 27);
    const lean = r.sym(0.25) + (x0 - 8) / 8 * 0.2;
    const bend = r() < 0.5 ? r.range(2, 5) : 0;
    for (let i = 0; i <= h; i++) {
      const t = i / h;
      const x = x0 + lean * i + (t > 0.7 ? Math.sign(lean || 1) * bend * (t - 0.7) / 0.3 : 0);
      c.set(x, 31 - i, shade(leafPal, 0.2 + 0.6 * t + r.sym(0.1)));
      if (i < h * 0.8) c.set(x + 1, 31 - i, shade(leafPal, 0.1 + 0.5 * t));
    }
  }
  for (const x0 of [6.5, 10]) {
    const top = r.range(2, 5);
    for (let y = 31; y > top + 7; y--) c.set(x0, y, '#6a7a3a');
    for (let y = top + 1; y <= top + 7; y++) {
      c.set(x0, y, r.pick(['#5a3a22', '#6e4a2c', '#4a2e1a']));
      c.set(x0 + 1, y, r.pick(['#4a2e1a', '#5a3a22', '#3e2616']));
    }
    for (let y = top - 2; y <= top; y++) c.set(x0, y, '#8a8a5a');
  }
  GROUND.cattails_top = c.slice(0, 16);
  GROUND.cattails_bottom = c.slice(16, 32);
}

// Foxglove: a rosette of soft leaves, and a tall spike of pink-purple bells hanging to one side,
// buds still green at the tip. Three heights, the whole plant from the ground.
[[13, 16], [15, 19], [17, 22]].forEach(([lo, hi], v) => {
  const c = new Canvas(16, 32);
  const r = rng(0xf09 + v);
  const leaves = ['#3e6a2e', '#4a7a36', '#568a40', '#64984a'];
  for (let k = 0; k < 12; k++) leaf(c, r.range(3, 13), r.range(26, 31), r.range(-2.8, -0.3), r.range(3, 4.5), 1.8, leaves, r.range(0.2, 0.8));
  for (const [x0, h] of [[7.5, r.range(lo, hi)], [10, r.range(lo - 3, hi - 3)]]) {
    const top = 31 - h;
    for (let y = 29; y >= top; y--) c.set(x0, y, '#5a7a38');
    for (let y = top + 3; y < top + h * 0.6; y += 1.4) {
      c.set(x0 + 1, y, r.pick(['#b04a9a', '#c86ab0', '#9a3a88']));
      c.set(x0 + 2, y + 0.5, r.pick(['#b04a9a', '#c86ab0']));
      if (r() < 0.5) c.set(x0 + 1, y + 1, '#e8b0d8');
    }
    for (let y = top; y < top + 3; y++) c.set(x0 + (y % 2), y, '#6e8a40');
  }
  GROUND[`foxglove_${v}`] = c;
});
{
  const c = new Canvas(16, 16);
  const r = rng(0xf0f);
  c.line(8, 15, 8, 1, '#5a7a38');
  for (let y = 3; y < 12; y += 1.5) {
    c.set(9, y, r.pick(['#b04a9a', '#c86ab0', '#9a3a88']));
    c.set(10, y + 0.5, '#c86ab0');
  }
  for (let k = 0; k < 5; k++) leaf(c, r.range(4, 12), r.range(12, 15), r.range(-2.8, -0.3), 3, 1.6, ['#3e6a2e', '#4a7a36', '#568a40'], 0.5);
  GROUND.foxglove_icon = c;
}

// Sphagnum: a bog-moss carpet seen from above, green and russet and ochre in patches.
{
  const c = new Canvas(16, 16);
  const r = rng(0x5fa6);
  const pal = ['#6a7a32', '#7a8a3a', '#8a9a40', '#9aa848', '#a07a3a', '#b05a46', '#c0a050', '#8a4a3a'];
  for (let y = 0; y < 16; y++) {
    for (let x = 0; x < 16; x++) {
      const patch = Math.sin(x * 0.7 + y * 0.3) + Math.cos(y * 0.9 - x * 0.4);
      const base = patch > 0.8 ? 4 + Math.floor(r() * 4) : Math.floor(r() * 4);
      c.set(x, y, pal[base]);
    }
  }
  c.speckle(r, 0.12, () => r.pick(['#c8d070', '#5a6a2a']));
  GROUND.sphagnum = c;
}

// Wall moss: cushions of moss on the side of a trunk or a rock, bark or stone showing between
// them, thinning toward the top (WallMoss, terraintool:wall_moss).
{
  const c = new Canvas(16, 16);
  const r = rng(0x3a55);
  const pal = ['#24401a', '#2e4c1e', '#395823', '#446628', '#51752e', '#5f8436'];
  const blobs = Array.from({ length: 10 }, () => [r.range(-1, 17), r.range(2, 18), r.range(2.4, 4.6)]);
  for (let y = 0; y < 16; y++) {
    for (let x = 0; x < 16; x++) {
      let best = 0;
      for (const [bx, by, br] of blobs) best = Math.max(best, 1 - Math.hypot(x + 0.5 - bx, y + 0.5 - by) / br);
      if (best <= 0.05 + 0.25 * r() + (y < 4 ? 0.15 : 0)) continue;
      c.set(x, y, shade(pal, clamp(best * 1.3 + r.sym(0.25), 0, 1)));
    }
  }
  c.speckle(r, 0.08, () => r.pick(['#8aae52', '#2a3f18']));
  GROUND.wall_moss = c;
}

// Moss: cushions seen from above, the ground showing between them (MossBlock, terraintool:moss).
{
  const c = new Canvas(16, 16);
  const r = rng(0x30551);
  const pal = ['#2a4a1c', '#335822', '#3e6628', '#4a742e', '#578236', '#669040'];
  const blobs = Array.from({ length: 9 }, () => [r.range(0, 16), r.range(0, 16), r.range(2.4, 4.4)]);
  for (let y = 0; y < 16; y++) {
    for (let x = 0; x < 16; x++) {
      let best = 0;
      // Wrapped, so neighbouring blocks' cushions join up.
      for (const [bx, by, br] of blobs) {
        for (const [ox, oy] of [[0, 0], [16, 0], [-16, 0], [0, 16], [0, -16]]) best = Math.max(best, 1 - Math.hypot(x + 0.5 - bx - ox, y + 0.5 - by - oy) / br);
      }
      if (best <= 0.08 + 0.2 * r()) continue;
      c.set(x, y, shade(pal, clamp(best * 1.2 + r.sym(0.25), 0, 1)));
    }
  }
  c.speckle(r, 0.07, () => r.pick(['#7aa04c', '#24401a']));
  GROUND.moss = c;
}

// Leaf litter: last autumn's leaves lying flat, browns, ochres and the odd rust or pale one,
// ground showing between them. Each 8 px quarter is one segment of the block.
{
  const c = new Canvas(16, 16);
  const r = rng(0x1ea7);
  const pals = [
    ['#3f2914', '#523419', '#66421f', '#7a5026', '#8e602e'],
    ['#5a3a1a', '#704a22', '#86592a', '#9c6a32', '#b07c3c'],
    ['#6a3418', '#7e3f1e', '#924c24', '#a65a2c', '#b86a34'],
    ['#6e5a2a', '#857033', '#9a843c', '#ae9746', '#c0a852'],
  ];
  for (let q = 0; q < 4; q++) {
    const [ox, oy] = [(q % 2) * 8, Math.floor(q / 2) * 8];
    for (let k = 0; k < 11; k++) {
      const u = r();
      const pal = pals[u < 0.55 ? 0 : u < 0.85 ? 1 : u < 0.95 ? 2 : 3];
      leaf(c, ox + r.range(0.5, 7.5), oy + r.range(0.5, 7.5), r() * Math.PI * 2, r.range(1.8, 3.2), r.range(1.1, 1.7), pal, r.range(0.3, 0.9));
    }
  }
  GROUND.leaf_litter = c;
}

// Bush: a low leafy shrub, broad leaves on a few short twigs (terraintool:bush).
{
  const c = new Canvas(16, 16);
  const r = rng(0xb05e);
  const leafPal = ['#24401c', '#2e4f22', '#3a5f29', '#476f30', '#56803a', '#689244'];
  for (let k = 0; k < 7; k++) {
    const x0 = 8 + r.sym(4.5);
    const h = Math.round(r.range(5, 11));
    const lean = r.sym(0.6);
    for (let i = 0; i <= h; i++) {
      const [x, y] = [x0 + lean * i * 0.45, 15 - i];
      c.set(x, y, '#4e4026');
      if (i > 1 && r() < 0.9) leaf(c, x + r.sym(0.8), y, r() < 0.5 ? Math.PI * 1.1 + r.sym(0.4) : -0.1 + r.sym(0.4), r.range(2.2, 3.4), r.range(1.4, 2), leafPal, 0.3 + r.sym(0.3));
    }
  }
  GROUND.bush = c;
}

// --- Wild food plants: each drops a vanilla food (its seeds or roots) to start a farm with. ---

// Wild carrot (Queen Anne's lace): feathery leaves low down, flat white umbels on thin stems,
// some with the dark floret at the middle.
GROUND.wild_carrot = flowerClump(0xca77, 4, [8, 13], (c, r, x, y) => {
  for (let dx = -2; dx <= 2; dx++) c.set(x + dx, y, r.pick(['#f4f2e8', '#ffffff', '#e8e6da']));
  for (let dx = -1; dx <= 1; dx++) c.set(x + dx, y - 1, r.pick(['#f4f2e8', '#ffffff', '#ecead8']));
  for (const dx of [-2, 2]) c.set(x + dx, y + 1, '#c8c8b0');
  if (r() < 0.5) c.set(x, y, '#5a2a48');
}, ['#4e7a34', '#5c8a3c', '#6a9844']);

// Wild potato: a low leafy plant, star flowers white to lilac round yellow eyes.
{
  const c = new Canvas(16, 16);
  const r = rng(0x9074);
  const leafPal = ['#2c4c22', '#365a28', '#42692f', '#4f7a37', '#5e8b41'];
  for (let k = 0; k < 7; k++) {
    const x0 = 8 + r.sym(5);
    const h = Math.round(r.range(4, 9));
    const lean = r.sym(0.6);
    for (let i = 0; i <= h; i++) {
      const [x, y] = [x0 + lean * i * 0.5, 15 - i];
      c.set(x, y, '#4a6a30');
      if (i > 0 && r() < 0.85) leaf(c, x, y, r() < 0.5 ? Math.PI * 1.1 + r.sym(0.3) : -0.1 + r.sym(0.3), r.range(1.8, 2.8), r.range(1.1, 1.6), leafPal, 0.3 + r.sym(0.25));
    }
  }
  const flowers = ['#f4f0f8', '#e6dcf0', '#cdbbe6', '#b8a2dc'];
  for (let k = 0; k < 5; k++) {
    const [x, y] = [Math.round(3 + r() * 10), Math.round(5 + r() * 4)];
    const col = r.pick(flowers);
    for (const [dx, dy] of [[-1, 0], [1, 0], [0, -1], [0, 1]]) c.set(x + dx, y + dy, col);
    c.set(x, y, '#f0c828');
  }
  GROUND.wild_potato = c;
}

// Sea beet (wild beetroot): a rosette of glossy dark leaves on red-tinged stalks, and green
// seed spikes standing out of it.
{
  const c = new Canvas(16, 16);
  const r = rng(0x5eab);
  const leafPal = ['#1e3a1c', '#264a22', '#2f5a29', '#3a6a31', '#4c7e3c'];
  for (let k = 0; k < 8; k++) {
    const ang = Math.PI + (k / 7) * Math.PI + r.sym(0.15);
    const len = r.range(4, 7);
    const [x0, y0] = [8 + r.sym(1), 15];
    const [x1, y1] = [x0 + Math.cos(ang) * len * 0.8, y0 + Math.sin(ang) * len];
    c.line(x0, y0, x1, y1, (t) => (t < 0.6 ? '#8a2e2a' : '#5a3a22'));
    leaf(c, x1, y1, ang, r.range(2.6, 3.6), r.range(1.6, 2.2), leafPal, 0.4 + r.sym(0.3));
  }
  for (const x0 of [6 + r.sym(1), 10 + r.sym(1)]) {
    const top = Math.round(r.range(1, 4));
    for (let y = 14; y >= top; y--) {
      c.set(x0, y, '#6a8a3a');
      if (y < 11 && r() < 0.6) c.set(x0 + (r() < 0.5 ? -1 : 1), y, r.pick(['#7a9a46', '#8aa852', '#a0b060']));
    }
  }
  GROUND.sea_beet = c;
}

// Wild wheat (emmer): blue-green to straw blades, bearded golden ears on the tallest.
{
  const c = new Canvas(16, 16);
  const r = rng(0xe33e);
  const blades = ['#5f7a3a', '#6e8840', '#7f9446', '#9aa452', '#b4ac5a'];
  const tips = grassBlades(c, r, { n: 9, h: [8, 14], lean: 0.35, colour: (b, t) => shade(blades, b * 0.8 + 0.25 * t) });
  const ear = ['#c8a048', '#d8b45a', '#e4c46a', '#b8903c'];
  for (const [x, y] of tips.slice(0, 5)) {
    for (let i = 0; i < 4; i++) c.set(x + (i % 2 ? 0.4 : -0.4), y + i, r.pick(ear));
    c.set(x, y - 1, '#e8d898');
    c.set(x + (r() < 0.5 ? -1 : 1), y - 2, '#f0e4b0');
  }
  GROUND.wild_wheat = c;
}

// Wild sugarcane: green-gold stalks with dark joints, long leaves arching out from the upper
// joints; two blocks tall, at the water's edge.
{
  const c = new Canvas(16, 32);
  const r = rng(0x5a6c);
  const stalk = ['#7c9a3e', '#8aa848', '#9ab456', '#a8b862'];
  const leaves = ['#3e7a2c', '#4a8a34', '#58983c', '#6aa646'];
  for (const x0 of [2.5, 7, 11.5]) {
    const x = Math.round(x0 + r.sym(0.6));
    const top = Math.round(r.range(2, 7));
    const joint = Math.floor(r() * 5);
    for (let y = 31; y >= top; y--) {
      const t = (31 - y) / (31 - top);
      const node = (31 - y + joint) % 5 === 0;
      // Two pixels thick, lit from the left.
      c.set(x, y, node ? '#5a6a2a' : r.pick(stalk.slice(2)));
      c.set(x + 1, y, node ? '#4e5c24' : r.pick(stalk.slice(0, 2)));
      if (node && t > 0.2) {
        // Outward from the clump (the middle stalk either way), rising and then drooping.
        const dir = x < 6 ? -1 : x > 10 ? 1 : r() < 0.5 ? -1 : 1;
        const len = r.range(5, 8);
        const sx = dir < 0 ? x : x + 1;
        for (let i = 1; i <= len; i++) c.set(sx + dir * i * 0.8, y - i * 1.1 + (i * i) / (len * 0.75), shade(leaves, 0.3 + 0.6 * (i / len)));
      }
    }
  }
  GROUND.wild_sugarcane_top = c.slice(0, 16);
  GROUND.wild_sugarcane_bottom = c.slice(16, 32);
}

// Pumpkin and melon vines: broad leaves low over the ground and curling tendrils (the fruit
// is a small block of the vanilla fruit's own texture in the model).
function vine(seed, pal) {
  const c = new Canvas(16, 16);
  const r = rng(seed);
  for (let k = 0; k < 6; k++) {
    const [x, y] = [2 + r() * 12, 9 + r() * 5];
    c.line(x, 15, x + r.sym(1), y, '#4a6a2c');
    leaf(c, x, y, -Math.PI / 2 + r.sym(0.7), r.range(2.8, 3.8), r.range(2.2, 3.0), pal, 0.35 + r.sym(0.25));
  }
  for (let k = 0; k < 3; k++) {
    let [x, y] = [r() * 16, 12 + r() * 3];
    for (let i = 0; i < 4; i++) {
      c.set(x, y, '#6a8a3a');
      x += r.sym(1);
      y -= 0.7;
    }
  }
  return c;
}
GROUND.pumpkin_vine = vine(0x9a4b, ['#26461c', '#2f5422', '#3a6429', '#477432', '#55843c']);
GROUND.melon_vine = vine(0x3e1a, ['#2a4a1e', '#345a24', '#40692c', '#4d7a35', '#5c8a40']);

// Reindeer lichen: low, pale grey-green cushions of branching stalks, the floor of dry boreal
// forest and tundra.
{
  const c = new Canvas(16, 16);
  const r = rng(0x11c7);
  const pal = ['#9aa088', '#aab09a', '#b8bea6', '#c6cbb4', '#d4d8c2', '#e0e2d0'];
  for (let k = 0; k < 5; k++) {
    const cx = 1.5 + k * 3.2 + r.sym(0.8);
    const h = r.range(3.5, 6.5);
    // A cushion: many short stalks forking toward the top, lighter at the tips.
    for (let s = 0; s < 9; s++) {
      let [x, y] = [cx + r.sym(1.6), 15];
      const top = 15 - h * r.range(0.7, 1);
      while (y > top) {
        c.set(x, y, shade(pal, 0.15 + 0.7 * (15 - y) / h + r.sym(0.1)));
        if (r() < 0.35) c.set(x + (r() < 0.5 ? -1 : 1), y, shade(pal, 0.3 + 0.6 * (15 - y) / h));
        x += r.sym(0.6);
        y -= 1;
      }
      c.set(x, y, shade(pal, 0.95));
    }
  }
  GROUND.reindeer_lichen = c;
}

// Lingonberry (cowberry): a low evergreen dwarf shrub, small glossy dark leaves, clusters of
// bright red berries.
{
  const c = new Canvas(16, 16);
  const r = rng(0x1690);
  const leafPal = ['#1c3618', '#24441e', '#2d5225', '#38612d', '#476f36'];
  for (let k = 0; k < 9; k++) {
    const x0 = 8 + r.sym(6);
    const h = Math.round(r.range(3, 7));
    const lean = r.sym(0.5);
    for (let i = 0; i <= h; i++) {
      const [x, y] = [x0 + lean * i * 0.5, 15 - i];
      c.set(x, y, '#4a3a22');
      if (i > 0 && r() < 0.85) leaf(c, x, y, r() < 0.5 ? Math.PI * 1.1 + r.sym(0.3) : -0.1 + r.sym(0.3), r.range(1.6, 2.4), 1.3, leafPal, 0.35 + r.sym(0.3));
    }
  }
  const berry = rng(0x1691);
  for (let k = 0; k < 6; k++) {
    const [x, y] = [Math.round(2 + berry() * 12), Math.round(9 + berry() * 5)];
    for (const [dx, dy] of [[0, 0], [1, 0], [0, 1]]) if (berry() < 0.85) c.set(x + dx, y + dy, berry() < 0.5 ? '#c41e1e' : '#e0302a');
  }
  GROUND.lingonberry = c;
}

// Seedling: a conifer a hand high, tiers of needles narrowing up a thin stem (SeedlingBlock).
{
  const c = new Canvas(16, 16);
  const r = rng(0x5eed1);
  const pal = ['#16261a', '#1f3421', '#2a4429', '#365532', '#45683a', '#5b7f44'];
  c.line(8, 15, 8, 6, '#5a4232');
  for (let k = 0; k < 4; k++) {
    const y = 14 - k * 2.2, w = 3.8 - k * 0.8;
    for (let i = 0; i < 10; i++) {
      const x = 8 + r.sym(w);
      c.line(8, y, x, y + 0.8 + r.sym(0.4), (t) => shade(pal, 0.3 + 0.6 * t + r.sym(0.1)));
    }
  }
  c.set(8, 5, pal[5]);
  c.set(8, 6, pal[4]);
  GROUND.seedling = c;
}

// --- saplings (one per species of trees/species.json, in its foliage's colours) ---
{
  const SPECIES = JSON.parse(readFileSync(join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'trees', 'species.json'), 'utf8'));
  const PAL = {
    maple: ['#22381a', '#2f4b20', '#3e6128', '#517a31', '#67923d', '#82aa4c'],
    oak: ['#1d3016', '#28401c', '#355424', '#45692b', '#587f34', '#6f9641'],
    birch: ['#2e4a1c', '#3f6124', '#52782d', '#679037', '#7ea544', '#98ba55'],
    beech: ['#26401a', '#335521', '#436d2a', '#578735', '#6ea041', '#89b852'],
    aspen: ['#4a4a1e', '#6a6424', '#8c8030', '#ab9a3a', '#c6b048', '#dcc65c'],
    hawthorn: ['#1a2c14', '#24391a', '#2f4920', '#3c5c27', '#4c7030', '#5f853a'],
    dark_oak: ['#16260f', '#1f3315', '#2a431c', '#365524', '#43682c', '#557d37'],
    acacia: ['#2c3618', '#3a4720', '#4b5a29', '#5e6f33', '#73853e', '#8a9b4c'],
    juniper: ['#16271f', '#1e3427', '#284430', '#33553a', '#406746', '#4f7a53'],
    willow: ['#3b4a1e', '#4e6026', '#627730', '#788f3b', '#8ea648', '#a5ba5a'],
    spruce: ['#16261a', '#1f3421', '#2a4429', '#365532', '#45683a', '#5b7f44'],
    fir: ['#112016', '#182c1d', '#203a25', '#2a4a2e', '#355c38', '#466f45'],
    pine: ['#172619', '#203424', '#2b4430', '#38563b', '#476947', '#5a7d56'],
    palm: ['#1f3a14', '#2c5019', '#3a6620', '#4a7d28', '#5d9432', '#74a940'],
    fan_palm: ['#1e3818', '#2a4c1e', '#376226', '#46792f', '#578f39', '#6aa345'],
    larch: ['#3a4a18', '#4c6020', '#5f7628', '#748c31', '#8aa23c', '#a2b84a'],
    cherry: ['#6e3c52', '#8e4f6a', '#b06a86', '#cc86a2', '#e2a6bc', '#f2c4d4'],
    red_poplar: ['#4a1a14', '#6a2418', '#8c3020', '#a83c28', '#c24c32', '#d8643e'],
    orange_poplar: ['#5a3010', '#7a4416', '#9c5a1e', '#b8702a', '#d08a36', '#e2a448'],
    yellow_poplar: ['#5a4c14', '#7a681c', '#9c8626', '#b8a030', '#d0b83c', '#e2cc52'],
    pale_oak: ['#5a5e56', '#6e7268', '#82867c', '#969a90', '#aaaea4', '#bec2b8'],
    jungle: ['#1c3a12', '#265018', '#32681e', '#3e8026', '#4c962e', '#5eac3a'],
    mangrove: ['#1e3614', '#284a1a', '#345e20', '#407428', '#4e8a30', '#60a03c'],
  };
  const stemCol = (wood) => ({ birch: '#c9c4b4', acacia: '#6a5a48', spruce: '#5a4232', dark_oak: '#3e3026', pale_oak: '#8a8478', cherry: '#4a2a2e', mangrove: '#5a3a2e' }[wood] ?? '#5e4a36');
  for (const sp of SPECIES) {
    const c = new Canvas(16, 16);
    const r = rng(sp.id.split('').reduce((h, ch) => (h * 31 + ch.charCodeAt(0)) >>> 0, 7));
    const pal = PAL[sp.leaf] ?? PAL.oak;
    if (sp.form === 'cactus') {
      // A saguaro seedling: a small ribbed barrel with a tuft of spines.
      for (let y = 7; y <= 15; y++) {
        for (let x = 6; x <= 9; x++) c.set(x, y, shade(SAGUARO, (x % 2 ? 0.7 : 0.3) - (y < 8 && (x === 6 || x === 9) ? 1 : 0)));
      }
      for (const [x, y] of [[6.5, 6], [8.5, 6], [7.5, 5.5], [5.5, 9], [10, 11], [5.5, 13]]) c.set(x, y, '#d6cfae');
    } else if (sp.form === 'conifer') {
      // A little conifer: a stem and tiers of needles, narrowing upward.
      c.line(8, 15, 8, 2, stemCol(sp.wood));
      for (let k = 0; k < 5; k++) {
        const y = 13 - k * 2.4, w = 5 - k * 0.9;
        for (let i = 0; i < 14; i++) {
          const x = 8 + r.sym(w);
          c.line(8, y, x, y + 1 + r.sym(0.6), (t) => shade(pal, 0.25 + 0.6 * t + r.sym(0.1)));
        }
      }
      c.set(8, 1, pal[4]);
    } else {
      // A broadleaf sapling: a slim stem, a couple of side shoots, a few leaves of its kind.
      const lean = r.sym(0.8);
      c.line(8, 15, 8 + lean, 3, stemCol(sp.wood));
      const tips = [[8 + lean, 3]];
      for (const y of [10, 7]) {
        const side = y === 10 ? -1 : 1;
        const [x1, y1] = [8 + lean * (1 - y / 15) + side * r.range(2.5, 4), y - r.range(2, 3)];
        c.line(8 + lean * (1 - y / 15), y, x1, y1, stemCol(sp.wood));
        tips.push([x1, y1]);
      }
      const droop = sp.leaf === 'willow' ? 0.7 : 0.15;
      for (const [x, y] of tips) {
        for (let j = 0; j < 4; j++) {
          const a = droopAngle(r() * Math.PI * 2, droop);
          leaf(c, x + r.sym(1), y + r.sym(1), a, r.range(2.2, 3.4), r.range(1.4, 2), pal, r.range(0.35, 0.95));
        }
      }
    }
    GROUND[`${sp.id}_sapling`] = c;
  }
}

const ALL = { ...FOLIAGE, ...GROUND };
// (Not those art/ has drawn by hand, nor their settings: tools/written.mjs.)
const written = new Written('gen-textures');
const BLOCK = 'assets/terraintool/textures/block';
let drawn = 0;
for (const [name, c] of Object.entries(ALL)) {
  if (written.write(`${BLOCK}/${name}.png`, png(c.w, c.h, c.px))) {
    drawn++;
    // Leaf textures fade to nothing at their edges; keep their mipmaps from greying out.
    if (name in FOLIAGE) {
      written.write(`${BLOCK}/${name}.png.mcmeta`, JSON.stringify({ texture: { mipmap_strategy: 'dark_cutout' } }, null, 2) + '\n');
    }
  }
}
written.finish();
console.log(`wrote ${drawn} textures to ${OUT} (${Object.keys(ALL).length - drawn} are art/'s)`);

// --- previews ---
const previewDir = process.argv[2];
if (previewDir) {
  mkdirSync(previewDir, { recursive: true });
  /** Draws canvas `c` at (ox, oy) scaled `s`, tinted by `tint` (multiplied), onto `out`. */
  const stamp = (out, W, H, c, ox, oy, s, tint = [1, 1, 1], flip = false) => {
    for (let y = 0; y < c.h * s; y++) {
      for (let x = 0; x < c.w * s; x++) {
        const sx = flip ? c.w - 1 - Math.floor(x / s) : Math.floor(x / s);
        const i = (Math.floor(y / s) * c.w + sx) * 4;
        if (!c.px[i + 3]) continue;
        const [X, Y] = [ox + x, oy + y];
        if (X < 0 || Y < 0 || X >= W || Y >= H) continue;
        out.set([0, 1, 2].map((k) => clamp(Math.round(c.px[i + k] * tint[k]), 0, 255)).concat(255), (Y * W + X) * 4);
      }
    }
  };
  const sheet = (names, s, bg, tintFor, file) => {
    const cols = Math.min(names.length, 7);
    const cw = Math.max(...names.map((n) => ALL[n].w)) * s + 12;
    const ch = Math.max(...names.map((n) => ALL[n].h)) * s + 12;
    const [W, H] = [cols * cw + 12, Math.ceil(names.length / cols) * ch + 12];
    const out = Buffer.alloc(W * H * 4);
    for (let i = 0; i < W * H; i++) out.set(hex(bg).concat(255), i * 4);
    names.forEach((n, k) => stamp(out, W, H, ALL[n], 12 + (k % cols) * cw, 12 + Math.floor(k / cols) * ch, s, tintFor(n)));
    writeFileSync(join(previewDir, file), png(W, H, out));
  };
  const GRASS = [0x91 / 255, 0xbd / 255, 0x59 / 255];
  const tinted = new Set(['meadow_grass', 'tall_meadow_grass_0', 'tall_meadow_grass_1', 'tall_meadow_grass_2', 'tall_meadow_grass_icon']);
  sheet(Object.keys(FOLIAGE), 6, '#9cc0e0', () => [1, 1, 1], 'foliage.png');
  sheet(Object.keys(GROUND), 12, '#6b5a43', (n) => (tinted.has(n) ? GRASS : [1, 1, 1]), 'ground.png');
  // Crowns: each foliage texture stamped many times in a disc, back ones darker, at 3 px a texel.
  const names = Object.keys(FOLIAGE);
  const D = 300;
  const cols = 4;
  const [W, H] = [cols * D, Math.ceil(names.length / cols) * D];
  const out = Buffer.alloc(W * H * 4);
  for (let i = 0; i < W * H; i++) out.set(hex('#9cc0e0').concat(255), i * 4);
  names.forEach((n, k) => {
    const r = rng(0xc404 + k);
    const [ox, oy] = [(k % cols) * D, Math.floor(k / cols) * D];
    for (let i = 0; i < 70; i++) {
      const a = r() * Math.PI * 2, d = Math.sqrt(r()) * D * 0.3;
      const depth = i / 70;
      const t = 0.55 + 0.45 * depth;
      stamp(out, W, H, ALL[n], Math.round(ox + D / 2 + Math.cos(a) * d - 48), Math.round(oy + D / 2 + Math.sin(a) * d - 48), 3, [t, t, t], r() < 0.5);
    }
  });
  writeFileSync(join(previewDir, 'crowns.png'), png(W, H, out));
  console.log(`previews in ${previewDir}`);
}
