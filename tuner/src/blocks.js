// Minecraft block models, read as the game reads them (blockstate → variants or multipart →
// models with parents → elements) and baked into quads: the mod's own from its resources in
// this repository, vanilla ones (and every texture they use) from the player's own jar, both
// through the backend (game_assets) in batches.
import * as THREE from 'three';
import { invoke } from '@tauri-apps/api/core';

// Texture layers are this many pixels square; 16-pixel textures are scaled up.
const TEX = 32;
const MAX_LAYERS = 512;
// Properties a block state leaves out take their defaults.
const DEFAULTS = { axis: 'y', waterlogged: 'false', half: 'lower' };

/** "ns:path" (no namespace: minecraft) → [ns, path]. */
function split(id) {
  const i = id.indexOf(':');
  return i < 0 ? ['minecraft', id] : [id.slice(0, i), id.slice(i + 1)];
}

/** A small, stable hash of integers, for picking random variants by position (as the game does). */
/** A model's texture entry: a name, or (in newer models) an object naming its sprite. */
function sprite(v) {
  return typeof v === 'string' ? v : typeof v?.sprite === 'string' ? v.sprite : null;
}

export function hash3(x, y, z) {
  let h = (x * 3129871) ^ (z * 116129781) ^ y;
  h = h * h * 42317861 + h * 11;
  return ((h >>> 16) & 0xffff) / 65536;
}

const DIRS = {
  down: [0, -1, 0], up: [0, 1, 0], north: [0, 0, -1], south: [0, 0, 1], west: [-1, 0, 0], east: [1, 0, 0],
};

// The corners of a face in the game's order (FaceInfo), given the element's min and max.
function corners(dir, a, b) {
  switch (dir) {
    case 'down': return [[a[0], a[1], b[2]], [a[0], a[1], a[2]], [b[0], a[1], a[2]], [b[0], a[1], b[2]]];
    case 'up': return [[a[0], b[1], a[2]], [a[0], b[1], b[2]], [b[0], b[1], b[2]], [b[0], b[1], a[2]]];
    case 'north': return [[b[0], b[1], a[2]], [b[0], a[1], a[2]], [a[0], a[1], a[2]], [a[0], b[1], a[2]]];
    case 'south': return [[a[0], b[1], b[2]], [a[0], a[1], b[2]], [b[0], a[1], b[2]], [b[0], b[1], b[2]]];
    case 'west': return [[a[0], b[1], a[2]], [a[0], a[1], a[2]], [a[0], a[1], b[2]], [a[0], b[1], b[2]]];
    default: return [[b[0], b[1], b[2]], [b[0], a[1], b[2]], [b[0], a[1], a[2]], [b[0], b[1], a[2]]]; // east
  }
}

// A face's UVs when the model doesn't give them: from the element's position, as the game does.
function defaultUv(dir, a, b) {
  switch (dir) {
    case 'down': return [a[0], 16 - b[2], b[0], 16 - a[2]];
    case 'up': return [a[0], a[2], b[0], b[2]];
    case 'north': return [16 - b[0], 16 - b[1], 16 - a[0], 16 - a[1]];
    case 'south': return [a[0], 16 - b[1], b[0], 16 - a[1]];
    case 'west': return [a[2], 16 - b[1], b[2], 16 - a[1]];
    default: return [16 - b[2], 16 - b[1], 16 - a[2], 16 - a[1]]; // east
  }
}

function rotateAxis(p, o, axis, deg) {
  const r = (deg * Math.PI) / 180, c = Math.cos(r), s = Math.sin(r);
  const x = p[0] - o[0], y = p[1] - o[1], z = p[2] - o[2];
  if (axis === 'x') return [o[0] + x, o[1] + y * c - z * s, o[2] + y * s + z * c];
  if (axis === 'y') return [o[0] + x * c + z * s, o[1] + y, o[2] - x * s + z * c];
  return [o[0] + x * c - y * s, o[1] + x * s + y * c, o[2] + z];
}

