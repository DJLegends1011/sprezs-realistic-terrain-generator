// Trees and ground plants where real blocks are drawn, built from the game's own block models
// (see blocks.js) as an export places them: each distinct grown tree baked once and drawn
// wherever one stands (turned, mirrored and toned as in the export), whole near the camera and
// as leaf cubes further out; plants (and fallen logs) near the camera, each lowered onto the
// smooth ground under it as the mod lowers them.
import * as THREE from 'three';
import { ATMOSPHERE } from './atmosphere.js';
import { BlockModels, hash3, parseState } from './blocks.js';
import { SHADOWS } from './shadows.js';

// Trees within this many blocks are drawn whole; further out (to the edge of the planted
// square), as cubes of leaves on their trunks.
const NEAR = 96;
// Ground plants and fallen logs within this many blocks.
const PLANT_RANGE = 80;
// The mod's foliage tones (TerrainToolClient.TONE_COLOURS), as tints.
const TONES = [[255, 255, 255], [228, 236, 214], [244, 234, 198], [210, 218, 200]].map((c) => c.map((v) => v / 255));
// Foliage the game colours by biome (vanilla jungle leaves, grey in their texture): a warm
// biome's foliage green.
const BIOME_TINTED = /jungle_foliage/;
const FOLIAGE_GREEN = [0.42, 0.75, 0.22];
const WATER_DROP = 0.11;

const VS = /* glsl */ `
precision highp float;
attribute vec4 info;
attribute vec3 iPos;
attribute vec2 iTurn;
attribute vec3 iColor;
attribute vec4 iGround;
uniform float uTime;
uniform float uPlant;
varying vec3 vUvL;
varying vec3 vTintCol;
varying vec3 vN;
varying vec3 vPos;
varying float vDist;
varying float vLeafy;
varying float vAO;
vec2 turn(vec2 v, float k) {
  if (k < 0.5) return v;
  if (k < 1.5) return vec2(-v.y, v.x);
  if (k < 2.5) return -v;
  return vec2(v.y, -v.x);
}
void main() {
  float layer = info.x, tint = info.y, leafy = info.z, ao = info.w / 255.0;
  vec3 p = position, n = normal;
  // Turned and mirrored about the middle of the trunk's (or plant's) block.
  p.xz -= 0.5;
  if (iTurn.y < 0.0) { p.x = -p.x; n.x = -n.x; }
  p.xz = turn(p.xz, iTurn.x);
  n.xz = turn(n.xz, iTurn.x);
  p.xz += 0.5;
  vec3 w = iPos + p;
  if (uPlant > 0.5) {
    // Plants stand on the smooth ground: each point lowered to the surface under it.
    vec2 f = clamp(p.xz, 0.0, 1.0);
    w.y += mix(mix(iGround.x, iGround.y, f.x), mix(iGround.z, iGround.w, f.x), f.y);
  }
  // Leaves and plants move a little in the wind, plants more toward their tips.
  if (leafy > 0.5) {
    float k = uPlant > 0.5 ? clamp(fract(p.y - 0.001), 0.0, 1.0) * 0.08 : 0.035;
    w.xz += k * vec2(sin(uTime * 1.6 + w.x * 0.35 + w.z * 0.2), cos(uTime * 1.3 + w.z * 0.3 + w.x * 0.15));
  }
  vUvL = vec3(uv, layer);
  vTintCol = tint > 0.5 ? iColor : vec3(1.0);
  vN = n;
  vLeafy = leafy;
  vAO = ao;
  vPos = w;
  vec4 mv = modelViewMatrix * vec4(w, 1.0);
  vDist = -mv.z;
  gl_Position = projectionMatrix * mv;
}
`;

