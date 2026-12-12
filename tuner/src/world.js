// The world view: the world's continents on a big map, as the game will lay them out (the
// layout is terrain-core's `World`, through the backend), each drawn from a thumbnail built
// on a coarse grid (about a tenth of a second, whatever its size). Only continents in view
// are built, nearest the middle first, a few at a time, and kept once built.
import { invoke } from '@tauri-apps/api/core';
import { slider } from './panel.js';

const THUMB = 128; // thumbnail pixels across
const IN_FLIGHT = 3; // thumbnails being built at once
const KEEP = 600; // thumbnails kept
const LIMIT = 400; // continents laid out at once at most
const DEEP = 'rgb(44, 54, 128)'; // deep sea, as the thumbnails draw it
// World rules that only move continents: a cell's continent (its recipe, seed and partners) and
// so its thumbnail are the same whatever they are (terrain_core::World rolls a cell from the
// world's seed and the cell alone).
const MOVES_ONLY = ['ocean_km', 'coast_spacing'];

const el = (tag, attrs = {}, text = '') => {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === 'class') e.className = v;
    else e.setAttribute(k, v);
  }
  if (text) e.textContent = text;
  return e;
};

/** A short, stable hash of a string (FNV-1a), for keys. */
function hashOf(s) {
  let h = 0x811c9dc5;
  for (let i = 0; i < s.length; i++) {
    h ^= s.charCodeAt(i);
    h = Math.imul(h, 0x01000193) >>> 0;
  }
  return h.toString(36);
}

const km = (blocks) => (blocks < 950 ? `${Math.round(blocks / 10) * 10} m` : `${(blocks / 1000).toFixed(blocks < 10000 ? 1 : 0)} km`);

export class WorldView {
  /** `hooks`: name(recipe index) → string, onSelect(continent or null), onOpen(continent),
   * onHover(continent or null), onStatus(). */
  constructor(canvas, hooks) {
    this.canvas = canvas;
    this.g = canvas.getContext('2d');
    this.hooks = hooks;
    this.view = { x: 0, z: 0, bpp: 64 };
    this.pitch = 16000;
    this.placed = [];
    this.key = ''; // what shapes the world's continents (setWorld): thumbnails are kept under it
    this.thumbs = new Map(); // key|i,j → { bitmap, landKm2, peakY }
    this.queue = [];
    this.flying = new Set();
    this.failed = new Set();
    this.selected = null;
    this.hover = null;
    this.active = false;
    this.layoutTimer = 0;
    this.layoutTicket = 0;
    this.drag = null;
    this.bindInput();
    new ResizeObserver(() => this.resize()).observe(canvas);
  }

  // --- the world ---