// An element's rotation: an axis and angle (with "rescale" stretching the other two so the
// face still spans the block), or angles about x, then y, then z (26.x).
function rotateElement(p, rot) {
  if (!rot) return p;
  const o = rot.origin ?? [8, 8, 8];
  if (rot.axis) {
    let q = rotateAxis(p, o, rot.axis, rot.angle ?? 0);
    if (rot.rescale) {
      const k = 1 / Math.cos((Math.abs(rot.angle) * Math.PI) / 180);
      q = q.map((v, i) => (['x', 'y', 'z'][i] === rot.axis ? v : o[i] + (v - o[i]) * k));
    }
    return q;
  }
  let q = p;
  if (rot.x) q = rotateAxis(q, o, 'x', rot.x);
  if (rot.y) q = rotateAxis(q, o, 'y', rot.y);
  if (rot.z) q = rotateAxis(q, o, 'z', rot.z);
  return q;
}

// A blockstate variant's rotation (multiples of 90°, x then y) about the block's centre: y
// turns clockwise seen from above, as in the game.
function rotateVariant(p, x, y) {
  let q = p;
  for (let i = 0; i < ((x / 90) & 3); i++) q = [q[0], 16 - q[2], q[1]];
  for (let i = 0; i < ((y / 90) & 3); i++) q = [16 - q[2], q[1], q[0]];
  return q;
}

/** Parses a palette entry "name|k=v,k=v" into { name, props }. */
export function parseState(s) {
  const [name, props = ''] = s.split('|');
  const out = {};
  for (const kv of props.split(',')) {
    if (!kv) continue;
    const [k, v] = kv.split('=');
    out[k] = v;
  }
  return { name, props: out };
}

function matches(when, props) {
  if (!when) return true;
  if (when.OR) return when.OR.some((w) => matches(w, props));
  if (when.AND) return when.AND.every((w) => matches(w, props));
  return Object.entries(when).every(([k, v]) => String(v).split('|').includes(props[k] ?? DEFAULTS[k] ?? 'false'));
}

function pick(options, seed) {
  if (!Array.isArray(options)) return options;
  const total = options.reduce((t, o) => t + (o.weight ?? 1), 0);
  let r = seed * total;
  for (const o of options) {
    r -= o.weight ?? 1;
    if (r < 0) return o;
  }
  return options[options.length - 1];
}

/**
 * The block models for a set of block states, baked into quads (block units, 0–1 across the
 * block, though leaves reach past it), with their textures in one texture array.
 */
export class BlockModels {
  constructor() {
    this.states = new Map();
    this.models = new Map();
    this.layerOf = new Map();
    this.bakes = new Map();
    // Loads run one after another: one that started later would otherwise see a block state
    // as loaded while its models and textures were still on their way, and bake it empty.
    this.loading = Promise.resolve();
    this.data = new Uint8Array(TEX * TEX * 4 * MAX_LAYERS);
    this.count = 0;
    this.texture = new THREE.DataArrayTexture(this.data, TEX, TEX, MAX_LAYERS);
    this.texture.magFilter = THREE.NearestFilter;
    this.texture.minFilter = THREE.LinearMipmapLinearFilter;
    this.texture.generateMipmaps = true;
    this.texture.colorSpace = THREE.NoColorSpace;
  }

  /** Game files by path ("assets/<ns>/..."), in one batch: path → bytes. */
  async files(paths) {
    if (!paths.length) return {};
    return invoke('game_assets', { paths }).catch(() => ({}));
  }

  /** Loads everything the palette's block states need: blockstates, models, textures. */
  prepare(palette) {
    const run = this.loading.then(() => this.load(palette));
    this.loading = run.catch(() => {});
    return run;
  }

