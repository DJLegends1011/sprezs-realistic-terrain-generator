// Draws the continent the way the game would show it, everywhere, without drawing every block:
// rings of columns around the camera, real blocks near it and each ring further out at twice
// the last one's spacing, so a column is never more than a few pixels across (as Minecraft
// with Distant Horizons does). Each ring keeps its columns on the GPU as data textures; a pass
// over them works out the smooth ground as the mod draws it (every corner from the columns
// around it, see the mod's SmoothGround), ambient occlusion and the sun's shadows, so a new
// generation only uploads column arrays. A ring is drawn in tiles of instanced boxes, each box
// a column with its top through those corners and its sides down to its neighbours; tiles off
// screen aren't drawn. Near its outer edge a ring's ground eases into the next coarser ring's,
// so they meet without a seam, and each ring leaves a hole where a finer one lies.
import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { PointerLockControls } from 'three/addons/controls/PointerLockControls.js';
import { EffectComposer } from 'three/addons/postprocessing/EffectComposer.js';
import { RenderPass } from 'three/addons/postprocessing/RenderPass.js';
import { ShaderPass } from 'three/addons/postprocessing/ShaderPass.js';
import { UnrealBloomPass } from 'three/addons/postprocessing/UnrealBloomPass.js';
import { GRADE, SKY_FS, SKY_VS, TERRAIN_FS, WATER_FS, skyAt } from './atmosphere.js';
import { FarForest } from './farforest.js';
import { Forest } from './forest.js';
import { SunShadows } from './shadows.js';
import { WATER_LAYER, bandLayers, materialUniforms } from './textures.js';

const NONE = -10000; // water level of a dry column
const EYE = 1.62; // Minecraft eye height
// Minecraft movement speeds in blocks per second.
const SPEED = { walk: 4.317, sprint: 5.612, fly: 10.92, flySprint: 21.78 };
const MORPH_MS = 450;
// A water source block's surface sits slightly below the top of its block.
const WATER_DROP = 0.11;
// Tiles across a ring, each drawn (or skipped, off screen) on its own.
const RING_TILES = 8;
const NO_HOLE = [1e9, 1e9, -1e9, -1e9];

// How each surface material lies in the game: 2 loose layers (drawn smooth by the mod), 1 rock
// layers (crisp 1/8 steps), 0 whole blocks (no layer: the top is rounded to a block).
const LAYER_KIND = {
  grass: 2, snow: 2, sand: 2, red_sand: 2, gravel: 2, mud: 2, moor: 2, marsh: 2, coarse_dirt: 2, downs: 2,
  stone: 1, basalt: 1, andesite: 1, tuff: 1,
  strata: 0, caprock: 0, chalk: 0, granite: 0, dolomite: 0, limestone: 0, salt: 0, ice: 0, coral: 0, sandstone: 0,
};

// --- the ground pass: corners, occlusion, shadow and slope of every column of a ring ---

const PASS_VS = /* glsl */ `
void main() {
  gl_Position = vec4(position.xy, 0.0, 1.0);
}
`;

const PASS_FS = /* glsl */ `
precision highp float;
precision highp int;
precision highp sampler2D;
uniform sampler2D uData;
uniform sampler2D uCoarseData;
uniform float uW;
uniform float uStride;
uniform vec2 uOrigin;
uniform float uHasCoarse;
uniform float uCoarseW;
uniform float uCoarseStride;
uniform vec2 uCoarseOrigin;
uniform float uKind[32];
uniform vec3 uSun;
layout(location = 0) out highp vec4 oCorners;
layout(location = 1) out highp vec4 oAux;

// A column as the mod reads it (SmoothGround.column): x its ground's height, y the bottom of its
// layer block (the surface isn't drawn below it), z 2 for loose layers (smooth), 1 otherwise.
// Columns past the ring's edge repeat its edge. Coarse rings are smooth all over.
vec3 column(ivec2 c) {
  int w = int(uW + 0.5);
  vec4 d = texelFetch(uData, clamp(c, ivec2(0), ivec2(w - 1)), 0);
  if (uStride > 1.5) return vec3(d.r, -1e9, 2.0);
  int m = int(mod(d.b, 256.0) + 0.5);
  // Ground under water is whole blocks (as exported).
  float kind = d.g > -1000.0 ? 0.0 : uKind[m];
  if (kind < 0.5) {
    float h = floor(d.r + 0.5);
    return vec3(h, h, 1.0);
  }
  float h = floor(d.r * 8.0 + 0.5) / 8.0;
  return kind < 1.5 ? vec3(h, h, 1.0) : vec3(h, ceil(h - 1e-4) - 1.0, 2.0);
}

// A corner of a column, as SmoothGround.corner works it out: the mean of the smooth columns
// around it joined to this one's height by steps of at most 'step', kept above every one's own
// block and no more than a step over the lowest. Whole blocks and rock keep their flat tops.
float corner(ivec2 c, vec3 own, int cx, int cz, float step) {
  if (own.z < 1.5) return own.x;
  float hs[4];
  float bs[4];
  int n = 0;
  for (int k = 0; k < 4; k++) {
    vec3 q = column(c + ivec2(cx - 1 + (k & 1), cz - 1 + (k >> 1)));
    if (q.z < 1.5) continue;
    int j = n;
    n++;
    while (j > 0 && (hs[j - 1] > q.x || (hs[j - 1] == q.x && bs[j - 1] > q.y))) {
      hs[j] = hs[j - 1];
      bs[j] = bs[j - 1];
      j--;
    }
    hs[j] = q.x;
    bs[j] = q.y;
  }
  int lo = 0;
  while (lo < n - 1 && hs[lo] < own.x) lo++;
  int hi = lo;
  while (lo > 0 && hs[lo] - hs[lo - 1] <= step) lo--;
  while (hi < n - 1 && hs[hi + 1] - hs[hi] <= step) hi++;
  float sum = 0.0, fl = -1e9, cap = 1e9;
  for (int k = lo; k <= hi; k++) {
    sum += hs[k];
    fl = max(fl, bs[k]);
    cap = min(cap, hs[k] + step);
  }
  return max(min(sum / float(hi - lo + 1), cap), fl);
}

// The ground at a world position, from this ring or the next coarser one (-1e9 past both).
float groundAt(vec2 p) {
  vec2 q = (p - uOrigin) / uStride;
  if (q.x >= 0.0 && q.y >= 0.0 && q.x < uW && q.y < uW) return texelFetch(uData, ivec2(q), 0).r;
  if (uHasCoarse > 0.5) {
    vec2 r = (p - uCoarseOrigin) / uCoarseStride;
    if (r.x >= 0.0 && r.y >= 0.0 && r.x < uCoarseW && r.y < uCoarseW) return texelFetch(uCoarseData, ivec2(r), 0).r;
  }
  return -1e9;
}

void main() {
  ivec2 c = ivec2(gl_FragCoord.xy);
  vec3 own = column(c);
  float step = 1.25 * max(1.0, uStride);
  oCorners = vec4(corner(c, own, 0, 0, step), corner(c, own, 1, 0, step), corner(c, own, 0, 1, step), corner(c, own, 1, 1, step));
  // The ground's slope over a few blocks, for light.
  int g = uStride < 1.5 ? 2 : 1;
  float gx = (column(c + ivec2(g, 0)).x - column(c - ivec2(g, 0)).x) / (2.0 * float(g) * uStride);
  float gz = (column(c + ivec2(0, g)).x - column(c - ivec2(0, g)).x) / (2.0 * float(g) * uStride);
  // Hollows are darker: how far the ground lies below the ground around it.
  float r1 = uStride < 1.5 ? 3.0 : 1.0, r2 = uStride < 1.5 ? 8.0 : 2.0;
  float sum = 0.0;
  for (int i = 0; i < 8; i++) {
    vec2 dir = vec2(cos(float(i) * 0.7853982), sin(float(i) * 0.7853982));
    sum += column(c + ivec2(round(dir * r1))).x + column(c + ivec2(round(dir * r2))).x;
  }
  float ao = clamp((sum / 16.0 - own.x) / (uStride < 1.5 ? 6.0 : 30.0), 0.0, 1.0);
  // The sun's shadow: march toward the sun over the ground, in steps that grow with distance,
  // softened where the ray only just clears it.
  vec2 p = uOrigin + (vec2(c) + 0.5) * uStride;
  vec2 toSun = normalize(uSun.xz);
  float rise = uSun.y / length(uSun.xz);
  float h0 = own.x + 0.6, lit = 1.0;
  for (int i = 0; i < 48; i++) {
    float t = uStride * (1.0 + (exp(float(i) * 0.12) - 1.0) / 0.12);
    float h = groundAt(p + toSun * t);
    if (h < -1e8) break;
    lit = min(lit, clamp(0.5 + 6.0 * (h0 + t * rise - h) / t, 0.0, 1.0));
    if (lit <= 0.0) break;
  }
  oAux = vec4(ao, 1.0 - lit, gx, gz);
}
`;