const FS = /* glsl */ `
precision highp float;
precision highp sampler2DArray;
uniform sampler2DArray uFlora;
uniform sampler2D uAux;
uniform vec2 uAuxOrigin;
uniform float uAuxW;
varying vec3 vUvL;
varying vec3 vTintCol;
varying vec3 vN;
varying vec3 vPos;
varying float vDist;
varying float vLeafy;
varying float vAO;
${ATMOSPHERE}
${SHADOWS}
void main() {
  vec4 t = texture(uFlora, vUvL);
  // Smaller copies of a cut-out texture average its holes in, so far off leaves would fade
  // away: the further down the mipmaps, the more of its coverage counts.
  vec2 dx = dFdx(vUvL.xy * 32.0), dy = dFdy(vUvL.xy * 32.0);
  float lod = max(0.0, 0.5 * log2(max(dot(dx, dx), dot(dy, dy))));
  if (t.a * (1.0 + 0.7 * lod) < 0.5) discard;
  vec3 albedo = toLinear(t.rgb * vTintCol);
  vec3 n = normalize(gl_FrontFacing ? vN : -vN);
  // The terrain's shadow where this stands (a hill between it and the sun).
  vec2 q = (vPos.xz - uAuxOrigin);
  float shade = q.x >= 0.0 && q.y >= 0.0 && q.x < uAuxW && q.y < uAuxW ? texelFetch(uAux, ivec2(q), 0).g : 0.0;
  // And the shade of other trees and of its own crown.
  float sunlit = (1.0 - 0.9 * shade) * sunShadow(vPos, n);
  vec3 col;
  if (vLeafy > 0.5) {
    // Leaves and grass: soft light through them, darker inside a crown; some of the sun gets
    // through the leaves above even in their shade, and against the sun they glow.
    float ndl = 0.55 + 0.45 * max(dot(n, uSun), 0.0);
    vec3 sky = mix((uHorizon + uHorizonSun) * 0.28, uZenith * 1.1, 0.75);
    float against = pow(max(dot(normalize(vPos - cameraPosition), uSun), 0.0), 6.0);
    float sun = ndl * sunlit + 0.1 + 0.9 * against * sunlit;
    col = albedo * (uSunColor * sun * vAO + sky * 0.55 * vAO);
  } else {
    col = lightOf(albedo, n, sunlit, vAO);
  }
  gl_FragColor = vec4(hazeOf(col, vPos), 1.0);
}
`;

// Depth only, as the sun sees it: the cut-out texture's holes let light through.
const SHADOW_FS = /* glsl */ `
precision highp float;
precision highp sampler2DArray;
uniform sampler2DArray uFlora;
varying vec3 vUvL;
void main() {
  vec4 t = texture(uFlora, vUvL);
  vec2 dx = dFdx(vUvL.xy * 32.0), dy = dFdy(vUvL.xy * 32.0);
  float lod = max(0.0, 0.5 * log2(max(dot(dx, dx), dot(dy, dy))));
  if (t.a * (1.0 + 0.7 * lod) < 0.5) discard;
  gl_FragColor = vec4(1.0);
}
`;

/** Unpacks the flora block of a generation (layout in src-tauri/src/flora_blocks.rs). */
export function parseFlora(f, bytes) {
  const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let off = 0;
  const models = f.blocks.models.map((n) => {
    const vox = [];
    for (let i = 0; i < n; i++, off += 8) vox.push([dv.getInt16(off, true), dv.getInt16(off + 2, true), dv.getInt16(off + 4, true), dv.getUint16(off + 6, true)]);
    return vox;
  });
  const trees = [];
  for (let i = 0; i < f.blocks.trees; i++, off += 20) {
    trees.push({ x: dv.getInt32(off, true), y: dv.getInt32(off + 4, true), z: dv.getInt32(off + 8, true), model: dv.getUint32(off + 12, true),
      turns: dv.getUint8(off + 16), mirror: dv.getUint8(off + 17), tone: dv.getUint8(off + 18) });
  }
  const places = [];
  for (let i = 0; i < f.blocks.placements; i++, off += 8) {
    places.push({ dx: dv.getUint16(off, true), dz: dv.getUint16(off + 2, true), dy: dv.getInt8(off + 4), on: dv.getUint8(off + 5), state: dv.getUint16(off + 6, true) });
  }
  // The structures' blocks: x and z from the square's corner, y as it is.
  const builds = [];
  for (let i = 0; i < (f.blocks.builds ?? 0); i++, off += 8) {
    builds.push([dv.getUint16(off, true), dv.getInt16(off + 4, true), dv.getUint16(off + 2, true), dv.getUint16(off + 6, true)]);
  }
  return { palette: f.blocks.palette, models, trees, places, builds, x0: f.x0, z0: f.z0, w: f.w };
}