  /** Sets the world (seed, rules, recipes [{ name, recipe, weight }]). Thumbnails are kept while
   * nothing that shapes a continent changes: the seed, the recipes and their rates, and every
   * rule but those that only move continents (`MOVES_ONLY`). A rule added later redraws them
   * until it is listed there.
   * Returns what the backend says of it: the grid's pitch and what travelling in it takes. */
  async setWorld({ seed, rules, pool }) {
    const shaping = Object.entries(rules).filter(([id]) => !MOVES_ONLY.includes(id)).sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0));
    const key = hashOf(JSON.stringify([seed, shaping, pool.map((p) => [p.name, p.recipe, p.weight ?? 1])]));
    if (key !== this.key) {
      await invoke('world_cancel');
      this.queue = [];
      this.failed.clear();
    }
    this.key = key;
    this.pool = pool;
    const r = await invoke('world_set', { seed, rules, recipes: pool.map((p) => p.recipe), weights: pool.map((p) => p.weight ?? 1) });
    // The layout moved: until it's in, nothing (rather than the old places).
    this.placed = [];
    this.pitch = r.pitch;
    this.selected = null;
    this.hooks.onSelect(null);
    this.relayout(true);
    return r;
  }

  // --- the view ---

  resize() {
    const dpr = window.devicePixelRatio || 1;
    const w = Math.max(1, Math.round(this.canvas.clientWidth * dpr)), h = Math.max(1, Math.round(this.canvas.clientHeight * dpr));
    if (this.canvas.width !== w || this.canvas.height !== h) {
      this.canvas.width = w;
      this.canvas.height = h;
    }
    if (this.active) {
      this.draw();
      this.relayout();
    }
  }

  /** Blocks per CSS pixel: from a few blocks (one continent fills the view) out to where the
   * view holds a couple of hundred continents. */
  clampZoom() {
    const w = this.canvas.clientWidth || 1000;
    const most = (this.pitch * 16) / w;
    this.view.bpp = Math.min(Math.max(this.view.bpp, 4), Math.max(most, 8));
  }

  rect() {
    const { x, z, bpp } = this.view;
    const w = this.canvas.clientWidth * bpp, h = this.canvas.clientHeight * bpp;
    return [x - w / 2, z - h / 2, x + w / 2, z + h / 2];
  }

  toBlock(px, py) {
    const { x, z, bpp } = this.view;
    return [x + (px - this.canvas.clientWidth / 2) * bpp, z + (py - this.canvas.clientHeight / 2) * bpp];
  }

  toScreen(bx, bz) {
    const { x, z, bpp } = this.view;
    return [(bx - x) / bpp + this.canvas.clientWidth / 2, (bz - z) / bpp + this.canvas.clientHeight / 2];
  }

  setActive(on) {
    this.active = on;
    if (on) {
      this.resize();
      this.clampZoom();
      this.relayout(true);
    }
  }

  /** Frames the whole of cell (0, 0)'s neighbourhood: a few continents across. */
  home() {
    this.view = { x: 0, z: 0, bpp: (this.pitch * 3) / Math.max(400, this.canvas.clientWidth) };
    this.clampZoom();
    this.relayout(true);
  }

  // --- layout and thumbnails ---

  /** Asks for the continents in view (debounced while panning), then their thumbnails. */
  relayout(now = false) {
    clearTimeout(this.layoutTimer);
    this.layoutTimer = setTimeout(() => this.layout(), now ? 0 : 120);
    this.draw();
  }

  async layout() {
    if (!this.active || !this.pool) return;
    const ticket = ++this.layoutTicket;
    const [x0, z0, x1, z1] = this.rect();
    const pad = 0.25 * (x1 - x0);
    const placed = await invoke('world_layout', { x0: x0 - pad, z0: z0 - pad, x1: x1 + pad, z1: z1 + pad, limit: LIMIT });
    if (ticket !== this.layoutTicket) return;
    this.placed = placed;
    // Thumbnails for those without, nearest the middle first (as laid out).
    this.queue = placed.filter((p) => !this.thumbs.has(this.thumbKey(p)) && !this.failed.has(this.thumbKey(p))).map((p) => p.cell);
    this.pump();
    this.draw();
    this.hooks.onStatus();
  }

  thumbKey(p) {
    return `${this.key}|${p.cell[0]},${p.cell[1]}`;
  }

  pump() {
    while (this.flying.size < IN_FLIGHT && this.queue.length) {
      const cell = this.queue.shift();
      const k = `${this.key}|${cell[0]},${cell[1]}`;
      if (this.flying.has(k) || this.thumbs.has(k)) continue;
      this.flying.add(k);
      const key = this.key;
      invoke('world_preview', { cell, w: THUMB })
        .then(async (raw) => {
          const buf = raw instanceof ArrayBuffer ? raw : new Uint8Array(raw).buffer;
          const hl = new DataView(buf).getUint32(0, true);
          const header = JSON.parse(new TextDecoder().decode(new Uint8Array(buf, 4, hl)));
          const off = (4 + hl + 3) & ~3;
          const rgba = new Uint8ClampedArray(buf, off, header.w * header.w * 4);
          const bitmap = await createImageBitmap(new ImageData(rgba, header.w, header.w));
          if (key !== this.key) return;
          this.thumbs.set(k, { bitmap, landKm2: header.landKm2, peakY: header.peakY, ms: header.ms });
          this.trim();
          this.draw();
        })
        .catch((e) => {
          if (String(e) !== 'cancelled') this.failed.add(k);
        })
        .finally(() => {
          this.flying.delete(k);
          this.pump();
          this.hooks.onStatus();
        });
    }
  }

  /** Forgets the thumbnails seen longest ago beyond `KEEP`. */
  trim() {
    while (this.thumbs.size > KEEP) {
      const first = this.thumbs.keys().next().value;
      this.thumbs.get(first)?.bitmap.close?.();
      this.thumbs.delete(first);
    }
  }

  status() {
    const ready = this.placed.filter((p) => this.thumbs.has(this.thumbKey(p))).length;
    return { inView: this.placed.length, ready, building: this.flying.size + this.queue.length, pitch: this.pitch };
  }

  info(p) {
    return p ? { ...p, name: this.hooks.name(p.recipe), ...(this.thumbs.get(this.thumbKey(p)) ?? {}) } : null;
  }

  // --- drawing ---

  draw() {
    if (!this.active) return;
    const g = this.g, dpr = window.devicePixelRatio || 1;
    const W = this.canvas.clientWidth, H = this.canvas.clientHeight;
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.fillStyle = DEEP;
    g.fillRect(0, 0, W, H);
    g.imageSmoothingEnabled = this.view.bpp > 24;
    // In passes, each over the last: the thumbnails (squares overlap where continents are packed
    // by their coasts), then the outlines of the continent picked and the one under the pointer,
    // then the names, then the scale bar, whose corner no name is written over.
    const shown = this.placed.map((p) => {
      const [sx, sy] = this.toScreen(p.origin[0], p.origin[1]);
      return { p, sx, sy, side: p.size / this.view.bpp };
    }).filter(({ sx, sy, side }) => sx <= W && sy <= H && sx + side >= 0 && sy + side >= 0);
    for (const { p, sx, sy, side } of shown) {
      const t = this.thumbs.get(this.thumbKey(p));
      if (t) {
        g.drawImage(t.bitmap, sx, sy, side, side);
      } else {
        g.strokeStyle = 'rgba(255,255,255,0.28)';
        g.setLineDash([4, 4]);
        g.strokeRect(sx + 0.5, sy + 0.5, side, side);
        g.setLineDash([]);
      }
    }
    const same = (a, p) => a && a.cell[0] === p.cell[0] && a.cell[1] === p.cell[1];
    // The one under the pointer first, so the picked one's outline is on top where they meet.
    for (const [who, colour, width] of [[this.hover, 'rgba(255,255,255,0.75)', 1], [this.selected, '#ffd166', 2]]) {
      const s = who && shown.find(({ p }) => same(who, p));
      if (!s) continue;
      g.strokeStyle = colour;
      g.lineWidth = width;
      g.strokeRect(s.sx + 0.5, s.sy + 0.5, s.side, s.side);
      g.lineWidth = 1;
    }
    const bar = this.scaleBar(H);
    g.font = '600 12px "Segoe UI", system-ui, sans-serif';
    g.textAlign = 'center';
    for (const { p, sx, sy, side } of shown) {
      if (side < 70) continue;
      const label = `${this.hooks.name(p.recipe)}${p.cell[0] === 0 && p.cell[1] === 0 ? ' · spawn' : ''}`;
      const half = g.measureText(label).width / 2 + 3, cx = sx + side / 2, cy = sy + 16;
      if (cx + half > bar.x0 && cx - half < bar.x1 && cy + 4 > bar.y0 && cy - 12 < bar.y1) continue;
      g.lineWidth = 3;
      g.strokeStyle = 'rgba(0,0,0,0.55)';
      g.strokeText(label, cx, cy);
      g.fillStyle = '#fff';
      g.fillText(label, cx, cy);
      g.lineWidth = 1;
    }
    if (!this.placed.length && this.pool?.length) {
      g.fillStyle = 'rgba(255,255,255,0.8)';
      g.fillText('Zoomed too far out to lay continents out: zoom in.', W / 2, H / 2);
    }
    this.drawScale(g, bar);
  }

  /** The scale bar, bottom left: its length (blocks and CSS pixels), where its line runs (x, y)
   * and the box behind it (x0, y0 to x1, y1). */
  scaleBar(H) {
    const target = 160 * this.view.bpp;
    const steps = [1000, 2000, 5000, 10000, 20000, 50000, 100000, 200000, 500000];
    const len = steps.find((s) => s >= target * 0.5) ?? steps.at(-1);
    const px = len / this.view.bpp;
    const x = 16, y = H - 18;
    return { len, px, x, y, x0: x - 6, y0: y - 18, x1: x + px + 6, y1: y + 8 };
  }

  /** Draws the scale bar `scaleBar` laid out. */
  drawScale(g, { len, px, x, y, x0, y0, x1, y1 }) {
    g.fillStyle = 'rgba(0,0,0,0.45)';
    g.fillRect(x0, y0, x1 - x0, y1 - y0);
    g.strokeStyle = '#fff';
    g.beginPath();
    g.moveTo(x, y - 4);
    g.lineTo(x, y);
    g.lineTo(x + px, y);
    g.lineTo(x + px, y - 4);
    g.stroke();
    g.fillStyle = '#fff';
    g.textAlign = 'left';
    g.font = '11px ui-monospace, Consolas, monospace';
    g.fillText(km(len), x + 4, y - 6);
  }

  // --- input ---

  at(px, py) {
    const [bx, bz] = this.toBlock(px, py);
    return this.placed.find((p) => bx >= p.origin[0] && bz >= p.origin[1] && bx < p.origin[0] + p.size && bz < p.origin[1] + p.size) ?? null;
  }

  bindInput() {
    const c = this.canvas;
    const pos = (e) => { const r = c.getBoundingClientRect(); return [e.clientX - r.left, e.clientY - r.top]; };
    c.addEventListener('pointerdown', (e) => {
      c.setPointerCapture(e.pointerId);
      const [px, py] = pos(e);
      this.drag = { px, py, x: this.view.x, z: this.view.z, moved: false };
    });
    c.addEventListener('pointermove', (e) => {
      const [px, py] = pos(e);
      if (this.drag) {
        const dx = px - this.drag.px, dy = py - this.drag.py;
        if (Math.abs(dx) + Math.abs(dy) > 3) this.drag.moved = true;
        this.view.x = this.drag.x - dx * this.view.bpp;
        this.view.z = this.drag.z - dy * this.view.bpp;
        this.relayout();
        return;
      }
      const h = this.at(px, py);
      if (h?.cell.join() !== this.hover?.cell.join()) {
        this.hover = h;
        this.hooks.onHover(this.info(h));
        this.draw();
      }
    });
    c.addEventListener('pointerup', (e) => {
      const d = this.drag;
      this.drag = null;
      if (d && !d.moved) {
        const [px, py] = pos(e);
        this.selected = this.at(px, py);
        this.hooks.onSelect(this.info(this.selected));
        this.draw();
      }
    });
    c.addEventListener('pointerleave', () => {
      if (this.hover) { this.hover = null; this.hooks.onHover(null); this.draw(); }
    });
    c.addEventListener('dblclick', (e) => {
      const [px, py] = pos(e);
      const p = this.at(px, py);
      if (p) this.hooks.onOpen(this.info(p));
    });
    c.addEventListener('wheel', (e) => {
      e.preventDefault();
      const [px, py] = pos(e);
      const [bx, bz] = this.toBlock(px, py);
      this.view.bpp *= Math.exp(e.deltaY * 0.0015);
      this.clampZoom();
      // Keep the block under the cursor where it is.
      const [nx, nz] = this.toBlock(px, py);
      this.view.x += bx - nx;
      this.view.z += bz - nz;
      this.relayout();
    }, { passive: false });
  }
}