// --- drawing a ring ---

const COMMON_VS = /* glsl */ `
precision highp sampler2D;
uniform sampler2D uData;
uniform sampler2D uDataPrev;
uniform sampler2D uCorners;
uniform sampler2D uCornersPrev;
uniform sampler2D uAux;
uniform sampler2D uCoarseCorners;
uniform float uMorph;
uniform float uW;
uniform float uStride;
uniform vec2 uOrigin;
uniform vec2 uTile;
uniform float uTileW;
uniform vec4 uHole;
uniform float uDomain;
uniform float uBand;
uniform float uHasCoarse;
uniform float uCoarseW;
uniform float uCoarseStride;
uniform vec2 uCoarseOrigin;
varying vec3 vPos;
varying vec3 vNrm;
varying float vDist;
ivec2 cellOf() {
  int tw = int(uTileW + 0.5);
  return ivec2(uTile) + ivec2(gl_InstanceID % tw, gl_InstanceID / tw);
}
bool inRing(ivec2 c) {
  int w = int(uW + 0.5);
  return c.x >= 0 && c.y >= 0 && c.x < w && c.y < w;
}
// Columns entirely inside a finer ring are left to it.
bool hidden(vec2 a) {
  vec2 b = a + uStride;
  return a.x >= uHole.x && a.y >= uHole.y && b.x <= uHole.z && b.y <= uHole.w;
}
vec4 cornersAt(ivec2 c) {
  return mix(texelFetch(uCornersPrev, c, 0), texelFetch(uCorners, c, 0), uMorph);
}
// The next coarser ring's ground at a world position, as it draws it.
float coarseAt(vec2 p) {
  vec2 q = (p - uCoarseOrigin) / uCoarseStride;
  int cw = int(uCoarseW + 0.5);
  ivec2 C = clamp(ivec2(floor(q)), ivec2(0), ivec2(cw - 1));
  vec2 f = clamp(q - vec2(C), 0.0, 1.0);
  vec4 k = texelFetch(uCoarseCorners, C, 0);
  return mix(mix(k.x, k.y, f.x), mix(k.z, k.w, f.x), f.y);
}
// Near the ring's outer edge the ground eases into the coarser ring's, so the two meet. Edges
// on the continent's border have no coarser ring beyond them.
float settle(vec2 p, float h) {
  if (uHasCoarse < 0.5) return h;
  vec2 lo = uOrigin, hi = uOrigin + uW * uStride;
  float d = 1e9;
  if (lo.x > 0.5) d = min(d, p.x - lo.x);
  if (lo.y > 0.5) d = min(d, p.y - lo.y);
  if (hi.x < uDomain - 0.5) d = min(d, hi.x - p.x);
  if (hi.y < uDomain - 0.5) d = min(d, hi.y - p.y);
  float t = 1.0 - smoothstep(0.0, uBand, d / uStride);
  return t > 0.0 ? mix(h, coarseAt(p), t) : h;
}
void emit(vec3 p) {
  vPos = p;
  vNrm = normal;
  vec4 mv = modelViewMatrix * vec4(p, 1.0);
  vDist = -mv.z;
  gl_Position = projectionMatrix * mv;
}
`;