// Blocks that don't fill their cell, so the faces of blocks beside them show.
const PARTIAL = /stairs|slab|fence|wall|pane|bars|glass|door|leaves|foliage|torch|lantern|carpet|rail|chain|button|lever|sign|bed|ladder|vine|flower|pot|campfire|candle|banner|head|skull|chest|anvil|cauldron|lectern|bell|grindstone|hopper|cake|snow|pressure_plate|scaffolding|water|lava|bamboo|cactus|azalea|sapling|grass|fern|bush|kelp|seagrass|cobweb|composter|barrel|shelf|layer|branch|path|farmland|dripstone|amethyst|lichen|moss_carpet|petals|plant|crop|wheat|carrots|potatoes|beetroots|berry/;

const SOLID = ['_log', '_branch', 'saguaro', 'fallen_log', 'cactus'];
const isLeafy = (name) => name.includes('foliage') || !SOLID.some((s) => name.includes(s));

/** Geometry from quads, each part moved by `off` (block units): position, uv, normal (bytes)
 * and info (layer, tinted, leafy, openness to the sky × 255). */
function geometry(parts) {
  let n = 0;
  for (const p of parts) n += p.quads.length;
  const pos = new Float32Array(n * 12), uv = new Float32Array(n * 8), nrm = new Int8Array(n * 12), info = new Uint16Array(n * 16);
  const index = new Uint32Array(n * 6);
  let q = 0;
  for (const { quads, off, isLeaf, open } of parts) {
    for (const f of quads) {
      for (let i = 0; i < 4; i++) {
        const v = q * 4 + i;
        pos[v * 3] = f.ps[i][0] + off[0];
        pos[v * 3 + 1] = f.ps[i][1] + off[1];
        pos[v * 3 + 2] = f.ps[i][2] + off[2];
        uv[v * 2] = f.uvs[2 * i];
        uv[v * 2 + 1] = f.uvs[2 * i + 1];
        for (let k = 0; k < 3; k++) nrm[v * 3 + k] = Math.round(f.n[k] * 127);
        info[v * 4] = f.layer;
        info[v * 4 + 1] = f.tint ? 1 : 0;
        info[v * 4 + 2] = isLeaf ? 1 : 0;
        info[v * 4 + 3] = Math.round(open * 255);
      }
      index.set([q * 4, q * 4 + 1, q * 4 + 2, q * 4, q * 4 + 2, q * 4 + 3], q * 6);
      q++;
    }
  }
  const g = new THREE.InstancedBufferGeometry();
  g.setAttribute('position', new THREE.BufferAttribute(pos, 3));
  g.setAttribute('uv', new THREE.BufferAttribute(uv, 2));
  g.setAttribute('normal', new THREE.BufferAttribute(nrm, 3, true));
  g.setAttribute('info', new THREE.BufferAttribute(info, 4));
  g.setIndex(new THREE.BufferAttribute(index, 1));
  return g;
}

// A unit cube's faces as quads, for leaf cubes far off (the same order and UVs as a full block).
function cubeFaces(layer) {
  const F = {
    up: [[0, 1, 0], [0, 1, 1], [1, 1, 1], [1, 1, 0]], down: [[0, 0, 1], [0, 0, 0], [1, 0, 0], [1, 0, 1]],
    north: [[1, 1, 0], [1, 0, 0], [0, 0, 0], [0, 1, 0]], south: [[0, 1, 1], [0, 0, 1], [1, 0, 1], [1, 1, 1]],
    west: [[0, 1, 0], [0, 0, 0], [0, 0, 1], [0, 1, 1]], east: [[1, 1, 1], [1, 0, 1], [1, 0, 0], [1, 1, 0]],
  };
  const N = { up: [0, 1, 0], down: [0, -1, 0], north: [0, 0, -1], south: [0, 0, 1], west: [-1, 0, 0], east: [1, 0, 0] };
  const out = {};
  for (const [d, ps] of Object.entries(F)) out[d] = { ps, uvs: [0, 0, 0, 1, 1, 1, 1, 0], layer, tint: true, n: N[d], cull: N[d] };
  return out;
}

