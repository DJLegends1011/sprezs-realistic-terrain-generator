import { invoke } from '@tauri-apps/api/core';
import { listen } from '@tauri-apps/api/event';
import { setUpAbout } from './about.js';
import { BIOME_COLOURS, buildPanel, formatValue } from './panel.js';
import { parseFlora } from './forest.js';
import { Renderer } from './renderer.js';
import { loadTextures } from './textures.js';
import { TreeLab, parseTrees } from './treelab.js';
import { WorldView, buildWorldPanel } from './world.js';

const $ = (s) => document.querySelector(s);

/** Copy saved values over defaults, keeping only keys the current schema still has. Arrays
 * are left alone (callers rebuild them). */
function merge(defaults, saved) {
  if (!saved || typeof saved !== 'object') return defaults;
  for (const k of Object.keys(defaults)) {
    if (!(k in saved)) continue;
    const d = defaults[k], v = saved[k];
    if (Array.isArray(d)) continue;
    if (d && typeof d === 'object') merge(d, v);
    else if (typeof v === typeof d) defaults[k] = v;
  }
  return defaults;
}

/** Unpacks the binary buffer `generate` returns (layout documented in src-tauri/src/lib.rs). */
function parse(raw) {
  const buf = raw instanceof ArrayBuffer ? raw : new Uint8Array(raw).buffer;
  const hl = new DataView(buf).getUint32(0, true);
  const header = JSON.parse(new TextDecoder().decode(new Uint8Array(buf, 4, hl)));
  let off = (4 + hl + 3) & ~3;
  const take = (Ctor, len, bytes) => { const v = new Ctor(buf, off, len); off += bytes; return v; };
  const layers = header.layers.map((l) => {
    const N = l.w * l.h;
    return {
      ...l,
      top: take(Float32Array, N, 4 * N),
      water: take(Float32Array, N, 4 * N),
      mat: take(Uint8Array, N, N),
      soil: take(Uint8Array, N, N),
      climate: take(Uint8Array, 2 * N, 2 * N),
    };
  });
  const n2 = (header.mapN ?? 0) ** 2;
  const map = header.mapN ? take(Uint8ClampedArray, n2 * 4, n2 * 4) : null;
  const owner = header.mapN ? take(Uint16Array, n2, n2 * 2) : null;
  let flora = null;
  if (header.flora) {
    off = (off + 3) & ~3;
    flora = parseFlora(header.flora, new Uint8Array(buf, off, header.flora.bytes));
    off += header.flora.bytes;
  }
  // Each square's trees as seen from afar, 16 bytes a tree (see lib.rs).
  off = (off + 3) & ~3;
  for (const l of layers) {
    if (!l.lod) continue;
    l.lod = { ...l.lod, view: new DataView(buf, off, 16 * l.lod.count) };
    off += 16 * l.lod.count;
  }
  return { header, layers, map, owner, flora };
}

const hexRgb = (h) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
// The owner of sea cells in the region map.
const SEA = 65535;

/** The continent map: relief or biome regions, the selected region outlined, and its border
 * and centre draggable. */
class Minimap {
  constructor(canvas, hooks) {
    this.c = canvas;
    this.g = canvas.getContext('2d');
    this.hooks = hooks;
    this.img = null;
    this.selected = null;
    this.drag = null;
    const at = (e) => {
      const r = canvas.getBoundingClientRect();
      return [(e.clientX - r.left) / r.width, (e.clientY - r.top) / r.height, r.width];
    };
    canvas.addEventListener('pointerdown', (e) => {
      const [fx, fz, w] = at(e);
      const kind = this.grab(fx, fz, w);
      this.drag = { kind, from: [fx, fz], to: [fx, fz], moved: false };
      try { canvas.setPointerCapture(e.pointerId); } catch { /* synthetic or already released */ }
    });
    canvas.addEventListener('pointermove', (e) => {
      const [fx, fz, w] = at(e);
      if (this.drag) {
        this.drag.to = [fx, fz];
        this.drag.moved ||= Math.hypot(fx - this.drag.from[0], fz - this.drag.from[1]) * w > 3;
      } else {
        const kind = this.grab(fx, fz, w);
        canvas.style.cursor = kind === 'site' ? 'move' : kind === 'border' ? 'col-resize' : 'crosshair';
      }
    });
    canvas.addEventListener('pointerup', () => {
      const d = this.drag;
      this.drag = null;
      if (!d) return;
      if (!d.moved) hooks.pick(...d.from);
      else if (d.kind === 'site') hooks.moveSite(...d.to);
      else if (d.kind === 'border') hooks.dragBorder(...d.to);
    });
    canvas.addEventListener('dblclick', (e) => { const [fx, fz] = at(e); hooks.moveDetail(fx, fz); });
  }

  /** Region at a map fraction, or null at sea / off the map. */
  regionAt(fx, fz) {
    if (!this.owner || fx < 0 || fz < 0 || fx >= 1 || fz >= 1) return null;
    const n = this.n;
    const o = this.owner[Math.floor(fz * n) * n + Math.floor(fx * n)];
    return o === SEA ? null : o;
  }

  /** What a press at (fx, fz) would drag: the selected region's centre, its border, or nothing. */
  grab(fx, fz, w) {
    const k = this.selected;
    if (k == null || !this.sites?.[k]) return null;
    const [sx, sz] = this.sites[k];
    if (Math.hypot(fx - sx, fz - sz) * w < 9) return 'site';
    // Near the border: within a few pixels the region changes.
    const r = 6 / w, inside = this.regionAt(fx, fz) === k;
    for (let a = 0; a < 8; a++) {
      const t = (a / 8) * Math.PI * 2;
      if ((this.regionAt(fx + r * Math.cos(t), fz + r * Math.sin(t)) === k) !== inside) return 'border';
    }
    return null;
  }

  /** Relief map, region of every cell, and each region's colour and site (map fractions). */
  setMap(rgba, n, owner) {
    this.rgba = new Uint8ClampedArray(rgba);
    this.n = n;
    this.owner = owner;
    this.render();
  }

  setRegions(colours, sites) {
    this.colours = colours;
    this.sites = sites;
    this.render();
  }

  setSelected(k) {
    this.selected = k;
    this.render();
    document.querySelector('#minimap-hint').textContent = 'Click to look there.';
  }

  setShowBiomes(on) {
    this.showBiomes = on;
    this.render();
  }

  render() {
    if (!this.rgba) return;
    const { n, owner } = this;
    const px = new Uint8ClampedArray(this.rgba);
    const cols = this.colours ?? [];
    for (let i = 0; i < n * n; i++) {
      const o = owner?.[i];
      const sea = o === SEA;
      const x = i % n, z = (i / n) | 0;
      const edge = owner && !sea && ((x > 0 && owner[i - 1] !== o) || (z > 0 && owner[i - n] !== o));
      if (this.showBiomes && cols[o] && !sea) {
        const shade = this.rgba[i * 4 + 1] / 150;
        for (let k = 0; k < 3; k++) px[i * 4 + k] = cols[o][k] * shade;
      }
      if (edge) for (let k = 0; k < 3; k++) px[i * 4 + k] *= 0.45;
      if (this.selected != null && o !== this.selected && !sea) for (let k = 0; k < 3; k++) px[i * 4 + k] = px[i * 4 + k] * 0.55 + 40;
    }
    // The selected region's outline, which can be dragged to resize it.
    const k = this.selected;
    if (k != null && owner) {
      const inK = (x, z) => x >= 0 && z >= 0 && x < n && z < n && owner[z * n + x] === k;
      for (let z = 0; z < n; z++) {
        for (let x = 0; x < n; x++) {
          if (!inK(x, z) || (inK(x - 1, z) && inK(x + 1, z) && inK(x, z - 1) && inK(x, z + 1))) continue;
          px.set([255, 214, 51], (z * n + x) * 4);
        }
      }
    }
    const c = new OffscreenCanvas(n, n);
    c.getContext('2d').putImageData(new ImageData(px, n, n), 0, 0);
    this.img = c;
  }