/** The world panel: the world's seed, its two rules, which saved continents it holds, and
 * the continent picked on the map. `hooks`: world() → state.world, changed(what), open(info),
 * back(), saved() → [{ name }], status() → WorldView.status(). */
/** Spawn rates: a continent's share of the world's continents, as the game's Customize offers them. */
const RATES = [['Rare', 0.25], ['Uncommon', 0.5], ['Normal', 1], ['Common', 2], ['Very common', 4]];
const nearestRate = (w) => RATES.reduce((best, [, v]) => (Math.abs(Math.log(w / v)) < Math.abs(Math.log(w / best)) ? v : best), 1);
/** Minutes as words: "under a minute", "17 min", "1 h 5 min". */
const minutes = (m) => {
  if (m < 1) return 'under a minute';
  if (m < 59.5) return `${Math.round(m)} min`;
  const h = Math.floor(m / 60), r = Math.round(m - 60 * h);
  return r === 60 ? `${h + 1} h` : `${h} h${r ? ` ${r} min` : ''}`;
};

export function buildWorldPanel(root, schema, hooks) {
  const w = () => hooks.world();
  root.append(el('h1', {}, 'World'));
  root.append(el('p', { class: 'sub' }, 'The world of continents as the game will lay it out: one continent to a cell, each rolled from one of your saved continents with the cell\'s own seed. Drag to move, scroll to zoom, click a continent for its details, double-click to open it.'));
  const back = el('button', { type: 'button', class: 'btn' }, '← Back to the continent');
  back.addEventListener('click', () => hooks.back());
  root.append(back);

  const card = el('div', { class: 'continent-card' });
  root.append(card);
  card.append(el('span', { class: 'cc-kicker' }, 'World settings'));
  // Seed.
  const seedRow = el('div', { style: 'display:grid;grid-template-columns:1fr auto auto;gap:6px' });
  const seedInput = el('input', { type: 'number', min: 0, max: 4294967295, 'aria-label': 'World seed', title: 'The world seed: every cell\'s continent and its seed come from it' });
  seedInput.className = 'seed';
  seedInput.style.cssText = 'font:12.5px var(--mono);padding:5px 8px;border:1px solid var(--line);border-radius:6px;background:var(--bg);color:var(--fg);min-width:0';
  const newSeed = el('button', { type: 'button', class: 'btn primary' }, 'New seed');
  const home = el('button', { type: 'button', class: 'btn', title: 'Back to the spawn continent' }, 'Spawn');
  seedRow.append(seedInput, newSeed, home);
  card.append(el('div', { class: 'field-label' }, 'World seed'), seedRow);
  seedInput.addEventListener('change', () => { w().seed = Math.max(0, Math.floor(+seedInput.value || 0)) >>> 0; hooks.changed('seed'); });
  newSeed.addEventListener('click', () => { w().seed = (Math.random() * 2 ** 32) >>> 0; seedInput.value = w().seed; hooks.changed('seed'); });
  home.addEventListener('click', () => hooks.home());
  const syncers = [() => { seedInput.value = w().seed; }];
  for (const spec of schema.worldgen) {
    // On the slider's step (a range input hands back float noise like 1.0000000111).
    const onStep = (v) => +(Math.round(v / spec.step) * spec.step).toFixed(4);
    const sync = slider(card, spec, () => w()[spec.id], (v) => { w()[spec.id] = onStep(v); sync(); hooks.changed(spec.id); });
    syncers.push(sync);
  }
  // What crossing the world takes, from the backend's sample of it.
  const travelNote = el('p', { class: 'note' });
  const scaleNote = el('p', { class: 'note' });
  card.append(travelNote, scaleNote);
  // To the game: SRTG's world type takes it for new worlds.
  const toGame = el('button', { type: 'button', class: 'btn primary', title: 'Write these settings, the continents in the world and your tree species to .minecraft/config/terraintool/world.json' }, 'Use in Minecraft');
  const gameNote = el('p', { class: 'note' });
  card.append(toGame, gameNote);
  toGame.addEventListener('click', async () => {
    gameNote.classList.remove('bad');
    try {
      const n = await hooks.toGame();
      const species = n.species ? `, and your ${n.species === 1 ? 'tree species' : `${n.species} tree species`} from the Tree lab (planted with SRTG 1.0.1 or later)` : '';
      gameNote.textContent = `Sent: continent scale ×${w().continent_scale.toFixed(2)}, ${w().ocean_km} km between continents, ${n.continents} continents${species}. New worlds of the Sprez's Realistic Terrain Generator type (World → World Type) use them, on whatever seed you give the world; worlds already made keep their own.`;
    } catch (e) {
      gameNote.textContent = String(e);
      gameNote.classList.add('bad');
    }
  });

  // Which saved continents the world holds.
  const poolBox = el('details');
  const poolSummary = el('summary', {}, 'Continents in the world');
  poolBox.append(poolSummary);
  const poolBody = el('div', { class: 'body' });
  poolBox.append(poolBody);
  root.append(poolBox);
  const poolHint = el('p', { class: 'hint' }, 'Your saved continents. Untick one to leave it out of the world; its rate is how often it turns up (Common: twice as often as Normal).');
  const allRow = el('div', { class: 'row' });
  const all = el('button', { type: 'button', class: 'btn' }, 'All');
  const none = el('button', { type: 'button', class: 'btn' }, 'None');
  allRow.append(all, none);
  const list = el('div', { style: 'display:grid;gap:2px' });
  poolBody.append(poolHint, allRow, list);
  all.addEventListener('click', () => { w().off = []; syncPool(); hooks.changed('pool'); });
  none.addEventListener('click', () => { w().off = hooks.saved().map((s) => s.name); syncPool(); hooks.changed('pool'); });
  const syncPool = () => {
    const saved = hooks.saved();
    const off = new Set(w().off);
    list.replaceChildren(...saved.map((s) => {
      const row = el('div', { style: 'display:grid;grid-template-columns:1fr auto;gap:6px;align-items:center' });
      const lab = el('label', { class: 'toggle', style: 'grid-template-columns:auto 1fr;align-items:center' });
      const box = el('input', { type: 'checkbox' });
      box.checked = !off.has(s.name);
      const rate = el('select', { 'aria-label': `How often ${s.name} turns up`, title: 'How often it turns up among the continents', style: 'font-size:11.5px;padding:1px 2px;background:var(--bg);color:var(--fg);border:1px solid var(--line);border-radius:5px' });
      for (const [label, v] of RATES) rate.append(el('option', { value: String(v) }, label));
      rate.value = String(nearestRate(w().rates?.[s.name] ?? 1));
      rate.disabled = !box.checked;
      box.addEventListener('change', () => {
        const o = new Set(w().off);
        if (box.checked) o.delete(s.name); else o.add(s.name);
        w().off = [...o];
        rate.disabled = !box.checked;
        hooks.changed('pool');
        syncCount();
      });
      rate.addEventListener('change', () => {
        w().rates = { ...(w().rates ?? {}), [s.name]: +rate.value };
        hooks.changed('pool');
      });
      lab.append(box, el('span', { style: 'font-size:12.5px;color:var(--fg)' }, s.name));
      row.append(lab, rate);
      return row;
    }));
    syncCount();
  };
  const syncCount = () => {
    const saved = hooks.saved();
    const n = saved.filter((s) => !w().off.includes(s.name)).length;
    poolSummary.textContent = `Continents in the world · ${n} of ${saved.length}`;
  };
  syncers.push(syncPool);

  // The continent picked on the map.
  const pick = el('div', { class: 'continent-card', hidden: '' });
  root.append(pick);
  const pickName = el('b', { class: 'cc-name' });
  const pickHead = el('div', { class: 'cc-head' });
  pickHead.append(el('span', { class: 'cc-kicker' }, 'Picked'), pickName);
  const pickStats = el('dl', { class: 'stats', style: 'background:none;border:0;padding:0;max-width:none' });
  const open = el('button', { type: 'button', class: 'btn primary' }, 'Open in the continent view');
  pick.append(pickHead, pickStats, open);
  let picked = null;
  open.addEventListener('click', () => { if (picked) hooks.open(picked); });

  const status = el('p', { class: 'note', style: 'margin-top:10px' });
  root.append(status);

  return {
    sync() { for (const s of syncers) s(); this.syncScale(); },
    /** The world as the backend has it (world_set's answer): what crossing it takes. */
    travel(r) {
      const t = r?.travel, m = r?.minutes;
      if (!t || !m || !t.continents) {
        travelNote.textContent = t && !t.continents ? 'No continents in the world.' : '';
        return;
      }
      travelNote.textContent = `A typical continent here is about ${km(t.continent)} across: ${minutes(m[0])} on foot (${minutes(m[1])} sprinting; a Minecraft day is 20 min). Neighbours are about ${km(t.sea)} apart over open sea: ${minutes(m[2])} by boat.`;
    },
    syncScale() {
      const s = w().continent_scale;
      scaleNote.textContent = Math.abs(s - 1) < 1e-6
        ? ''
        : `The continent view shows continents at this scale too (×${s.toFixed(2)}); their saved sizes don't change.${s > 1.5 ? ' Opening a big one in the 3D view takes longer.' : ''}`;
    },
    pick(info) {
      picked = info;
      pick.hidden = !info;
      if (!info) return;
      pickName.textContent = info.name;
      const rows = [
        ['Cell', `${info.cell[0]}, ${info.cell[1]}${info.cell[0] === 0 && info.cell[1] === 0 ? ' (spawn)' : ''}`],
        ['Seed', String(info.seed)],
        ['Size', `${km(info.size)} across`],
        ['Where', `x ${Math.round(info.origin[0])}, z ${Math.round(info.origin[1])}`],
        ...(info.landKm2 != null ? [['Land', `${info.landKm2.toFixed(0)} km²`], ['Peak', `Y ${Math.round(info.peakY)}`]] : []),
      ];
      pickStats.replaceChildren(...rows.flatMap(([k, v]) => [el('dt', {}, k), el('dd', {}, v)]));
    },
    status(st) {
      status.textContent = st.inView
        ? `${st.inView} continents in view, ${st.ready} drawn${st.building ? `, ${st.building} to build` : ''}. Cells ${km(st.pitch)} apart.`
        : '';
    },
  };
}