export class Forest {
  constructor(r) {
    this.r = r;
    this.blocks = new BlockModels();
    this.group = new THREE.Group();
    r.scene.add(this.group);
    this.uniforms = {
      ...r.shared,
      uFlora: { value: this.blocks.texture },
      uPlant: { value: 0 },
      uAux: { value: null },
      uAuxOrigin: { value: new THREE.Vector2() },
      uAuxW: { value: 0 },
    };
    const mat = (plant) => new THREE.ShaderMaterial({
      uniforms: { ...this.uniforms, uPlant: { value: plant ? 1 : 0 } },
      vertexShader: VS, fragmentShader: FS, side: THREE.DoubleSide, alphaToCoverage: true,
    });
    this.treeMat = mat(false);
    this.plantMat = mat(true);
    const shadowMat = (plant) => new THREE.ShaderMaterial({
      uniforms: { ...this.uniforms, uPlant: { value: plant ? 1 : 0 } },
      vertexShader: VS, fragmentShader: SHADOW_FS, side: THREE.DoubleSide, colorWrite: false,
    });
    this.treeShadowMat = shadowMat(false);
    this.plantShadowMat = shadowMat(true);
    this.kinds = []; // per tree model: { near, far, trees }
    this.plantGroups = []; // per plant block and variant: { mesh, places }
    this.version = 0;
    this.data = null; // what's planted: { flora, ring, colormap }
    this.last = null;
    this.stamp = 0; // changes whenever what's drawn does (for the sun's coarse shadow map)
  }

  /** Draws the trees' and plants' depth as the sun sees them, from `cam`, into the bound target. */
  drawShadow(gl, cam) {
    const kept = this.group.children.map((m) => m.material);
    for (const m of this.group.children) m.material = m.material === this.plantMat ? this.plantShadowMat : this.treeShadowMat;
    gl.render(this.group, cam);
    this.group.children.forEach((m, i) => { m.material = kept[i]; });
  }

  clear() {
    for (const o of [...this.group.children]) { this.group.remove(o); o.geometry.dispose(); }
    this.kinds = [];
    this.plantGroups = [];
    this.data = null;
    this.stamp++;
  }

  setVisible(v) {
    this.group.visible = v;
  }

  /**
   * The planted square (`parseFlora`), on the ring of real blocks `ring` (a Ring: its column
   * heights, water, climate and the smooth ground's corners), with the grass colormap's pixels.
   */
  async set(flora, ring, colormap) {
    const version = ++this.version;
    await this.blocks.prepare(flora.palette);
    if (version !== this.version) return; // a newer planting came in while this one loaded
    this.clear();
    this.data = { flora, ring, colormap };
    this.names = flora.palette.map((s) => parseState(s).name);
    // Trees: each distinct one as leaf cubes now, whole when one comes near the camera.
    this.kinds = flora.models.map((vox) => ({ vox, trees: [], near: null, far: null, green: vox.some((v) => BIOME_TINTED.test(flora.palette[v[3]] ?? '')) }));
    for (const t of flora.trees) this.kinds[t.model]?.trees.push(t);
    for (const k of this.kinds) k.far = this.instanced(this.farGeometry(k.vox), Math.max(1, k.trees.length), this.treeMat);
    // Structures: their blocks as one mesh, each block's faces against a full neighbour left out.
    if (flora.builds.length) {
      const full = new Set();
      for (const [x, y, z, st] of flora.builds) if (!PARTIAL.test(this.names[st])) full.add(`${x},${y},${z}`);
      const parts = [];
      for (const [x, y, z, st] of flora.builds) {
        const quads = this.blocks.bake(flora.palette[st], hash3(flora.x0 + x, y, flora.z0 + z))
          .filter((f) => !f.cull || !full.has(`${x + f.cull[0]},${y + f.cull[1]},${z + f.cull[2]}`));
        if (quads.length) parts.push({ quads, off: [x, y, z], isLeaf: /leaves|foliage/.test(this.names[st]), open: 1 });
      }
      const mesh = this.instanced(geometry(parts), 1, this.treeMat);
      const at = mesh.geometry.attributes;
      at.iPos.array.set([flora.x0, 0, flora.z0]);
      at.iTurn.array.set([0, 1]);
      at.iColor.array.set(FOLIAGE_GREEN);
      mesh.geometry.instanceCount = 1;
    }
    // Plants: one mesh per block state and variant.
    const pal = flora.palette;
    const groups = new Map();
    for (const p of flora.places) {
      const nv = this.blocks.variants(pal[p.state]);
      const v = nv > 1 ? Math.floor(hash3(flora.x0 + p.dx, p.dy, flora.z0 + p.dz) * nv) : 0;
      const key = `${p.state}|${v}`;
      if (!groups.has(key)) groups.set(key, { state: p.state, variant: v, places: [] });
      groups.get(key).places.push(p);
    }
    for (const gr of groups.values()) {
      const quads = this.blocks.bake(pal[gr.state], (gr.variant + 0.5) / Math.max(1, this.blocks.variants(pal[gr.state])));
      const geo = geometry([{ quads, off: [0, 0, 0], isLeaf: isLeafy(this.names[gr.state]), open: 1 }]);
      const mesh = this.instanced(geo, gr.places.length, this.plantMat);
      this.plantGroups.push({ mesh, places: gr.places, name: this.names[gr.state] });
    }
    this.last = null;
    this.uniforms.uAux.value = ring.u.uAux.value;
    this.uniforms.uAuxOrigin.value.set(ring.x0, ring.z0);
    this.uniforms.uAuxW.value = ring.W;
  }