  async load(palette) {
    const asset = (kind, id, ext) => { const [ns, path] = split(id); return `assets/${ns}/${kind}/${path}.${ext}`; };
    const parse = (bytes) => (bytes ? JSON.parse(new TextDecoder().decode(new Uint8Array(bytes))) : null);
    const names = [...new Set(palette.map((st) => parseState(st).name))].filter((n) => !this.states.has(n));
    const got = await this.files(names.map((n) => asset('blockstates', n, 'json')));
    for (const n of names) this.states.set(n, parse(got[asset('blockstates', n, 'json')]));
    // Models, and their parents, in rounds.
    let want = new Set();
    for (const n of names) {
      const st = this.states.get(n);
      if (!st) continue;
      const all = st.variants ? Object.values(st.variants) : (st.multipart ?? []).map((p) => p.apply);
      for (const v of all) for (const o of [v].flat()) if (o?.model) want.add(o.model);
    }
    while (want.size) {
      const ids = [...want].filter((id) => !this.models.has(id));
      const files = await this.files(ids.map((id) => asset('models', id, 'json')));
      want = new Set();
      for (const id of ids) {
        const m = parse(files[asset('models', id, 'json')]);
        this.models.set(id, m);
        if (m?.parent && !this.models.has(m.parent)) want.add(m.parent);
      }
    }
    // Textures.
    const textures = new Set();
    for (const [id] of this.models) {
      const r = this.resolve(id);
      for (const v of Object.values(r?.textures ?? {})) {
        const t = sprite(v);
        if (t && !t.startsWith('#')) textures.add(t);
      }
    }
    const ids = [...textures].filter((t) => !this.layerOf.has(t));
    const files = await this.files(ids.map((t) => asset('textures', t, 'png')));
    await this.loadTextures(ids.map((t) => [t, files[asset('textures', t, 'png')]]));
  }

  async loadTextures(list) {
    const c = new OffscreenCanvas(TEX, TEX);
    const g = c.getContext('2d', { willReadFrequently: true });
    g.imageSmoothingEnabled = false;
    for (const [id, bytes] of list) {
      if (this.count >= MAX_LAYERS) break;
      const layer = this.count++;
      this.layerOf.set(id, layer);
      g.clearRect(0, 0, TEX, TEX);
      if (bytes) {
        const bmp = await createImageBitmap(new Blob([new Uint8Array(bytes)], { type: 'image/png' }));
        // Animated textures are strips of square frames: the first is enough.
        g.drawImage(bmp, 0, 0, bmp.width, Math.min(bmp.width, bmp.height), 0, 0, TEX, TEX);
      } else {
        g.fillStyle = '#ff00ff';
        g.fillRect(0, 0, TEX, TEX);
      }
      const px = g.getImageData(0, 0, TEX, TEX).data;
      // See-through pixels take the colour of the rest, so smaller (mipmapped) copies of a
      // leaf texture keep its colour instead of darkening toward the empty pixels'.
      let r = 0, gr = 0, b = 0, n = 0;
      for (let i = 0; i < px.length; i += 4) if (px[i + 3] > 127) { r += px[i]; gr += px[i + 1]; b += px[i + 2]; n++; }
      if (n) for (let i = 0; i < px.length; i += 4) if (px[i + 3] <= 127) { px[i] = r / n; px[i + 1] = gr / n; px[i + 2] = b / n; }
      this.data.set(px, layer * TEX * TEX * 4);
    }
    this.texture.needsUpdate = true;
  }

  /** A model with its parents' textures and elements folded in. */
  resolve(id) {
    const chain = [];
    for (let m = this.models.get(id), n = 0; m && n < 16; m = this.models.get(m.parent), n++) chain.push(m);
    if (!chain.length) return null;
    const textures = {};
    let elements = null;
    for (let i = chain.length - 1; i >= 0; i--) Object.assign(textures, chain[i].textures ?? {});
    for (const m of chain) {
      if (m.elements) { elements = m.elements; break; }
    }
    return { textures, elements: elements ?? [] };
  }