const TERRAIN_VS = /* glsl */ `
${COMMON_VS}
varying float vSurf;
varying float vSoil;
varying vec2 vClim;
varying vec2 vGrad;
varying float vAO;
varying float vShadow;
flat varying int vMat;
void main() {
  ivec2 c = cellOf();
  vec2 a = uOrigin + vec2(c) * uStride;
  if (!inRing(c) || hidden(a)) {
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0); // outside the clip volume
    return;
  }
  vec4 d = texelFetch(uData, c, 0);
  ivec2 k = ivec2(position.xz + 0.5);
  vec2 p = a + vec2(k) * uStride;
  float top = settle(p, cornersAt(c)[k.x + 2 * k.y]);
  float y = top;
  // A side runs from this column's top edge down to the neighbour's surface along it (nothing
  // where the ground runs on), or a skirt at the ring's edge.
  if (normal.y < 0.5 && position.y < 0.5) {
    ivec2 dn = ivec2(int(normal.x), int(normal.z));
    ivec2 nb = c + dn;
    if (inRing(nb)) {
      ivec2 m = k - dn;
      y = min(top, settle(p, cornersAt(nb)[m.x + 2 * m.y]));
    } else {
      y = top - 2.0 * uStride;
    }
  }
  vec4 aux = texelFetch(uAux, c, 0);
  vSurf = top;
  vMat = int(mod(d.b, 256.0) + 0.5);
  vSoil = floor(d.b / 256.0);
  vClim = vec2(mod(d.a, 256.0), floor(d.a / 256.0)) / 255.0;
  vAO = aux.r;
  vShadow = aux.g;
  vGrad = aux.ba;
  emit(vec3(p.x, y, p.y));
}
`;

const WATER_VS = /* glsl */ `
${COMMON_VS}
// The water's surface in a column (NONE if dry), as it morphs.
float waterAt(ivec2 c) {
  float w = texelFetch(uData, c, 0).g, wp = texelFetch(uDataPrev, c, 0).g;
  if (w < -1000.0) return ${NONE.toFixed(1)};
  return (wp < -1000.0 ? w : mix(wp, w, uMorph)) - ${WATER_DROP};
}
void main() {
  ivec2 c = cellOf();
  vec2 a = uOrigin + vec2(c) * uStride;
  float s = inRing(c) ? waterAt(c) : ${NONE.toFixed(1)};
  if (s < -1000.0 || hidden(a)) {
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0); // dry or hidden: outside the clip volume
    return;
  }
  ivec2 k = ivec2(position.xz + 0.5);
  vec2 p = a + vec2(k) * uStride;
  float y = s;
  if (normal.y < 0.5 && position.y < 0.5) {
    // A side runs down to the neighbour's water or ground, never below this column's bed.
    ivec2 dn = ivec2(int(normal.x), int(normal.z));
    ivec2 nb = c + dn;
    float bed = cornersAt(c)[k.x + 2 * k.y];
    if (inRing(nb)) {
      ivec2 m = k - dn;
      float t = waterAt(nb);
      y = clamp(t > -1000.0 ? t : cornersAt(nb)[m.x + 2 * m.y], bed, s);
    } else {
      y = bed;
    }
  }
  emit(vec3(p.x, y, p.y));
}
`;

/** Unit box with its bottom at y = 0 and top at y = 1, without a bottom face. */
function columnGeometry() {
  const P = [], N = [], I = [];
  const quad = (a, b, c, d, n) => {
    const o = P.length / 3;
    P.push(...a, ...b, ...c, ...d);
    for (let k = 0; k < 4; k++) N.push(...n);
    I.push(o, o + 1, o + 2, o, o + 2, o + 3);
  };
  quad([0, 1, 0], [0, 1, 1], [1, 1, 1], [1, 1, 0], [0, 1, 0]);
  quad([1, 0, 0], [1, 1, 0], [1, 1, 1], [1, 0, 1], [1, 0, 0]);
  quad([0, 0, 1], [0, 1, 1], [0, 1, 0], [0, 0, 0], [-1, 0, 0]);
  quad([1, 0, 1], [1, 1, 1], [0, 1, 1], [0, 0, 1], [0, 0, 1]);
  quad([0, 0, 0], [0, 1, 0], [1, 1, 0], [1, 0, 0], [0, 0, -1]);
  const g = new THREE.BufferGeometry();
  g.setAttribute('position', new THREE.Float32BufferAttribute(P, 3));
  g.setAttribute('normal', new THREE.Float32BufferAttribute(N, 3));
  g.setIndex(I);
  return g;
}

const ease = (t) => 1 - Math.pow(1 - Math.min(1, Math.max(0, t)), 3);

function floatTexture(data, W) {
  const t = new THREE.DataTexture(data, W, W, THREE.RGBAFormat, THREE.FloatType);
  t.magFilter = THREE.NearestFilter;
  t.minFilter = THREE.NearestFilter;
  t.generateMipmaps = false;
  t.needsUpdate = true;
  return t;
}

function groundTarget(W) {
  return new THREE.WebGLRenderTarget(W, W, {
    count: 2, type: THREE.FloatType, format: THREE.RGBAFormat, minFilter: THREE.NearestFilter, magFilter: THREE.NearestFilter,
    depthBuffer: false, generateMipmaps: false,
  });
}

/** One ring of the view: `W` × `W` columns `stride` blocks apart from (x0, z0). */
class Ring {
  constructor(r, k) {
    this.r = r;
    this.k = k;
    this.W = 0;
    this.stride = 1 << k;
    this.x0 = 0;
    this.z0 = 0;
    this.top = null; // column heights and water levels kept here too, for picking and walking
    this.water = null;
    this.stats = null;
    this.gen = -1; // settings generation of the data shown
    this.target = null; // the square it should show
    this.inflight = false;
    this.active = true;
    this.hole = null;
    this.morphing = false;
    this.group = new THREE.Group();
    r.scene.add(this.group);
    this.u = {
      ...r.shared,
      uData: { value: null },
      uDataPrev: { value: null },
      uCorners: { value: null },
      uCornersPrev: { value: null },
      uAux: { value: null },
      uCoarseCorners: { value: null },
      uMorph: { value: 1 },
      uW: { value: 1 },
      uStride: { value: this.stride },
      uOrigin: { value: new THREE.Vector2() },
      uTile: { value: new THREE.Vector2() },
      uTileW: { value: 1 },
      uHole: { value: new THREE.Vector4(...NO_HOLE) },
      uDomain: { value: 1 },
      uBand: { value: 64 },
      uHasCoarse: { value: 0 },
      uCoarseW: { value: 1 },
      uCoarseStride: { value: 1 },
      uCoarseOrigin: { value: new THREE.Vector2() },
    };
    this.terrainMat = new THREE.ShaderMaterial({ uniforms: this.u, vertexShader: TERRAIN_VS, fragmentShader: TERRAIN_FS });
    this.waterMat = new THREE.ShaderMaterial({ uniforms: this.u, vertexShader: WATER_VS, fragmentShader: WATER_FS, transparent: true, depthWrite: false });
  }