  /** `rect` is where real blocks are drawn [x0, z0, x1, z1]; `cam` the camera in world blocks;
   * `exportRect` the area an export would write, if previewing. */
  draw(domain, rect, cam, exportRect) {
    const { c, g } = this;
    g.clearRect(0, 0, c.width, c.height);
    if (!this.img) return;
    g.imageSmoothingEnabled = false;
    g.drawImage(this.img, 0, 0, c.width, c.height);
    const k = c.width / domain, W = c.width;
    if (rect) {
      const [x0, z0, x1, z1] = rect;
      g.strokeStyle = '#000';
      g.lineWidth = 2;
      g.strokeRect(x0 * k - 2, z0 * k - 2, (x1 - x0) * k + 4, (z1 - z0) * k + 4);
      g.strokeStyle = '#fff';
      g.lineWidth = 3;
      g.strokeRect(x0 * k, z0 * k, (x1 - x0) * k, (z1 - z0) * k);
    }
    if (exportRect) {
      const [x0, z0, x1, z1] = exportRect;
      g.setLineDash([8, 6]);
      g.strokeStyle = '#ffc233';
      g.lineWidth = 3;
      g.strokeRect(x0 * k, z0 * k, (x1 - x0) * k, (z1 - z0) * k);
      g.setLineDash([]);
    }
    const s = this.selected != null ? this.sites?.[this.selected] : null;
    if (s) {
      g.fillStyle = '#fff';
      g.strokeStyle = '#000';
      g.lineWidth = 2;
      g.beginPath();
      g.arc(s[0] * W, s[1] * W, 7, 0, Math.PI * 2);
      g.fill();
      g.stroke();
    }
    const d = this.drag;
    if (d?.moved && d.kind) {
      g.strokeStyle = '#fff';
      g.lineWidth = 3;
      g.setLineDash([6, 5]);
      g.beginPath();
      g.moveTo(d.from[0] * W, d.from[1] * W);
      g.lineTo(d.to[0] * W, d.to[1] * W);
      g.stroke();
      g.setLineDash([]);
      g.fillStyle = '#ffc233';
      g.beginPath();
      g.arc(d.to[0] * W, d.to[1] * W, 6, 0, Math.PI * 2);
      g.fill();
    }
    if (cam) {
      g.fillStyle = '#ff4d2e';
      g.beginPath();
      g.arc(cam.x * k, cam.z * k, 7, 0, Math.PI * 2);
      g.fill();
    }
  }
}