  /** A mesh drawing `geo` for up to `n` instances. */
  instanced(geo, n, mat) {
    geo.setAttribute('iPos', new THREE.InstancedBufferAttribute(new Float32Array(n * 3), 3));
    geo.setAttribute('iTurn', new THREE.InstancedBufferAttribute(new Float32Array(n * 2), 2));
    geo.setAttribute('iColor', new THREE.InstancedBufferAttribute(new Float32Array(n * 3), 3));
    geo.setAttribute('iGround', new THREE.InstancedBufferAttribute(new Float32Array(n * 4), 4));
    geo.instanceCount = 0;
    const m = new THREE.Mesh(geo, mat);
    m.frustumCulled = false;
    this.group.add(m);
    return m;
  }

  /** A grown tree's blocks: a lookup by position. */
  static occupancy(vox) {
    const occupied = new Map(vox.map((v) => [`${v[0]},${v[1]},${v[2]}`, v[3]]));
    return (x, y, z) => occupied.get(`${x},${y},${z}`);
  }

  /** How open a leaf block is to the sky: less deep in a crown. */
  static openness(at, x, y, z) {
    let around = 0;
    for (const [dx, dy, dz] of [[1, 0, 0], [-1, 0, 0], [0, 1, 0], [0, -1, 0], [0, 0, 1], [0, 0, -1]]) around += at(x + dx, y + dy, z + dz) != null ? 1 : 0;
    return 1 - 0.09 * around;
  }

  /** A tree whole: every block with its own model; faces against a neighbouring log hidden. */
  nearGeometry(vox) {
    const at = Forest.occupancy(vox), pal = this.data.flora.palette, names = this.names;
    const parts = [];
    for (const [x, y, z, st] of vox) {
      const name = names[st];
      const quads = this.blocks.bake(pal[st], hash3(x, y, z));
      const shown = quads.filter((f) => !f.cull || !names[at(x + f.cull[0], y + f.cull[1], z + f.cull[2])]?.endsWith('_log'));
      parts.push({ quads: shown, off: [x, y, z], isLeaf: isLeafy(name), open: name.includes('foliage') ? Forest.openness(at, x, y, z) : 1 });
    }
    return geometry(parts);
  }

  /** A tree far off: leaves as cubes (only the faces that show), logs and thick branches as blocks. */
  farGeometry(vox) {
    const at = Forest.occupancy(vox), pal = this.data.flora.palette, names = this.names;
    const parts = [];
    for (const [x, y, z, st] of vox) {
      const name = names[st];
      if (name.includes('foliage')) {
        const layer = this.blocks.bake(pal[st], 0)[0]?.layer ?? 0;
        const quads = Object.values(cubeFaces(layer)).filter((f) => at(x + f.n[0], y + f.n[1], z + f.n[2]) == null);
        parts.push({ quads, off: [x, y, z], isLeaf: true, open: Forest.openness(at, x, y, z) });
      } else if (name.endsWith('_log') || /thickness=[4-7]/.test(pal[st]) || name.includes('saguaro')) {
        parts.push({ quads: this.blocks.bake(pal[st], 0), off: [x, y, z], isLeaf: false, open: 1 });
      }
    }
    return geometry(parts);
  }