  get has() {
    return this.top !== null;
  }

  rect() {
    const span = this.W * this.stride;
    return [this.x0, this.z0, this.x0 + span, this.z0 + span];
  }

  dispose() {
    this.freeTiles();
    for (const t of [this.data, this.dataPrev]) t?.dispose();
    for (const rt of this.targets ?? []) rt.dispose();
    this.terrainMat.dispose();
    this.waterMat.dispose();
    this.r.scene.remove(this.group);
  }

  freeTiles() {
    for (const t of this.tiles ?? []) {
      for (const m of [t.terrain, t.water]) { this.group.remove(m); m.geometry.dispose(); }
    }
    this.tiles = [];
  }

  /** Textures, targets and tiles for `W` × `W` columns. */
  allocate(W) {
    this.freeTiles();
    for (const t of [this.data, this.dataPrev]) t?.dispose();
    for (const rt of this.targets ?? []) rt.dispose();
    this.W = W;
    this.dataArr = new Float32Array(W * W * 4);
    this.data = floatTexture(this.dataArr, W);
    this.dataPrevArr = new Float32Array(W * W * 4);
    this.dataPrev = floatTexture(this.dataPrevArr, W);
    this.targets = [groundTarget(W), groundTarget(W)];
    this.cur = 0;
    const TW = Math.ceil(W / RING_TILES);
    this.TW = TW;
    this.u.uW.value = W;
    this.u.uTileW.value = TW;
    this.u.uBand.value = Math.max(8, W / 8);
    const base = this.r.base;
    for (let tz = 0; tz < RING_TILES; tz++) {
      for (let tx = 0; tx < RING_TILES; tx++) {
        if (tx * TW >= W || tz * TW >= W) continue;
        const tile = { tx, tz };
        const make = (mat, order) => {
          const g = new THREE.InstancedBufferGeometry();
          g.index = base.index;
          g.setAttribute('position', base.getAttribute('position'));
          g.setAttribute('normal', base.getAttribute('normal'));
          g.instanceCount = TW * TW;
          g.boundingSphere = new THREE.Sphere();
          const m = new THREE.Mesh(g, mat);
          m.renderOrder = order;
          // Every tile draws with the ring's material; it only says which columns are its own.
          m.onBeforeRender = () => {
            this.u.uTile.value.set(tx * TW, tz * TW);
            mat.uniformsNeedUpdate = true;
          };
          this.group.add(m);
          return m;
        };
        tile.terrain = make(this.terrainMat, 0);
        tile.water = make(this.waterMat, 1);
        this.tiles.push(tile);
      }
    }
  }

  /** Show a generated square (`d`, as parsed from the backend). With `morph`, the ground eases
   * from what it showed before (the same square, with other settings). */
  setData(d, morph, gen) {
    const W = d.w, N = W * W;
    const same = this.has && this.W === W && this.x0 === d.x0 && this.z0 === d.z0;
    if (this.W !== W || !this.data) this.allocate(W);
    const blend = morph && same;
    // What it showed becomes what it eases from (or the new data, without easing).
    if (blend) {
      this.dataPrevArr.set(this.dataArr);
      this.cur = 1 - this.cur;
    }
    const a = this.dataArr;
    for (let i = 0; i < N; i++) {
      a[4 * i] = d.top[i];
      a[4 * i + 1] = Number.isFinite(d.water[i]) ? d.water[i] : NONE;
      a[4 * i + 2] = d.mat[i] + 256 * d.soil[i];
      a[4 * i + 3] = d.climate[2 * i] + 256 * d.climate[2 * i + 1];
    }
    if (!blend) this.dataPrevArr.set(a);
    this.data.needsUpdate = true;
    this.dataPrev.needsUpdate = true;
    this.x0 = d.x0;
    this.z0 = d.z0;
    this.stride = d.stride;
    this.top = Float32Array.from(d.top);
    this.water = Float32Array.from(d.water);
    this.stats = d.stats;
    this.gen = gen;
    this.u.uStride.value = d.stride;
    this.u.uOrigin.value.set(d.x0, d.z0);
    this.u.uData.value = this.data;
    this.u.uDataPrev.value = this.dataPrev;
    this.bounds(blend);
    this.u.uMorph.value = blend ? 0 : 1;
    this.morphStart = performance.now();
    this.morphing = blend;
  }

  /** Each tile's bounding sphere, for skipping tiles off screen. */
  bounds(withPrev) {
    const { W, TW, stride, top, water } = this;
    const prev = withPrev ? this.dataPrevArr : null;
    for (const t of this.tiles) {
      let lo = Infinity, hi = -Infinity;
      for (let z = t.tz * TW; z < Math.min(W, (t.tz + 1) * TW); z++) {
        for (let x = t.tx * TW; x < Math.min(W, (t.tx + 1) * TW); x++) {
          const i = z * W + x;
          lo = Math.min(lo, top[i]);
          hi = Math.max(hi, top[i], Number.isFinite(water[i]) ? water[i] : -Infinity);
          if (prev) {
            lo = Math.min(lo, prev[4 * i]);
            hi = Math.max(hi, prev[4 * i], prev[4 * i + 1]);
          }
        }
      }
      const half = (TW * stride) / 2;
      const cx = this.x0 + t.tx * TW * stride + half, cz = this.z0 + t.tz * TW * stride + half;
      const mid = (lo + hi) / 2, depth = (hi - lo) / 2 + 4 * stride;
      for (const m of [t.terrain, t.water]) m.geometry.boundingSphere.set(new THREE.Vector3(cx, mid, cz), Math.hypot(half, half, depth));
      t.rect = [this.x0 + t.tx * TW * stride, this.z0 + t.tz * TW * stride, this.x0 + (t.tx + 1) * TW * stride, this.z0 + (t.tz + 1) * TW * stride];
    }
  }