async function boot() {
  if (!('__TAURI_INTERNALS__' in window)) {
    $('#err').hidden = false;
    $('#err').textContent = 'This page runs inside Sprez\'s Terrain Tuner.\nStart it with: npm run tauri dev';
    return;
  }
  const schema = await invoke('schema');
  const saved = await invoke('load_state').catch(() => null);
  // A biome with every field present: defaults filled in under what it has. `merge` leaves
  // lists alone, so the biome's own lists (its forest's species) are copied as they are.
  // Biomes saved before the tree height curve had "Size with altitude" (a): trees
  // 2^(a(1 - 2u)) as tall u of the way up. The curve's six points take it over.
  const migrate = (b) => {
    const a = b?.flora?.altitude_size;
    if (a === undefined) return b;
    const out = structuredClone(b);
    delete out.flora.altitude_size;
    if (a > 0 && !('height_0' in out.flora)) {
      [0, 20, 40, 60, 80, 100].forEach((p) => { out.flora[`height_${p}`] = Math.min(1.5, Math.round(2 ** (a * (1 - p / 50)) * 100) / 100); });
    }
    return out;
  };
  const freshBiome = (b) => {
    const fresh = merge(structuredClone(schema.defaultBiome), migrate(b));
    for (const [k, v] of Object.entries(b ?? {})) {
      if (Array.isArray(v) && Array.isArray(fresh[k])) fresh[k] = structuredClone(v);
    }
    return fresh;
  };
  const state = {
    settings: merge(structuredClone(schema.defaults), saved?.settings),
    view: { size: 512, showFlora: true, mapBiomes: true, ...(saved?.view ?? {}) },
    // Biomes in new layouts, as "builtin:<id>" / "user:<name>".
    included: saved?.included ?? schema.builtins.filter((b) => b.default).map((b) => `builtin:${b.id}`),
    selected: saved?.selected ?? null,
    // The old blend view (two biomes side by side), if one was left open: put away below.
    blend: saved?.blend?.stash ? saved.blend : null,
    // The continent being tuned is a recipe (`recipe`, set up once the saved continents are
    // in); the view shows a permutation of it, rolled with `settings.seed`. Seeds shown
    // before, newest last, for Previous.
    seeds: Array.isArray(saved?.seeds) ? saved.seeds.filter((x) => Number.isFinite(x)).slice(-20) : [],
    // The continent set aside when another was opened or started: its recipe, seed and name.
    previous: saved?.previous?.recipe ? saved.previous : null,
    // The saved continent this is (its name), or null for one not saved yet.
    continentName: typeof saved?.continentName === 'string' ? saved.continentName : null,
    // The world view: the world's seed and rules (terrain_core::WorldRules), the saved
    // continents left out of it, where the map looks, and whether it is open.
    world: {
      seed: 1907, ...Object.fromEntries(schema.worldgen.map((p) => [p.id, p.default])), off: [], rates: {}, view: null, open: false,
      ...(saved?.world && typeof saved.world === 'object' ? saved.world : {}),
    },
  };
  // One biome to a continent: the blend view (two biomes side by side) is gone; one left open
  // puts back what it set aside.
  if (state.blend?.stash) {
    const st = state.blend.stash;
    if (saved?.settings) saved.settings.regions = st.regions;
    state.settings.continent.size_blocks = st.size;
    state.view = st.view;
    state.blend = null;
  }
  state.selected = null;
  // Regions are copied whole (each carries its own biome). Regions saved before biomes had
  // forests or ground plants get their blueprint's, and so do regions whose forest lost its
  // species to an early tuner bug (the blueprint's density, no species).
  const withForest = (b) => {
    const fresh = freshBiome(b);
    const blueprint = schema.builtins.find((e) => e.biome.name === b.name)?.biome;
    const lostSpecies = !b.trees?.length && JSON.stringify(b.flora) === JSON.stringify(blueprint?.flora);
    if (blueprint && (!('trees' in b) || lostSpecies)) {
      fresh.flora = structuredClone(blueprint.flora);
      fresh.trees = structuredClone(blueprint.trees);
    }
    const noPlants = !b.plants?.length && JSON.stringify(fresh.ground) === JSON.stringify(schema.defaultBiome.ground);
    if (blueprint && noPlants) {
      fresh.ground = structuredClone(blueprint.ground);
      fresh.plants = structuredClone(blueprint.plants);
    }
    return fresh;
  };
  state.settings.regions = (Array.isArray(saved?.settings?.regions) ? saved.settings.regions : [])
    .filter((r) => r && r.biome && Array.isArray(r.site))
    .map((r) => ({ id: r.id >>> 0, site: [+r.site[0], +r.site[1]], weight: +r.weight || 0, biome: withForest(r.biome) }));

  // --- tree species: built-in, your edits of them, and your own (settings.species) ---
  const SPECIES_DEFAULT = { id: 'tree', name: 'Tree', form: 'broadleaf', wood: 'oak', leaf: 'oak', shape: Object.fromEntries(schema.tree.map((p) => [p.id, p.default])) };
  const freshSpecies = (sp) => ({ ...structuredClone(SPECIES_DEFAULT), ...structuredClone(sp), shape: { ...SPECIES_DEFAULT.shape, ...structuredClone(sp?.shape ?? {}) } });
  state.settings.species = (Array.isArray(saved?.settings?.species) ? saved.settings.species : []).filter((sp) => sp && typeof sp.id === 'string').map(freshSpecies);
  const builtinSpecies = (id) => schema.species.find((sp) => sp.id === id);
  /** The species as exports plant it now. */
  const speciesDef = (id) => state.settings.species.find((sp) => sp.id === id) ?? builtinSpecies(id);
  function allSpecies() {
    const mine = new Map(state.settings.species.map((sp) => [sp.id, sp]));
    return [
      ...schema.species.map((sp) => ({ ...(mine.get(sp.id) ?? sp), edited: mine.has(sp.id), mine: false })),
      ...state.settings.species.filter((sp) => !builtinSpecies(sp.id)).map((sp) => ({ ...sp, edited: false, mine: true })),
    ];
  }
  const firstSpecies = schema.species.find((sp) => sp.id === 'sugar_maple') ?? schema.species[0];
  state.lab = { id: firstSpecies.id, class: 2, open: false, count: 4, size: 1, foliage: 'solid', ...(saved?.lab ?? {}) };
  if (!speciesDef(state.lab.id)) state.lab.id = firstSpecies.id;
  // Unsaved edits are kept across restarts.
  state.lab.working = freshSpecies(saved?.lab?.working?.id === state.lab.id ? saved.lab.working : speciesDef(state.lab.id));

  const tex = await loadTextures();
  const renderer = new Renderer($('#gl'), tex, schema.materials, schema.bands);
  const treeLab = new TreeLab($('#lab'));
  renderer.setFov(state.view.fov ?? 70);
  renderer.setTimeOfDay(state.view.time ?? 14);
  treeLab.setFoliage(state.lab.foliage);
  renderer.setFloraVisible(state.view.showFlora !== false);
  // The saved continents (presets), read now: the recipe of a session from before recipes may
  // come from one.
  let userBiomes = await invoke('list_presets').catch(() => []);
  let domain = 0;
  // The continent under the pointer on the world map, for the caption.
  let worldHover = null;
  let lastHeader = null;
  let framed = false;
  // A place to look at once the continent is known (the blend view's border), or null.
  let frameAt = null;
  // The continent's main river, where "Look at the main river" goes.
  let focus = null;
  // Size of the export being previewed on the minimap, or null.
  let exportPreviewSize = null;
  /** Columns across each ring of the view: 512, or 1024 for more real blocks around the camera. */
  const ringSize = () => (state.view.size >= 1024 ? 1024 : 512);
  /** Where the view is: the camera when walking, otherwise the point the orbit looks at. */
  function viewCentre() {
    const p = renderer.mode === 'walk' ? renderer.camera.position : renderer.orbit.target;
    return [p.x, p.z];
  }
  /** The square an export of `size` blocks would write: centred where the view is, or the
   * whole simulated square for 'world'. */
  function exportSquare(size) {
    if (size === 'world') return [0, 0, domain, domain];
    const [x, z] = viewCentre();
    const cx = Math.round(x), cz = Math.round(z);
    return [cx - size / 2, cz - size / 2, cx + size / 2, cz + size / 2];
  }
  window.__tuner = { renderer, state };

  // --- biomes: built-in, then yours ---
  function entries() {
    return [
      ...schema.builtins.map((b) => ({ key: `builtin:${b.id}`, name: b.biome.name, blurb: b.blurb, biome: b.biome, user: false, starter: b.default, start: b.continent ? { continent: b.continent, world: b.world, ranges: b.ranges ?? {}, seed: b.seed } : null })),
      ...userBiomes.map((p) => ({ key: `user:${p.name}`, name: p.name, blurb: p.notes, biome: p.biome, user: true, recipe: !!p.continent })),
    ];
  }
  /** A colour per biome name, stable as long as the list of biomes is. */
  function colourOf(name) {
    const i = entries().findIndex((e) => e.name === name);
    if (i >= 0) return BIOME_COLOURS[i % BIOME_COLOURS.length];
    let h = 0;
    for (const ch of name) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
    return BIOME_COLOURS[h % BIOME_COLOURS.length];
  }
  const palette = () => entries().filter((e) => state.included.includes(e.key)).map((e) => freshBiome(structuredClone(e.biome)));

  // --- the recipe: what the panel edits and saves; the view shows a permutation of it ---
  const freshRecipe = (r) => ({
    biome: withForest(r.biome),
    continent: merge(structuredClone(schema.defaults.continent), r.continent ?? {}),
    world: merge(structuredClone(schema.defaults.world), r.world ?? {}),
    ranges: r.ranges && typeof r.ranges === 'object' ? structuredClone(r.ranges) : {},
  });
  if (saved?.recipe?.biome) state.recipe = freshRecipe(saved.recipe);
  else {
    // A session from before recipes: a continent was its settings, its biome on its one region
    // or in its palette.
    const recipeOf = (c, ranges) => {
      const e = entries().find((x) => c.included?.includes(x.key));
      const biome = c.regions?.[0]?.biome ?? (e && freshBiome(structuredClone(e.biome))) ?? schema.builtins[0].biome;
      return { biome, continent: c.continent, world: c.world, ranges: ranges ?? c.ranges };
    };
    const now = { continent: saved?.settings?.continent, world: saved?.settings?.world, regions: saved?.settings?.regions, included: state.included };
    // The continent tuned (the one a roll stood in for, if one did; Previous goes back to it),
    // with the ranges set last.
    const st = saved?.rolled?.stash;
    state.recipe = freshRecipe(recipeOf(st ?? now, saved?.ranges));
    if (st && Number.isFinite(st.seed)) state.seeds = [st.seed >>> 0];
    // The continent set aside when another was opened or started.
    const pv = saved?.previous;
    if (pv?.continent) state.previous = { recipe: freshRecipe(recipeOf(pv)), seed: pv.seed >>> 0, name: pv.name ?? null, included: pv.included ?? [] };
  }

  // --- regions ---
  const regions = () => lastHeader?.regions ?? [];
  /** The biome a region is simulated from, as the settings have it. */
  function regionBiome(k) {
    if (state.settings.regions.length) return state.settings.regions[k]?.biome;
    const r = regions()[k];
    return r ? state.settings.palette[r.palette] : undefined;
  }
  // Numbers to 5 decimals (saved files hold them as 32-bit floats) and every object's keys in
  // order (the session file sorts them, saved continents don't), so a recipe compares equal to
  // itself as saved.
  const signature = (continent, world, biome, ranges) => JSON.stringify(
    [continent, world, { ...biome, name: '' }, ranges ?? {}],
    (_, v) => {
      if (typeof v === 'number') return Math.round(v * 1e5) / 1e5;
      if (v && typeof v === 'object' && !Array.isArray(v)) return Object.fromEntries(Object.entries(v).sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0)));
      return v;
    },
  );
  /** Whether the recipe differs from its saved self (always, if it was never saved). The
   * permutation shown doesn't count: rerolling changes nothing that is saved. */
  function isDirty() {
    const p = userBiomes.find((u) => u.name === state.continentName);
    if (!p || !p.continent) return true;
    const r = state.recipe;
    const mine = signature(r.continent, r.world, freshBiome(r.biome), r.ranges);
    const kept = signature(merge(structuredClone(schema.defaults.continent), p.continent), merge(structuredClone(schema.defaults.world), p.world ?? {}), freshBiome(p.biome), p.ranges ?? {});
    return mine !== kept;
  }
  function refreshRegions() {
    const rs = regions();
    minimap.setRegions(rs.map((_, k) => hexRgb(colourOf(regionBiome(k)?.name ?? ''))), domain ? rs.map((r) => [r.site[0] / domain, r.site[1] / domain]) : []);
  }

  // --- generation: the view asks for squares as the camera moves; one request in flight ---
  // A settings change (`request`) makes every ring out of date, and `cancel` tells whatever is
  // generating now to give up, so the new settings start as soon as it has. Squares come
  // finest first; once the rings are in, the ring of real blocks is planted (trees and plants).
  // A failed generation waits for the next change before trying again.
  let inFlight = false, wantMap = true, failed = false;
  // The square and settings generation last planted, so it's planted once.
  let plantedKey = null;
  const busy = $('#busy');
  let timing = { square: null, ms: 0, roundTrip: 0 };
  function request({ morph = false, cancel = false } = {}) {
    renderer.invalidate(morph);
    plantedKey = null;
    failed = false;
    if (inFlight && cancel) {
      busy.textContent = 'restarting with your change…';
      invoke('cancel_generation').catch(() => {});
    }
    pump();
  }
  /** The ring of real blocks to plant, if it's in and not planted yet. */
  function plantingJob() {
    if (state.view.showFlora === false) return null;
    const r = renderer.blocks();
    if (!r || r.gen !== renderer.gen) return null;
    const key = `${r.x0},${r.z0},${r.W},${r.gen}`;
    return key === plantedKey ? null : { key, square: { id: 'flora', x0: r.x0, z0: r.z0, w: r.W, stride: 1 } };
  }
  async function pump() {
    if (inFlight || failed) return;
    const squares = domain ? renderer.plan() : [];
    const sq = squares[0] ?? null;
    const plant = !sq && domain ? plantingJob() : null;
    // The first request finds out how big the continent is.
    if (domain && !sq && !plant && !wantMap) {
      busy.hidden = true;
      return;
    }
    inFlight = true;
    if (sq) renderer.rings[sq.k].inflight = true;
    busy.hidden = false;
    busy.textContent = !domain ? 'simulating…' : sq ? `generating the view… (${squares.length} square${squares.length === 1 ? '' : 's'} to go)` : 'planting trees and plants…';
    const view = {
      squares: sq ? [{ id: sq.id, x0: sq.x0, z0: sq.z0, w: sq.w, stride: sq.stride }] : [],
      wantMap,
      flora: plant?.square ?? null,
      farTrees: true,
      here: domain ? viewCentre() : null,
      // With the trees and plants, the continent's structures (their ground levelled in every square).
      structures: state.view.showFlora !== false,
      name: state.continentName ?? null,
    };
    const t0 = performance.now();
    try {
      const d = parse(await invoke('generate', { settings: state.settings, view }));
      lastHeader = d.header;
      window.__tuner.header = d.header;
      if (domain !== d.header.continent.size || !renderer.domain) {
        domain = d.header.continent.size;
        renderer.configure(domain, ringSize());
        panel.worldResized();
      }
      if (sq && d.layers[0]) {
        renderer.setSquare(d.layers[0], sq);
        timing = { square: d.layers[0], ms: d.layers[0].stats.ms, roundTrip: performance.now() - t0 };
      }
      if (d.flora) {
        plantedKey = plant.key;
        const r = renderer.blocks();
        // Only if the ring of real blocks is still where it was planted.
        if (r && r.x0 === d.flora.x0 && r.z0 === d.flora.z0 && r.W === d.flora.w) await renderer.setFlora(d.flora, tex.colormap.image.data);
      }
      if (d.map) {
        minimap.setMap(d.map, d.header.mapN, d.owner);
        renderer.setOwners(d.owner, d.header.mapN, domain);
        wantMap = false;
      }
      state.selected = null;
      refreshRegions();
      renderer.setSelected(state.selected);
      minimap.setSelected(state.selected);
      focus = d.header.continent.focus ?? focus;
      if (!framed) { renderer.frameContinent(); framed = true; }
      if (frameAt) { renderer.frameClose(...frameAt); frameAt = null; }
      showStats(d);
      showCaption();
      refreshPalette();
      panel.sync();
      $('#err').hidden = true;
    } catch (e) {
      // A superseded generation gave up; the rings ask again with the new settings.
      if (sq) renderer.rings[sq.k] && (renderer.rings[sq.k].inflight = false);
      if (String(e) !== 'cancelled') {
        failed = true;
        $('#err').hidden = false;
        $('#err').textContent = `Generation failed:\n${e}`;
      }
    }
    inFlight = false;
    scheduleSave();
    pump();
  }
  // Moving the camera brings new squares into view.
  setInterval(() => { if (!inFlight && domain) pump(); }, 120);

  // --- stats and caption ---
  const fmtMs = (ms) => (ms >= 1000 ? `${(ms / 1000).toFixed(2)} s` : `${Math.round(ms)} ms`);
  const pct = (v) => `${(v * 100).toFixed(v < 0.1 ? 1 : 0)}%`;
  function showStats(d) {
    const h = d.header, c = h.continent, w = state.settings.world;
    const shown = renderer.rings.filter((r) => r.active && r.has);
    // Around the camera: the finest ring showing; overall: the ring covering the continent.
    const near = shown[0], all = renderer.rings[renderer.rings.length - 1];
    const a = near?.stats;
    if (!a) return;
    const tooTall = a.max_y > w.world_top;
    const last = shown[shown.length - 1];
    // The continent's peak: its simulation's highest cell, or higher ground the view has drawn.
    // Rock formations, cliffs and the other detail stand on the simulated ground, so on a
    // continent of towers like the Dolomites the blocks rise well above it.
    const peak = Math.max(c.max_y, ...shown.map((r) => r.stats.max_y));
    const rows = [
      ['Continent', `${c.n}² cells × ${c.cell} · ${h.rebuilt ? `${fmtMs(h.continentMs)}, ${c.regions_simulated} of ${h.regions.length} regions simulated, the rest cached` : 'cached'}`],
      ['View', `${shown.length} ring${shown.length === 1 ? '' : 's'} around the camera, ${renderer.ringSize}² columns each: ${near.stride === 1 ? `real blocks within ${renderer.ringSize / 2}` : `1 per ${near.stride}×${near.stride} blocks nearest (the camera is high)`}, out to 1 per ${last.stride}×${last.stride}`],
      ...(timing.square ? [['Last square', `${timing.square.w}² columns, 1 per ${timing.square.stride}×${timing.square.stride} · ${fmtMs(timing.ms)}, ${fmtMs(timing.roundTrip)} round trip`]] : []),
      ['Y around you', `${Math.floor(a.min_y)} – ${Math.ceil(a.max_y)}${tooTall ? ` (over world top ${w.world_top})` : ''}`, tooTall],
      ['Continent peak', `Y ${Math.round(peak)}`, peak > w.world_top],
      ['Mean slope', `${a.mean_slope_deg.toFixed(1)}° around you${all?.stats ? `, ${all.stats.mean_slope_deg.toFixed(1)}° overall` : ''}`, a.mean_slope_deg > 35],
      ['Water / partial', `${pct(a.water_fraction)} / ${pct(a.partial_fraction)} around you`],
      !state.settings.stages.rivers ? ['Rivers', 'off (Pipeline stages)'] : c.river_segments || !c.largest_catchment_km2
        ? ['Rivers', `${c.river_segments} segments${c.source_lakes ? `, ${c.source_lakes} starting at lakes` : ''}`]
        : ['Rivers', `none: the largest catchment drains ${c.largest_catchment_km2.toFixed(2)} km², and a river needs ${c.threshold_there_km2.toFixed(2)} km² there. For rivers, raise Rivers (under Water) or lower River threshold (Physics), or make the continent bigger`],
      ['Lakes', `${c.lakes_placed} of ${c.lakes_requested}${c.lakes_reduced ? `, ${c.lakes_reduced} of them made smaller to fit the ground` : ''}${c.lakes_placed < c.lakes_requested ? `; no room for the other ${c.lakes_requested - c.lakes_placed}` : ''}${c.river_lakes ? ` · ${c.river_lakes} along rivers` : ''} · ${c.lake_cells} lake cells`],
      ['Regions', `${h.regions.length} · ${c.biomes.map((b) => `${b.name} ${pct(b.share)}`).join(', ')}`],
      ['Textures', tex.jar ? `${tex.jar.split(/[\\/]/).pop()} (${tex.found}/${tex.total})` : 'fallback colours (no Minecraft jar found)'],
    ];
    // Red only for a real problem: land above the top of the world, which the game cuts off, or
    // slopes steeper than real mountains have. What simply came out otherwise than asked (lakes
    // made smaller to fit, no rivers on a dry continent) is said in plain words.
    // Set as text: biome names and the jar's path come from files.
    $('#stats').replaceChildren(...rows.flatMap(([k, v, bad]) => {
      const dt = document.createElement('dt'), dd = document.createElement('dd');
      dt.textContent = k;
      dd.textContent = v;
      if (bad) dd.className = 'bad';
      return [dt, dd];
    }));
  }
  /** The caption: a bold first line, then a sentence or two. Set as text, since the names in it
   * come from files (saved continents and species, presets other people made). */
  function setCaption(title, text) {
    const strong = document.createElement('strong');
    strong.textContent = title;
    $('#caption').replaceChildren(strong, text);
  }
  function showCaption() {
    if (treeLab.visible) {
      setCaption(`Tree lab · ${state.lab.working.name}`, 'Drag to turn, scroll to zoom. The figure is two blocks tall. Close the Tree lab section to go back to the terrain.');
      return;
    }
    if (state.world.open) {
      const h = worldHover;
      if (h) {
        setCaption(`${h.name}${h.cell[0] === 0 && h.cell[1] === 0 ? ' · spawn' : ''}`, `Seed ${h.seed} · ${(h.size / 1000).toFixed(1)} km across${h.landKm2 != null ? ` · ${Math.round(h.landKm2)} km² of land · peak Y ${Math.round(h.peakY)}` : ''}. Double-click to open it.`);
      } else {
        setCaption(`World · seed ${state.world.seed}`, 'Drag to move, scroll to zoom. Click a continent for its details, double-click to open it.');
      }
      return;
    }
    const name = state.continentName ?? 'Untitled continent';
    const ws = state.world.continent_scale;
    const scale = Math.abs(ws - 1) > 1e-6 ? ` Shown at the world's continent scale, ×${ws.toFixed(2)}.` : '';
    setCaption(`${name}${isDirty() ? ' · unsaved changes' : ''}`, `All of it is in the panel. Click the map or double-click the view to look somewhere.${scale}`);
  }

  // --- persistence ---
  let saveTimer = 0;
  function scheduleSave() {
    clearTimeout(saveTimer);
    saveTimer = setTimeout(() => invoke('save_state', { state: { settings: state.settings, view: state.view, included: state.included, selected: null, lab: state.lab, recipe: state.recipe, seeds: state.seeds, previous: state.previous, continentName: state.continentName, world: state.world } }).catch(() => {}), 800);
  }

  function refreshPalette() {
    panel.setLibrary({
      saved: userBiomes.map((u) => ({ name: u.name, recipe: !!u.continent, current: u.name === state.continentName })),
      // The blueprints: the terrain-only presets have no forest, ground or water of their own.
      builtins: schema.builtins.filter((b) => b.default).map((b) => ({ key: `builtin:${b.id}`, name: b.biome.name, group: b.group })),
    });
    showCaption();
  }

  // --- looking somewhere else (the view's detail follows) ---
  function moveDetail(x, z) {
    if (renderer.mode === 'walk') renderer.setMode('orbit');
    renderer.lookAt(x, z);
  }

  // --- the recipe and its permutations ---
  let rollTicket = 0;
  /** Shows the recipe's permutation for the seed: every ranged setting drawn by the core
   * (ContinentRecipe::roll, as sailing to a new continent will), then generated. A new size is
   * framed whole once it's in. */
  async function showPermutation({ morph = false, frame = false } = {}) {
    const ticket = ++rollTicket;
    const r = state.recipe;
    const recipe = { ...r, biome: { ...r.biome, name: state.continentName ?? r.biome.name } };
    const rolled = await invoke('roll_continent', { recipe, seed: state.settings.seed, scale: state.world.continent_scale, follow: state.world.heights_follow_scale });
    if (ticket !== rollTicket) return; // a newer change rolls instead
    // A continent scaled past 16k blocks is simulated on a coarser grid (at most 512 cells
    // across), so a big world scale can't take the machine down.
    const c = rolled.continent;
    if (c.size_blocks / c.cell_blocks > 512) c.cell_blocks = Math.ceil(c.size_blocks / 512 / 8) * 8;
    if (rolled.continent.size_blocks !== state.settings.continent.size_blocks) frame = true;
    Object.assign(state.settings, { continent: rolled.continent, world: rolled.world, palette: rolled.palette, regions: rolled.regions });
    if (frame) {
      framed = false;
      focus = null;
    }
    request({ morph, lod: true, cancel: true });
    panel.sync();
    showCaption();
    scheduleSave();
  }
  /** A setting's spec by its recipe key (`group.id`). */
  function specOf(key) {
    const [g, id] = key.split('.');
    return schema[g === 'inputs' ? 'biome' : g]?.find((x) => x.id === id);
  }
  /** Where a setting lives, by its recipe key: [the object holding it, its name]. */
  function slot(holder, key) {
    const [g, id] = key.split('.');
    const o = g === 'continent' ? holder.continent : g === 'world' ? holder.world : holder.biome?.[g];
    return [o, id];
  }
  /** A setting's value in the permutation shown. */
  function drawnValue(key) {
    const [o, id] = slot({ continent: state.settings.continent, world: state.settings.world, biome: state.settings.regions[0]?.biome }, key);
    return o?.[id];
  }
  /** What the ranged settings drew, for a note. */
  function drawnSummary() {
    return Object.keys(state.recipe.ranges).map((k) => {
      const spec = specOf(k), v = drawnValue(k);
      return spec && v != null ? `${spec.label} ${formatValue(spec, v)}` : null;
    }).filter(Boolean).join(' · ');
  }
  /** Shows the permutation of `seed` (remembering the one shown, for Previous). */
  function showSeed(seed) {
    state.seeds = [...state.seeds, state.settings.seed].slice(-20);
    state.settings.seed = seed >>> 0;
    showPermutation();
    return Object.keys(state.recipe.ranges).length
      ? `Seed ${state.settings.seed}. The ranged settings are drawn afresh; the recipe is unchanged.`
      : `Seed ${state.settings.seed}. No setting has a range yet, so only the seed differs: give some a range with the ↔ beside their sliders.`;
  }
  /** The continent as it is (recipe, seed and name), to put back later. */
  const snapshot = () => structuredClone({ recipe: state.recipe, seed: state.settings.seed, name: state.continentName, included: state.included });
  /** Puts a continent's recipe in place, showing the permutation of `seed`. */
  function useRecipe(c) {
    state.recipe = freshRecipe(c.recipe);
    state.settings.seed = c.seed >>> 0;
    state.continentName = c.name ?? null;
    if (c.included) state.included = [...c.included];
    state.seeds = [];
    refreshPalette();
    showPermutation({ frame: true });
  }
  function backFromAway() {
    if (!state.previous) return '';
    const st = state.previous;
    state.previous = null;
    useRecipe(st);
    return `Back to ${st.name ?? 'the continent you had open before'}.`;
  }
  function openContinent(name) {
    const p = userBiomes.find((u) => u.name === name);
    if (!p) return '';
    state.previous = snapshot();
    // Saved before continents kept their shape: the biome on the shape there is now.
    useRecipe({
      recipe: { biome: p.biome, continent: p.continent ?? state.settings.continent, world: p.world ?? state.settings.world, ranges: p.ranges ?? {} },
      seed: p.example?.seed ?? state.settings.seed,
      name: p.name,
      included: [`user:${p.name}`],
    });
    const n = Object.keys(p.ranges ?? {}).length;
    const ranged = n ? `, with ranges on ${n} setting${n === 1 ? '' : 's'}` : '';
    return p.continent
      ? `${name}${ranged}, on the permutation you saved it on (seed ${state.settings.seed}). What you had open is set aside: Back brings it back.`
      : `${name} was saved before continents kept their shape, so it is on the shape you had open. Save it to keep this shape with it. Back brings back what you had open.`;
  }
  function newContinent(key) {
    const e = entries().find((x) => x.key === key);
    if (!e) return '';
    state.previous = snapshot();
    // A built-in with a continent of its own starts on it; any other on the shape shown.
    const st = e.start;
    useRecipe({
      recipe: { biome: freshBiome(structuredClone(e.biome)), continent: st?.continent ?? state.settings.continent, world: st?.world ?? state.settings.world, ranges: st?.ranges ?? {} },
      seed: st?.seed ?? state.settings.seed, name: null, included: [key],
    });
    return st
      ? `A new continent from ${e.name}, on its own shape${Object.keys(st.ranges).length ? ' and ranges' : ''}. Tune it, then Save… to name and keep it. Back brings back what you had open.`
      : `A new continent of ${e.name}, on the shape you had open. Tune it, then Save… to name and keep it. Back brings back what you had open.`;
  }
  async function saveContinent(name) {
    name = (name ?? state.continentName ?? '').trim();
    if (!name) throw new Error('Give it a name first.');
    state.recipe.biome.name = name;
    // The recipe: shape and scale, biome, ranges. And the seed shown, so it opens on this
    // permutation again (not part of what it is).
    await invoke('save_preset', {
      name, biome: state.recipe.biome, notes: null, continent: state.recipe.continent, world: state.recipe.world, ranges: state.recipe.ranges,
      example: { seed: state.settings.seed, regions: [] },
    });
    state.continentName = name;
    state.included = [`user:${name}`];
    await refreshUserBiomes();
    panel.sync();
    scheduleSave();
    const n = Object.keys(state.recipe.ranges).length;
    return `Saved the recipe ${name}: its shape and scale, its biome${n ? `, ranges on ${n} setting${n === 1 ? '' : 's'}` : ''}. It opens on this permutation (seed ${state.settings.seed}).`;
  }

  // --- the tree lab: one species grown as exports grow it ---
  let labGrowing = false, labPending = false, labFrame = true;
  async function growLab() {
    if (!treeLab.visible) return;
    if (labGrowing) { labPending = true; return; }
    labGrowing = true;
    const l = state.lab;
    try {
      const trees = parseTrees(await invoke('grow_trees', {
        lab: { species: l.working, size: l.size, open: l.open, class: l.class, count: l.count, metersPerBlock: state.settings.world.meters_per_block },
      }));
      treeLab.setTrees(trees, l.working, labFrame);
      labFrame = false;
      showCaption();
      const hs = trees.map((t) => t.height + 1), rs = trees.map((t) => 2 * t.reach + 1);
      const span = (a) => (Math.min(...a) === Math.max(...a) ? `${a[0]}` : `${Math.min(...a)}–${Math.max(...a)}`);
      const mpb = state.settings.world.meters_per_block;
      panel.setLabInfo(`${trees.length === 1 ? 'This tree is' : `These ${trees.length} trees are`} ${span(hs)} blocks tall (${mpb === 1 ? 'a block is a metre' : `${mpb} m a block`}) and up to ${span(rs)} across, ${trees.reduce((n, t) => n + t.voxels, 0).toLocaleString()} blocks in all.`);
      $('#err').hidden = true;
    } catch (e) {
      $('#err').hidden = false;
      $('#err').textContent = `Growing the trees failed:\n${e}`;
    }
    labGrowing = false;
    if (labPending) { labPending = false; growLab(); }
  }
  function labStatus() {
    const l = state.lab;
    const saved = speciesDef(l.id);
    return {
      dirty: JSON.stringify(freshSpecies(saved)) !== JSON.stringify(l.working),
      mine: !builtinSpecies(l.id) && state.settings.species.some((sp) => sp.id === l.id),
      edited: !!builtinSpecies(l.id) && state.settings.species.some((sp) => sp.id === l.id),
    };
  }
  /** Species changed: the panel lists them again and the trees around the camera are planted again. */
  function speciesSaved() {
    panel.speciesChanged();
    panel.sync();
    scheduleSave();
    plantedKey = null;
    pump();
  }

  // --- reference photos: shrunk to JPEG on the way in, shown over the view or in a corner ---
  const refUrls = new Map();
  async function refreshRefs() {
    const names = await invoke('list_references').catch(() => []);
    for (const n of names) {
      if (!refUrls.has(n)) {
        const bytes = await invoke('reference_image', { name: n }).catch(() => null);
        if (bytes) refUrls.set(n, URL.createObjectURL(new Blob([bytes instanceof ArrayBuffer ? bytes : new Uint8Array(bytes)], { type: 'image/jpeg' })));
      }
    }
    if (state.view.refShown && !names.includes(state.view.refShown)) showRef(null);
    panel.setRefs(names.filter((n) => refUrls.has(n)).map((n) => ({ name: n, url: refUrls.get(n) })));
  }
  function showRef(name) {
    state.view.refShown = name;
    const img = $('#ref-overlay');
    img.hidden = !name || !refUrls.has(name);
    if (!img.hidden) img.src = refUrls.get(name);
    const beside = (state.view.refMode ?? 'over') === 'beside';
    img.classList.toggle('beside', beside);
    img.style.opacity = beside ? 1 : state.view.refOpacity ?? 0.5;
    scheduleSave();
  }
  async function shrink(file) {
    const bmp = await createImageBitmap(file);
    const k = Math.min(1, 1600 / Math.max(bmp.width, bmp.height));
    const c = new OffscreenCanvas(Math.round(bmp.width * k), Math.round(bmp.height * k));
    c.getContext('2d').drawImage(bmp, 0, 0, c.width, c.height);
    const blob = await c.convertToBlob({ type: 'image/jpeg', quality: 0.88 });
    return new Uint8Array(await blob.arrayBuffer());
  }

  // --- panel ---
  const showAbout = setUpAbout();
  const panel = buildPanel($('#panel'), schema, state, {
    showAbout,
    refAdd: async (files) => {
      let n = 0;
      for (const f of files) {
        try {
          const data = await shrink(f);
          await invoke('save_reference', { name: (f.name || 'photo').replace(/\.[^.]+$/, ''), data: Array.from(data) });
          n++;
        } catch (e) {
          return `Couldn't add ${f.name || 'that'}: ${e}`;
        }
      }
      await refreshRefs();
      return n ? `Added ${n} photo${n === 1 ? '' : 's'}. Click one to lay it over the view.` : '';
    },
    refDelete: async (name) => {
      await invoke('delete_reference', { name }).catch(() => {});
      URL.revokeObjectURL(refUrls.get(name));
      refUrls.delete(name);
      if (state.view.refViews?.[name]) delete state.view.refViews[name];
      if (state.view.refShown === name) showRef(null);
      await refreshRefs();
      return `Removed ${name}.`;
    },
    refShow: (name) => {
      const changed = name !== state.view.refShown;
      showRef(name);
      // A photo with a view kept for it takes the camera there.
      const kept = name && changed ? state.view.refViews?.[name] : null;
      if (kept) {
        renderer.setView(kept);
        state.view.fov = kept.fov;
        panel.sync();
      }
      refreshRefs();
    },
    refKeepView: () => {
      const name = state.view.refShown;
      if (!name) return 'Show a photo first (click it), then line the view up with it.';
      state.view.refViews = { ...(state.view.refViews ?? {}), [name]: renderer.getView() };
      scheduleSave();
      return 'Kept: showing this photo again brings the camera back here.';
    },
    fovChanged: () => { renderer.setFov(state.view.fov ?? 70); scheduleSave(); },
    timeChanged: () => { renderer.setTimeOfDay(state.view.time ?? 14); scheduleSave(); },
    changed: (morph) => request({ morph, lod: true, cancel: true }),
    // A recipe setting changed (the continent's or the scale's): the same permutation again.
    continentChanged: () => { showPermutation(); },
    worldSize: () => domain,
    viewChanged: () => {
      if (domain) renderer.configure(domain, ringSize());
      plantedKey = null;
      pump();
      scheduleSave();
    },
    exportPreview: (size) => { exportPreviewSize = size; },
    exportWorld: async ({ name, size, creative }) => {
      const [x0, z0, x1] = exportSquare(size);
      // The permutation shown, as generated.
      return invoke('export_world', { settings: state.settings, request: { name, x0, z0, size: x1 - x0, creative, continent: state.continentName ?? null } });
    },
    floraToggled: () => {
      renderer.setFloraVisible(state.view.showFlora);
      scheduleSave();
      plantedKey = null;
      if (state.view.showFlora) pump();
    },
    recentre: () => {
      if (!focus) return;
      renderer.setMode('orbit');
      renderer.frameClose(focus[0], focus[1]);
    },
    allSpecies,
    labOpen: (on) => {
      $('#viewport').classList.toggle('lab', on);
      $('#gl').hidden = on;
      if (on) renderer.pause(); else renderer.resume();
      treeLab.show(on);
      showCaption();
      if (on) growLab();
    },
    labPick: (id) => {
      if (!speciesDef(id)) return;
      state.lab.id = id;
      state.lab.working = freshSpecies(speciesDef(id));
      labFrame = true;
      panel.sync();
      scheduleSave();
      growLab();
    },
    labChanged: (regrow) => {
      panel.sync();
      scheduleSave();
      if (regrow) growLab();
    },
    labFoliage: () => { treeLab.setFoliage(state.lab.foliage); scheduleSave(); },
    labStatus,
    labSave: () => {
      const l = state.lab;
      const sp = freshSpecies({ ...l.working, id: l.id });
      state.settings.species = [...state.settings.species.filter((s) => s.id !== l.id), sp];
      speciesSaved();
      return builtinSpecies(l.id)
        ? `Saved. Every biome that plants ${sp.name} grows it like this now; "Back to the built-in species" undoes it.`
        : `Saved ${sp.name}. Biomes that plant it grow it like this now.`;
    },
    labSaveAs: (name) => {
      const l = state.lab;
      const base = name.toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '') || 'tree';
      let id = base;
      for (let n = 2; speciesDef(id); n++) id = `${base}_${n}`;
      const sp = freshSpecies({ ...l.working, id, name });
      state.settings.species = [...state.settings.species, sp];
      l.id = id;
      l.working = freshSpecies(sp);
      speciesSaved();
      return `Saved ${name} as a species of your own. Give it a share under Forest to plant it.`;
    },
    labRevert: () => {
      state.lab.working = freshSpecies(speciesDef(state.lab.id));
      panel.sync();
      scheduleSave();
      growLab();
      return 'Back to the species as saved.';
    },
    labDelete: () => {
      const l = state.lab;
      const st = labStatus();
      const name = l.working.name;
      state.settings.species = state.settings.species.filter((sp) => sp.id !== l.id);
      if (st.mine) {
        l.id = firstSpecies.id;
        labFrame = true;
      }
      l.working = freshSpecies(speciesDef(l.id));
      speciesSaved();
      growLab();
      return st.mine ? `Deleted ${name}. Biomes that planted it plant only their other species now.` : `${name} is the built-in species again.`;
    },
    getRange: (key) => state.recipe.ranges[key],
    setRange: (key, r) => {
      if (r) state.recipe.ranges[key] = r;
      else {
        // Back to one value: the one this permutation drew, so the view stays as it is.
        delete state.recipe.ranges[key];
        const [o, id] = slot(state.recipe, key);
        const v = drawnValue(key);
        if (o && v != null) o[id] = v;
      }
      showPermutation({ morph: true });
    },
    drawnValue,
    reroll: () => showSeed((Math.random() * 2 ** 32) >>> 0),
    setSeed: (seed) => showSeed(seed),
    previousSeed: () => {
      if (!state.seeds.length) return '';
      state.settings.seed = state.seeds.pop() >>> 0;
      showPermutation();
      return `Back to seed ${state.settings.seed}.`;
    },
    permutation: () => ({ seed: state.settings.seed, canGoBack: state.seeds.length > 0, drawn: drawnSummary() }),
    backFromAway,
    openContinent,
    newContinent,
    saveContinent,
    // The saved continent that saving under `name` (null: the open continent's) would write over,
    // other than the open one saved under its own name: { name, other }, or null.
    continentReplaced: async (name) => {
      name = (name ?? state.continentName ?? '').trim();
      if (!name) return null;
      const other = await invoke('preset_taken', { name });
      return other != null && !(other === name && name === state.continentName) ? { name, other } : null;
    },
    deleteContinent: (name) => {
      invoke('delete_preset', { name }).then(async () => {
        if (state.continentName === name) state.continentName = null;
        await refreshUserBiomes();
        panel.sync();
        scheduleSave();
      });
      return `Deleted ${name}.${state.continentName === name ? ' What is open stays open, unsaved.' : ''}`;
    },
    continentStatus: () => ({ name: state.continentName, dirty: isDirty() }),
    recipe: () => state.recipe,
    continentBiome: () => state.recipe.biome,
    // The continent's land, lowest to highest (Y), which its tree height curve runs across.
    continentLand: () => regions()[0]?.land,
    editContinent: () => state.recipe.biome,
    // The recipe's biome changed: the same permutation again, easing into its new ground.
    biomeChanged: () => { showPermutation({ morph: true }); },
    awayLabel: () => (state.previous ? `Back to ${state.previous.name ?? 'the continent you had open before'}` : null),
  });
  async function refreshUserBiomes() {
    userBiomes = await invoke('list_presets').catch(() => []);
    refreshPalette();
  }
  panel.sync();
  refreshRefs().then(() => showRef(state.view.refShown ?? null));
  panel.setSubtitle(`terrain-core ${schema.engineVersion} · ${tex.jar ? 'textures from your Minecraft jar' : 'no Minecraft jar found, using flat colours'}`);
  const mcInfo = await invoke('minecraft_info').catch(() => ({ found: false }));
  panel.setMinecraft(mcInfo, `Terrain World ${state.settings.seed}`);
  listen('export-progress', (e) => panel.setExportProgress(e.payload.done, e.payload.total));
  // Sessions from before continents had names: the saved continent in use, if it is one.
  if (saved && !('continentName' in saved)) {
    const key = state.included.length === 1 ? state.included[0] : '';
    const name = key.startsWith('user:') ? key.slice(5) : null;
    if (name && userBiomes.length === 0) await refreshUserBiomes();
    if (name && userBiomes.some((u) => u.name === name)) {
      state.continentName = name;
    }
  }
  await refreshUserBiomes();
  showCaption();

  // --- the map: a click looks there ---
  const minimap = new Minimap($('#minimap'), {
    pick: (fx, fz) => {
      if (!domain) return;
      if (renderer.mode === 'walk') renderer.setMode('orbit');
      moveDetail(fx * domain, fz * domain);
    },
    moveDetail: (fx, fz) => {
      if (!domain) return;
      if (renderer.mode === 'walk') renderer.setMode('orbit');
      moveDetail(fx * domain, fz * domain);
    },
  });
  window.__tuner.minimap = minimap;
  window.__tuner.regions = () => regions().map((r, k) => ({ ...r, name: regionBiome(k)?.name }));
  window.__tuner.moveDetail = moveDetail;
  window.__tuner.request = request;
  renderer.onPick = (p) => moveDetail(p.x, p.z);
  // The map shows relief or regions.
  minimap.setShowBiomes(state.view.mapBiomes !== false);
  function syncMapMode() {
    $('#mapmode').hidden = false;
    $('#mapmode').querySelectorAll('button').forEach((b) => b.setAttribute('aria-pressed', String((b.dataset.v === 'biomes') === state.view.mapBiomes)));
  }
  $('#mapmode').addEventListener('click', (e) => {
    const v = e.target.dataset?.v;
    if (!v) return;
    state.view.mapBiomes = v === 'biomes';
    minimap.setShowBiomes(state.view.mapBiomes);
    syncMapMode();
    scheduleSave();
  });
  syncMapMode();
  (function drawMinimap() {
    if (lastHeader && domain) {
      const [cx, cz] = viewCentre();
      const cam = { x: cx, z: cz };
      minimap.draw(domain, renderer.blocks()?.rect() ?? null, cam, exportPreviewSize ? exportSquare(exportPreviewSize) : null);
    }
    requestAnimationFrame(drawMinimap);
  })();

  // --- viewport buttons ---
  const setPressed = (sel, on) => $(sel).setAttribute('aria-pressed', String(on));
  renderer.onModeChange = (mode) => {
    setPressed('#btn-orbit', mode === 'orbit');
    setPressed('#btn-walk', mode === 'walk');
    $('#walk-help').hidden = mode !== 'walk';
  };
  $('#btn-orbit').addEventListener('click', () => renderer.setMode('orbit'));
  $('#btn-walk').addEventListener('click', () => renderer.setMode('walk'));
  $('#btn-grid').addEventListener('click', () => {
    const on = $('#btn-grid').getAttribute('aria-pressed') !== 'true';
    setPressed('#btn-grid', on);
    renderer.setGrid(on);
  });
  $('#btn-continent').addEventListener('click', () => { renderer.setMode('orbit'); renderer.frameContinent(); });

  // --- the world view: the world's continents on a map (world.js) ---
  // The continent view is behind: a change made in the world (its scale) waits for it.
  let continentStale = false;
  /** The saved continents the world holds, in the order the backend has them. */
  let worldPool = [];
  // What a saved continent is like, for the game's Customize: its notes, or the blurb of the
  // built-in it was saved from.
  const blurbOf = (u) => u.notes?.trim() || schema.builtins.find((b) => b.biome.name === u.name)?.blurb || undefined;
  const poolOf = () => userBiomes
    .filter((u) => u.continent && !state.world.off.includes(u.name))
    .map((u) => ({
      name: u.name,
      recipe: { biome: freshBiome(structuredClone(u.biome)), continent: u.continent, world: u.world ?? schema.defaults.world, ranges: u.ranges ?? {} },
      weight: state.world.rates?.[u.name] ?? 1,
      description: blurbOf(u),
    }));
  const worldView = new WorldView($('#world'), {
    name: (k) => worldPool[k]?.name ?? '?',
    onSelect: (info) => worldPanel.pick(info),
    onOpen: (info) => openFromWorld(info),
    onHover: (info) => { worldHover = info; showCaption(); },
    onStatus: () => {
      worldPanel.status(worldView.status());
      state.world.view = { ...worldView.view };
      scheduleSave();
    },
  });
  window.__tuner.world = worldView;
  /** The world's rules (terrain_core::WorldRules) as the World panel has them: every one of its sliders. */
  const worldRules = () => Object.fromEntries(schema.worldgen.map((p) => [p.id, state.world[p.id]]));
  const worldPanel = buildWorldPanel($('#world-panel'), schema, {
    world: () => state.world,
    saved: () => userBiomes.filter((u) => u.continent).map((u) => ({ name: u.name })),
    changed: (what) => {
      if (what === 'continent_scale' || what === 'heights_follow_scale') { continentStale = true; worldPanel.syncScale(); }
      setWorld();
      scheduleSave();
      showCaption();
    },
    open: (info) => openFromWorld(info),
    // The world's continents and the species of your own (the Tree lab's), which they plant in the
    // game as in the 3D view and exports. Returns how many of each went.
    toGame: async () => {
      const pool = poolOf();
      await invoke('world_to_minecraft', { rules: worldRules(), recipes: pool, species: state.settings.species });
      return { continents: pool.length, species: state.settings.species.length };
    },
    back: () => setWorldMode(false),
    home: () => worldView.home(),
  });
  async function setWorld() {
    worldPool = poolOf();
    const r = await worldView.setWorld({ seed: state.world.seed >>> 0, rules: worldRules(), pool: worldPool });
    worldPanel.travel(r);
  }
  async function setWorldMode(on) {
    state.world.open = on;
    $('#viewport').classList.toggle('world', on);
    $('#gl').hidden = on;
    $('#world').hidden = !on;
    $('#panel').hidden = on;
    $('#world-panel').hidden = !on;
    setPressed('#btn-world', on);
    worldHover = null;
    if (on) {
      renderer.pause();
      worldPanel.sync();
      await setWorld();
      if (state.world.view) worldView.view = { ...state.world.view };
      worldView.setActive(true);
      if (!state.world.view) worldView.home();
    } else {
      worldView.setActive(false);
      invoke('world_cancel').catch(() => {});
      renderer.resume();
      if (continentStale) {
        continentStale = false;
        showPermutation({ frame: true });
      }
    }
    showCaption();
    scheduleSave();
  }
  /** Opens a continent picked on the map in the continent view: its saved recipe, on the
   * cell's seed, at the world's scale. Back brings back what was open. */
  function openFromWorld(info) {
    const entry = worldPool[info.recipe];
    const p = entry && userBiomes.find((u) => u.name === entry.name);
    if (!p) return;
    state.previous = snapshot();
    continentStale = false;
    useRecipe({
      recipe: { biome: p.biome, continent: p.continent, world: p.world ?? state.settings.world, ranges: p.ranges ?? {} },
      seed: info.seed,
      name: p.name,
      included: [`user:${p.name}`],
    });
    setWorldMode(false);
    panel.sync();
  }
  $('#btn-world').addEventListener('click', () => setWorldMode(!state.world.open));
  $('#btn-detail').addEventListener('click', () => { renderer.setMode('orbit'); renderer.frameClose(); });

  if (state.world.open) {
    continentStale = true;
    setWorldMode(true);
  } else {
    showPermutation();
  }
}

/** Fades the splash out (style.css) once the app is ready or has failed to start, and takes it
 * away once it has. One already gone by itself, after its own timeout, is just taken away. */
function hideSplash() {
  const splash = $('#splash');
  if (!splash) return;
  if (getComputedStyle(splash).visibility === 'hidden') {
    splash.remove();
    return;
  }
  splash.addEventListener('animationend', () => splash.remove(), { once: true });
  splash.classList.add('gone');
}

boot().catch((e) => {
  $('#err').hidden = false;
  $('#err').textContent = `Startup failed:\n${e?.stack ?? e}`;
}).finally(hideSplash);