  /** The grass colour of a column of the ring, from its climate, as the terrain draws it. */
  grass(i) {
    const { ring, colormap } = this.data;
    if (!colormap) return [0.5, 0.7, 0.35];
    const packed = ring.dataArr[4 * i + 3];
    const T = (packed % 256) - 64, P = Math.floor(packed / 256) * 16;
    const t = Math.min(1, Math.max(0, (T + 8) / 25));
    const d = Math.min(1, Math.max(0, P / 2000)) * t;
    const px = Math.round((1 - t) * 255), py = Math.round((1 - d) * 255);
    const k = (py * 256 + px) * 4;
    return [colormap[k] / 255, colormap[k + 1] / 255, colormap[k + 2] / 255];
  }

  /** Which trees are drawn whole and which as leaf cubes, and which plants, around the camera at (cx, cy, cz). */
  update(cx, cy, cz) {
    if (!this.data) return;
    // The terrain's shadows, as the ring of real blocks has them now.
    this.uniforms.uAux.value = this.data.ring.u.uAux.value;
    // Trees coming near are built whole a few at a time; meanwhile they show as leaf cubes.
    let built = 0;
    for (const k of this.kinds) {
      if (!k.wantNear || k.near) continue;
      if (built++ >= 6) break;
      k.near = this.instanced(this.nearGeometry(k.vox), Math.max(1, k.trees.length), this.treeMat);
      this.last = null;
    }
    if (this.last && Math.hypot(cx - this.last[0], cy - this.last[1], cz - this.last[2]) < 4) return;
    this.last = [cx, cy, cz];
    this.stamp++;
    const { ring, flora } = this.data;
    const put = (mesh, i, t, green) => {
      const at = mesh.geometry.attributes;
      at.iPos.array.set([t.x, t.y, t.z], i * 3);
      at.iTurn.array.set([t.turns, t.mirror ? -1 : 1], i * 2);
      const tone = TONES[t.tone] ?? TONES[0];
      at.iColor.array.set(green ? tone.map((v, c) => v * FOLIAGE_GREEN[c]) : tone, i * 3);
    };
    for (const k of this.kinds) {
      let nn = 0, nf = 0;
      k.wantNear = false;
      for (const t of k.trees) {
        const near = Math.hypot(t.x + 0.5 - cx, t.y + 6 - cy, t.z + 0.5 - cz) < NEAR;
        k.wantNear ||= near;
        if (near && k.near) put(k.near, nn++, t, k.green);
        else put(k.far, nf++, t, k.green);
      }
      // A tree no longer near gives back its whole model.
      if (!k.wantNear && k.near) {
        this.group.remove(k.near);
        k.near.geometry.dispose();
        k.near = null;
      }
      for (const m of [k.near, k.far]) {
        if (!m) continue;
        m.geometry.instanceCount = m === k.near ? nn : nf;
        for (const b of ['iPos', 'iTurn', 'iColor']) m.geometry.attributes[b].needsUpdate = true;
      }
    }
    // Plants near the camera, on the ground (or the water) under them.
    const W = ring.W;
    for (const g of this.plantGroups) {
      const at = g.mesh.geometry.attributes;
      let n = 0;
      const lily = g.name === 'minecraft:lily_pad';
      for (const p of g.places) {
        const x = flora.x0 + p.dx, z = flora.z0 + p.dz;
        if (Math.abs(x - cx) > PLANT_RANGE || Math.abs(z - cz) > PLANT_RANGE) continue;
        const cxr = x - ring.x0, czr = z - ring.z0;
        if (cxr < 0 || czr < 0 || cxr >= W || czr >= W) continue;
        const i = czr * W + cxr;
        if (Math.hypot(x - cx, ring.top[i] - cy, z - cz) > PLANT_RANGE) continue;
        at.iPos.array.set([x, p.dy, z], n * 3);
        at.iTurn.array.set([0, 1], n * 2);
        at.iColor.array.set(lily ? [0.13, 0.5, 0.19] : this.grass(i), n * 3);
        const c = ring.corners;
        if (p.on === 1 || !c) {
          const s = p.on === 1 ? ring.water[i] - WATER_DROP : ring.top[i];
          at.iGround.array.set([s, s, s, s], n * 4);
        } else {
          at.iGround.array.set([c[4 * i], c[4 * i + 1], c[4 * i + 2], c[4 * i + 3]], n * 4);
        }
        n++;
      }
      g.mesh.geometry.instanceCount = n;
      for (const b of [at.iPos, at.iTurn, at.iColor, at.iGround]) b.needsUpdate = true;
    }
  }
}