  /** Work out the ground (corners, occlusion, shadow, slope) from the data, and from the next
   * coarser ring near the edge. */
  ground(coarse) {
    if (!this.has) return;
    const r = this.r, pu = r.passMat.uniforms;
    const useCoarse = coarse?.has && coarse.targets;
    pu.uData.value = this.data;
    pu.uW.value = this.W;
    pu.uStride.value = this.stride;
    pu.uOrigin.value.set(this.x0, this.z0);
    pu.uHasCoarse.value = useCoarse ? 1 : 0;
    pu.uCoarseData.value = useCoarse ? coarse.data : this.data;
    pu.uCoarseW.value = useCoarse ? coarse.W : 1;
    pu.uCoarseStride.value = useCoarse ? coarse.stride : 1;
    pu.uCoarseOrigin.value.set(useCoarse ? coarse.x0 : 0, useCoarse ? coarse.z0 : 0);
    const target = this.targets[this.cur];
    r.gl.setRenderTarget(target);
    r.gl.render(r.passScene, r.passCam);
    r.gl.setRenderTarget(null);
    this.u.uCorners.value = target.textures[0];
    this.u.uAux.value = target.textures[1];
    if (!this.morphing) this.u.uCornersPrev.value = target.textures[0];
    else this.u.uCornersPrev.value = this.targets[1 - this.cur].textures[0];
    // The ring's edge eases into the coarser ring's ground.
    this.u.uHasCoarse.value = useCoarse ? 1 : 0;
    this.u.uCoarseCorners.value = useCoarse ? coarse.u.uCorners.value : target.textures[0];
    this.u.uCoarseW.value = useCoarse ? coarse.W : 1;
    this.u.uCoarseStride.value = useCoarse ? coarse.stride : 1;
    this.u.uCoarseOrigin.value.set(useCoarse ? coarse.x0 : 0, useCoarse ? coarse.z0 : 0);
    // Real blocks: the corners on this side too, for standing plants on the ground.
    if (this.stride === 1) {
      if (this.corners?.length !== this.W * this.W * 4) this.corners = new Float32Array(this.W * this.W * 4);
      r.gl.readRenderTargetPixels(target, 0, 0, this.W, this.W, this.corners, undefined, 0);
    } else {
      this.corners = null;
    }
  }

  /** Leave the columns inside `rect` (a finer ring) to it. */
  setHole(rect) {
    this.hole = rect;
    this.u.uHole.value.set(...(rect ?? NO_HOLE));
  }

  /** Which tiles to draw: shown at all, and not wholly under a finer ring. */
  updateVisibility() {
    const show = this.active && this.has && this.r.terrainVisible;
    this.group.visible = show;
    if (!show) return;
    const h = this.hole;
    for (const t of this.tiles) {
      const under = h && t.rect && t.rect[0] >= h[0] && t.rect[1] >= h[1] && t.rect[2] <= h[2] && t.rect[3] <= h[3];
      t.terrain.visible = !under;
      t.water.visible = !under;
    }
  }

  tick(now) {
    if (!this.morphing) return;
    const t = (now - this.morphStart) / MORPH_MS;
    this.u.uMorph.value = ease(t);
    if (t >= 1) {
      this.morphing = false;
      this.u.uCornersPrev.value = this.u.uCorners.value;
    }
  }

  /** Surface height (solid or water) at a world position, or null outside this ring. */
  groundAt(x, z) {
    if (!this.has) return null;
    const xi = Math.floor((x - this.x0) / this.stride), zi = Math.floor((z - this.z0) / this.stride);
    if (xi < 0 || zi < 0 || xi >= this.W || zi >= this.W) return null;
    const i = zi * this.W + xi;
    const w = this.water[i];
    return Number.isFinite(w) ? Math.max(this.top[i], w - WATER_DROP) : this.top[i];
  }
}

export class Renderer {
  constructor(canvas, tex, materialNames, bands) {
    this.canvas = canvas;
    this.gl = new THREE.WebGLRenderer({ canvas, antialias: true, powerPreference: 'high-performance' });
    this.gl.setPixelRatio(Math.min(window.devicePixelRatio, 2));
    this.scene = new THREE.Scene();
    this.camera = new THREE.PerspectiveCamera(70, 1, 0.1, 40000);
    // Drawn in linear light, bright as day, then bloom and a filmic grade (as shader packs do).
    this.composer = new EffectComposer(this.gl, new THREE.WebGLRenderTarget(1, 1, { type: THREE.HalfFloatType, samples: 4 }));
    this.composer.addPass(new RenderPass(this.scene, this.camera));
    this.bloom = new UnrealBloomPass(new THREE.Vector2(1, 1), 0.22, 0.55, 1.6);
    this.composer.addPass(this.bloom);
    this.grade = new ShaderPass(GRADE);
    this.composer.addPass(this.grade);
    this.orbit = new OrbitControls(this.camera, canvas);
    this.orbit.enableDamping = true;
    this.orbit.maxPolarAngle = Math.PI * 0.495;
    this.orbit.zoomToCursor = true;
    this.look = new PointerLockControls(this.camera, canvas);
    this.base = columnGeometry();
    const mats = materialUniforms(materialNames);
    this.shared = {
      uTex: { value: tex.array },
      uGrass: { value: tex.colormap },
      uMatA: { value: mats.a },
      uMatB: { value: mats.b },
      uBands: { value: bandLayers(bands) },
      uOwner: { value: new THREE.DataTexture(new Uint8Array(4), 1, 1) },
      uOwnerSize: { value: 1 },
      uSelected: { value: -1 },
      uGrid: { value: 0 },
      uRingTint: { value: 0 },
      // The atmosphere (see atmosphere.js), set from the time of day.
      uSun: { value: new THREE.Vector3(0, 1, 0) },
      uSunColor: { value: new THREE.Vector3() },
      uZenith: { value: new THREE.Vector3() },
      uHorizon: { value: new THREE.Vector3() },
      uHorizonSun: { value: new THREE.Vector3() },
      uGlow: { value: new THREE.Vector3() },
      uFogDensity: { value: 1 / 9000 },
      uFogFalloff: { value: 1 / 140 },
      uSeaLevel: { value: 63 },
      uTime: { value: 0 },
      uWaterLayer: { value: WATER_LAYER },
      uWaterTint: { value: new THREE.Vector3(63 / 255, 118 / 255, 228 / 255) },
    };
    // The sun's shadows from trees and plants (adds its uniforms to the shared ones).
    this.shadows = new SunShadows(this.shared);
    this.shadows.init(this.gl);
    // The ground pass, drawn into each ring's targets.
    const kind = new Float32Array(32);
    materialNames.forEach((name, i) => { kind[i] = LAYER_KIND[name] ?? 2; });
    this.passMat = new THREE.ShaderMaterial({
      glslVersion: THREE.GLSL3,
      vertexShader: PASS_VS,
      fragmentShader: PASS_FS,
      uniforms: {
        uData: { value: null }, uCoarseData: { value: null }, uW: { value: 1 }, uStride: { value: 1 }, uOrigin: { value: new THREE.Vector2() },
        uHasCoarse: { value: 0 }, uCoarseW: { value: 1 }, uCoarseStride: { value: 1 }, uCoarseOrigin: { value: new THREE.Vector2() },
        uKind: { value: Array.from(kind) }, uSun: this.shared.uSun,
      },
      depthTest: false,
      depthWrite: false,
    });
    // The sky: a dome around the camera, drawn behind everything.
    this.skyDome = new THREE.Mesh(new THREE.SphereGeometry(1, 48, 24), new THREE.ShaderMaterial({
      uniforms: this.shared, vertexShader: SKY_VS, fragmentShader: SKY_FS, side: THREE.BackSide, depthWrite: false,
    }));
    this.skyDome.frustumCulled = false;
    this.skyDome.renderOrder = -1;
    this.scene.add(this.skyDome);
    this.hours = 14;
    this.setTimeOfDay(14);
    this.passScene = new THREE.Scene();
    this.passScene.add(new THREE.Mesh(new THREE.PlaneGeometry(2, 2), this.passMat));
    this.passCam = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 1);