  texture_(textures, ref) {
    const t = this.textureId(textures, ref);
    return t ? this.layerOf.get(t) ?? -1 : -1;
  }

  /** The texture a face's reference names, through the model's #variables. */
  textureId(textures, ref) {
    let t = sprite(ref);
    for (let i = 0; i < 10 && t?.startsWith('#'); i++) t = sprite(textures[t.slice(1)]);
    return t?.startsWith('#') ? null : t ?? null;
  }

  /** The quads of one model, turned by a blockstate variant (cached). */
  bakeModel(id, x = 0, y = 0) {
    const key = `${id}|${x}|${y}`;
    let quads = this.bakes.get(key);
    if (quads) return quads;
    quads = [];
    const m = this.resolve(id);
    // Kept only when everything it needs is in (a model or texture still loading would leave
    // it empty for good).
    let complete = !!m;
    for (const el of m?.elements ?? []) {
      const a = el.from, b = el.to;
      for (const [dir, f] of Object.entries(el.faces ?? {})) {
        const layer = this.texture_(m.textures, f.texture);
        if (layer < 0) {
          // A texture named but not loaded yet: bake again later.
          if (this.textureId(m.textures, f.texture)) complete = false;
          continue;
        }
        const uv = f.uv ?? defaultUv(dir, a, b);
        const rot = ((f.rotation ?? 0) / 90) & 3;
        const ps = corners(dir, a, b).map((p) => rotateVariant(rotateElement(p, el.rotation), x, y).map((v) => v / 16));
        const uvs = [];
        for (let i = 0; i < 4; i++) {
          const k = (i + rot) & 3;
          uvs.push((k === 0 || k === 1 ? uv[0] : uv[2]) / 16, (k === 0 || k === 3 ? uv[1] : uv[3]) / 16);
        }
        // The face's normal, from its corners (after every rotation).
        const e1 = ps[1].map((v, i) => v - ps[0][i]), e2 = ps[3].map((v, i) => v - ps[0][i]);
        const n = [e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]];
        const len = Math.hypot(...n) || 1;
        const cull = f.cullface ? rotateVariant(DIRS[f.cullface].map((v) => v * 8 + 8), x, y).map((v) => Math.round((v - 8) / 8)) : null;
        quads.push({ ps, uvs, layer, tint: f.tintindex != null && f.tintindex >= 0, n: n.map((v) => v / len), cull });
      }
    }
    if (complete) this.bakes.set(key, quads);
    return quads;
  }

  /** The quads of a block state (a palette entry), with random variants picked by `seed` (0–1). */
  bake(entry, seed = 0) {
    const { name, props } = parseState(entry);
    const st = this.states.get(name);
    if (!st) return [];
    const parts = [];
    if (st.variants) {
      const key = Object.keys(st.variants).find((k) => k === '' || k.split(',').every((kv) => {
        const [p, v] = kv.split('=');
        return (props[p] ?? DEFAULTS[p]) === v;
      }));
      if (key != null) parts.push(pick(st.variants[key], seed));
    } else {
      for (const part of st.multipart ?? []) if (matches(part.when, props)) parts.push(pick(part.apply, seed));
    }
    return parts.flatMap((v) => (v?.model ? this.bakeModel(v.model, v.x ?? 0, v.y ?? 0) : []));
  }

  /** How many random variants a block state has (1 for multipart or a single model). */
  variants(entry) {
    const { name, props } = parseState(entry);
    const st = this.states.get(name);
    if (!st?.variants) return 1;
    const key = Object.keys(st.variants).find((k) => k === '' || k.split(',').every((kv) => {
      const [p, v] = kv.split('=');
      return (props[p] ?? DEFAULTS[p]) === v;
    }));
    const v = key != null ? st.variants[key] : null;
    return Array.isArray(v) ? v.length : 1;
  }
}