    this.rings = [];
    this.ringSize = 512; // columns across each ring
    this.gen = 0; // settings generation: rings showing an older one are out of date
    this.morphNext = false;
    this.terrainVisible = true;
    this.forest = new Forest(this);
    // Every tree out to the whole continent, as seen from afar.
    this.farForest = new FarForest(this);
    this.domain = 0;
    this.mode = 'orbit';
    this.fly = false;
    this.keys = new Set();
    this.onModeChange = () => {};
    this.onPick = () => {};
    this.raycaster = new THREE.Raycaster();

    new ResizeObserver(() => this.resize()).observe(canvas.parentElement);
    this.resize();
    addEventListener('keydown', (e) => {
      if (this.mode !== 'walk' || e.target.closest?.('input, textarea')) return;
      this.keys.add(e.code);
      if (e.code === 'KeyF') this.fly = !this.fly;
      if (e.code === 'Space') e.preventDefault();
    });
    addEventListener('keyup', (e) => this.keys.delete(e.code));
    // Walking, a click takes the mouse to look round. Orbiting, a single click does nothing, so
    // clicking into the window or the end of a short drag never moves the camera; a double-click
    // looks at the spot under it.
    canvas.addEventListener('click', () => {
      if (this.mode === 'walk' && !this.look.isLocked) this.look.lock();
    });
    canvas.addEventListener('dblclick', (e) => {
      if (this.mode !== 'orbit') return;
      const p = this.pick(e.clientX, e.clientY);
      if (p) this.onPick(p);
    });
    this.last = performance.now();
    this.gl.setAnimationLoop(() => this.frame());
  }

  /** Vertical field of view in degrees (a photo's lens, to line the land up with it). */
  setFov(deg) {
    this.camera.fov = deg;
    this.camera.updateProjectionMatrix();
  }

  /** Where the orbit camera is and looks: { pos, target, fov }. */
  getView() {
    const p = this.camera.position, t = this.orbit.target;
    return { pos: [p.x, p.y, p.z], target: [t.x, t.y, t.z], fov: this.camera.fov };
  }

  setView(v) {
    this.setMode('orbit');
    this.camera.position.set(...v.pos);
    this.orbit.target.set(...v.target);
    if (v.fov) this.setFov(v.fov);
    this.orbit.update();
  }

  /** Stop drawing while something else (the tree lab) has the viewport. */
  pause() {
    this.gl.setAnimationLoop(null);
  }

  resume() {
    this.last = performance.now();
    this.gl.setAnimationLoop(() => this.frame());
    this.resize();
  }

  resize() {
    const r = this.canvas.parentElement.getBoundingClientRect();
    this.gl.setSize(r.width, r.height, false);
    this.composer.setSize(r.width, r.height);
    this.camera.aspect = r.width / Math.max(1, r.height);
    this.camera.updateProjectionMatrix();
  }

  /** Time of day in hours (0–24): where the sun is, and the sky's and light's colours. */
  setTimeOfDay(hours) {
    this.hours = hours;
    const k = skyAt(hours);
    const u = this.shared;
    u.uSun.value.copy(k.sun);
    u.uSunColor.value.set(...k.sunColor);
    u.uZenith.value.set(...k.zenith);
    u.uHorizon.value.set(...k.horizon);
    u.uHorizonSun.value.set(...k.horizonSun);
    u.uGlow.value.set(...k.glow);
    // The terrain's shadows fall the new way.
    for (const r of this.rings ?? []) r.ground(this.rings[r.k + 1]);
  }

  setGrid(on) {
    this.shared.uGrid.value = on ? 1 : 0;
  }

  /** Region of every continent cell (`n` × `n`, u16), over a square `size` blocks wide. */
  setOwners(owner, n, size) {
    const px = new Uint8Array(n * n * 4);
    for (let i = 0; i < n * n; i++) {
      px[i * 4] = owner[i] & 255;
      px[i * 4 + 1] = owner[i] >> 8;
      px[i * 4 + 3] = 255;
    }
    const t = new THREE.DataTexture(px, n, n);
    t.magFilter = THREE.NearestFilter;
    t.minFilter = THREE.NearestFilter;
    t.needsUpdate = true;
    this.shared.uOwner.value.dispose();
    this.shared.uOwner.value = t;
    this.shared.uOwnerSize.value = size;
  }

  /** Dim everything but region `k` (null for none). */
  setSelected(k) {
    this.shared.uSelected.value = k ?? -1;
  }

  /** Draw the trees and plants of the ring of real blocks (`parseFlora`; null to clear them). */
  setFlora(flora, colormap) {
    const ring = this.blocks();
    if (!flora || !ring || ring.x0 !== flora.x0 || ring.z0 !== flora.z0 || ring.W !== flora.w) this.forest.clear();
    else return this.forest.set(flora, ring, colormap);
  }

  setFloraVisible(on) {
    this.floraWanted = on;
  }

  // --- the rings ---

  /** The continent's size in blocks, and columns across each ring (512 or 1024). */
  configure(domain, ringSize) {
    const changed = domain !== this.domain || ringSize !== this.ringSize;
    this.domain = domain;
    this.ringSize = ringSize;
    for (const r of this.rings) r.u.uDomain.value = domain;
    if (changed) {
      for (const r of this.rings) r.dispose();
      this.rings = [];
      this.farForest.clear();
    }
  }

  /** The settings changed: every ring is out of date (and eases into its new ground, with `morph`). */
  invalidate(morph) {
    this.gen++;
    this.morphNext = morph;
    for (const r of this.rings) r.inflight = false;
  }

  /** Where the rings centre: under the camera. */
  centre() {
    const p = this.camera.position;
    return [Math.min(this.domain, Math.max(0, p.x)), Math.min(this.domain, Math.max(0, p.z))];
  }

  /**
   * The squares the view needs next, finest first: rings around the camera, real blocks in the
   * first and each further ring at twice the spacing over twice the width, until one covers the
   * whole continent. A ring moves once the camera has gone an eighth of its width from its
   * centre. High above the ground the finest rings are left out (they'd be under a pixel a
   * column). Each square: { id, k, x0, z0, w, stride, gen, morph }.
   */
  plan() {
    const D = this.domain, N = this.ringSize;
    if (!D) return [];
    const L = Math.max(1, Math.ceil(Math.log2(D / N)) + 1);
    while (this.rings.length < L) {
      const r = new Ring(this, this.rings.length);
      r.u.uDomain.value = D;
      this.rings.push(r);
    }
    while (this.rings.length > L) this.rings.pop().dispose();
    const [cx, cz] = this.centre();
    const above = Math.max(1, this.camera.position.y - this.groundAt(cx, cz));
    const kMin = Math.min(L - 1, Math.max(0, Math.floor(Math.log2(above / (N / 4)))));
    const out = [];
    for (let k = 0; k < L; k++) {
      const ring = this.rings[k];
      ring.active = k >= kMin;
      if (!ring.active) continue;
      const s = 1 << k, span = N * s;
      let x0 = 0, z0 = 0, w = Math.ceil(D / s);
      if (span < D && k < L - 1) {
        // Snapped to the next ring's columns, so the hole it leaves there is whole columns.
        const snap = 2 * s, max = Math.floor((D - span) / snap) * snap;
        const place = (c) => Math.max(0, Math.min(max, Math.round((c - span / 2) / snap) * snap));
        x0 = place(cx);
        z0 = place(cz);
        w = N;
      }
      const t = ring.target;
      if (!t || t.w !== w || t.stride !== s || Math.abs(t.x0 - x0) > span / 8 || Math.abs(t.z0 - z0) > span / 8) {
        ring.target = { x0, z0, w, stride: s };
      }
      const want = ring.target;
      const shows = ring.has && ring.x0 === want.x0 && ring.z0 === want.z0 && ring.W === want.w && ring.stride === s;
      if ((!shows || ring.gen !== this.gen) && !ring.inflight) {
        out.push({ id: `r${k}`, k, ...want, gen: this.gen, morph: this.morphNext && shows });
      }
    }
    return out;
  }

  /** A square arrived from the backend. Returns false if it's no longer wanted. */
  setSquare(d, req) {
    const ring = this.rings[req.k];
    if (!ring) return false;
    ring.inflight = false;
    // From before the rings were resized, or older than what it shows.
    if (d.w !== ring.target?.w || d.stride !== ring.target?.stride) return false;
    if (req.gen !== this.gen && ring.gen === this.gen) return false;
    // The trees and plants were planted on the ring of real blocks where it was.
    if (req.k === 0 && (d.x0 !== ring.x0 || d.z0 !== ring.z0 || d.w !== ring.W)) this.forest.clear();
    ring.setData(d, req.morph, req.gen);
    this.farForest.set(req.k, d.lod ?? null);
    // The ground pass for it, and for the next finer ring, which eases into it at its edge.
    ring.ground(this.rings[req.k + 1]);
    if (this.rings[req.k - 1]?.has) this.rings[req.k - 1].ground(ring);
    return true;
  }

  /** The finest ring showing real blocks, if any (where trees and plants are drawn). */
  blocks() {
    const r = this.rings[0];
    return r?.active && r.has && r.stride === 1 ? r : null;
  }

  /** Each ring leaves a hole where the next finer ring that's showing lies. */
  updateRings() {
    let inner = null;
    for (const r of this.rings) {
      r.setHole(inner);
      r.updateVisibility();
      // Its far trees too, where trees are shown, giving way to the finer ring inside it.
      this.farForest.show(r.k, this.floraWanted !== false && r.active && r.has, inner);
      if (r.active && r.has) inner = r.rect();
    }
    // The ring of real blocks' far trees stand aside once its real trees are planted.
    this.farForest.hide(0, !!this.forest.data && this.forest.group.visible);
  }

  /** Orbit view of the whole continent. */
  frameContinent() {
    const D = this.domain || 1024;
    const s = this.rings[this.rings.length - 1]?.stats;
    const lo = s?.min_y ?? 60, hi = s?.max_y ?? 120;
    this.orbit.target.set(D / 2, (lo + hi) / 4, D / 2);
    this.camera.position.set(D * 0.05, hi + D * 0.55, D * 1.25);
    this.orbit.update();
  }

  /** Orbit view close to the ground around (x, z), or where the camera looks. */
  frameClose(x, z) {
    const t = this.orbit.target;
    const cx = x ?? t.x, cz = z ?? t.z;
    const c = this.groundAt(cx, cz);
    const dist = 380;
    this.orbit.target.set(cx, c, cz);
    // Three-quarter view from the south-west, high enough to see over the near relief.
    this.camera.position.set(cx - dist * 0.5, c + dist * 0.35, cz + dist * 0.8);
    this.orbit.update();
  }

  /** Move the orbit view to look at (x, z), keeping its angle and distance. */
  lookAt(x, z) {
    const t = this.orbit.target, p = this.camera.position;
    const y = this.groundAt(x, z);
    const off = p.clone().sub(t);
    this.orbit.target.set(x, y, z);
    this.camera.position.set(x + off.x, y + off.y, z + off.z);
    this.orbit.update();
  }

  /** Surface height at a world position, from the finest ring there. */
  groundAt(x, z) {
    for (const r of this.rings) {
      if (!r.active) continue;
      const g = r.groundAt(x, z);
      if (g != null) return g;
    }
    return 63;
  }

  /** World position under the cursor, by marching the view ray over the rings' heights. */
  pick(clientX, clientY) {
    const r = this.canvas.getBoundingClientRect();
    const ndc = new THREE.Vector2(((clientX - r.left) / r.width) * 2 - 1, -((clientY - r.top) / r.height) * 2 + 1);
    this.raycaster.setFromCamera(ndc, this.camera);
    const { origin: o, direction: d } = this.raycaster.ray;
    for (let t = 0; t < this.camera.far;) {
      const x = o.x + d.x * t, y = o.y + d.y * t, z = o.z + d.z * t;
      let g = null, s = 1;
      for (const ring of this.rings) {
        if (!ring.active) continue;
        g = ring.groundAt(x, z);
        if (g != null) { s = ring.stride; break; }
      }
      if (g != null && y <= g) return { x, z };
      if (y < -200) break;
      t += Math.max(0.5, s / 2);
    }
    return null;
  }

  setMode(mode) {
    if (mode === this.mode) return;
    this.mode = mode;
    if (mode === 'walk') {
      this.orbit.enabled = false;
      const t = this.orbit.target;
      this.camera.position.set(t.x, this.groundAt(t.x, t.z) + EYE, t.z);
      this.camera.rotation.set(0, 0, 0);
      this.fly = false;
    } else {
      this.look.unlock();
      this.orbit.enabled = true;
      const p = this.camera.position;
      const dir = new THREE.Vector3();
      this.camera.getWorldDirection(dir);
      this.orbit.target.set(p.x + dir.x * 40, this.groundAt(p.x + dir.x * 40, p.z + dir.z * 40), p.z + dir.z * 40);
      this.camera.position.set(p.x - dir.x * 60, p.y + 50, p.z - dir.z * 60);
    }
    this.keys.clear();
    this.onModeChange(mode);
  }

  frame() {
    const now = performance.now();
    const dt = Math.min(0.1, (now - this.last) / 1000);
    this.last = now;
    for (const r of this.rings) r.tick(now);
    if (this.mode === 'walk' && this.rings.some((r) => r.has)) this.walk(dt);
    else this.orbit.update();
    this.updateRings();
    // Trees and plants stand only where real blocks are drawn.
    this.forest.setVisible(this.floraWanted !== false && this.blocks() !== null);
    if (this.forest.group.visible) {
      const c = this.camera.position;
      this.forest.update(c.x, c.y, c.z);
    }
    // Keep depth precision usable from first person up to the whole-continent view.
    const dist = this.mode === 'orbit' ? this.camera.position.distanceTo(this.orbit.target) : 0;
    const near = Math.min(50, Math.max(0.1, dist * 0.004));
    const far = Math.max(4000, dist * 4 + this.domain * 2);
    // Haze thickens over kilometres on the ground; looking down from far off it thins, so the
    // whole continent stays clear.
    this.shared.uFogDensity.value = 1 / Math.max(9000, dist * 6);
    this.shared.uTime.value = now / 1000;
    if (near !== this.camera.near || far !== this.camera.far) {
      this.camera.near = near;
      this.camera.far = far;
      this.camera.updateProjectionMatrix();
    }
    this.skyDome.position.copy(this.camera.position);
    this.skyDome.scale.setScalar(this.camera.far * 0.9);
    this.drawShadows();
    this.composer.render();
  }

  /** The sun's shadow maps of the trees and plants: finely where you look, coarsely over the ring. */
  drawShadows() {
    const f = this.forest;
    const on = f.group.visible && !!f.data;
    this.shared.uShadowOn.value = on ? 1 : 0;
    if (!on) return;
    const ring = f.data.ring;
    let fine = null;
    if (this.mode === 'orbit') {
      // From far off the fine map would add nothing.
      if (this.camera.position.distanceTo(this.orbit.target) < 300) fine = this.orbit.target.clone();
    } else {
      const dir = new THREE.Vector3();
      this.camera.getWorldDirection(dir);
      dir.y = 0;
      fine = this.camera.position.clone().addScaledVector(dir.normalize(), 40);
    }
    const coarse = new THREE.Vector3(ring.x0 + ring.W / 2, (fine ?? this.orbit.target).y, ring.z0 + ring.W / 2);
    this.shadows.setCoarseRadius(ring.W * 0.625);
    this.shadows.draw(this.gl, fine, coarse, this.shared.uSun.value, f.stamp, (cam) => f.drawShadow(this.gl, cam));
  }

  walk(dt) {
    const k = this.keys;
    const sprint = k.has('ShiftLeft') || k.has('ShiftRight');
    const speed = this.fly ? (sprint ? SPEED.flySprint : SPEED.fly) : (sprint ? SPEED.sprint : SPEED.walk);
    const fwd = (k.has('KeyW') ? 1 : 0) - (k.has('KeyS') ? 1 : 0);
    const side = (k.has('KeyD') ? 1 : 0) - (k.has('KeyA') ? 1 : 0);
    const norm = fwd && side ? Math.SQRT1_2 : 1;
    if (fwd) this.look.moveForward(fwd * speed * norm * dt);
    if (side) this.look.moveRight(side * speed * norm * dt);
    const p = this.camera.position;
    const D = this.domain || 1;
    p.x = Math.min(D - 0.5, Math.max(0.5, p.x));
    p.z = Math.min(D - 0.5, Math.max(0.5, p.z));
    const ground = this.groundAt(p.x, p.z) + EYE;
    if (this.fly) {
      const up = (k.has('Space') ? 1 : 0) - (k.has('KeyC') ? 1 : 0);
      p.y = Math.max(ground, p.y + up * speed * dt);
    } else {
      p.y += (ground - p.y) * Math.min(1, dt * 14);
    }
  }

  /** Camera position in world block coordinates, for the minimap. */
  cameraWorld() {
    return { x: this.camera.position.x, z: this.camera.position.z };
  }
}
