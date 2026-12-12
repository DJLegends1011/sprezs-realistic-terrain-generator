// Trees seen from afar, out to the whole continent: for every ring of the view, each tree the
// backend places there (flora::plant_lod, where the real one will stand, of its species and
// about its size) drawn as a crown on a trunk, textured with its own foliage and bark at block
// scale: a spire for a conifer, a rounded crown for a broadleaf, a column for a cactus. Each
// ring's trees give way to the next finer ring's inside it, and the innermost ring's to the
// real trees once they're planted.
import * as THREE from 'three';
import { ATMOSPHERE } from './atmosphere.js';

// The mod's foliage tones (TerrainToolClient.TONE_COLOURS), as in forest.js.
// A fifth: the foliage green the game gives leaves coloured by biome (jungle: grey in its
// texture), as forest.js has it.
const TONES = [[255, 255, 255], [228, 236, 214], [244, 234, 198], [210, 218, 200], [107, 191, 56]].map((c) => new THREE.Vector3(...c.map((v) => v / 255)));
const BIOME_TINTED = /^jungle$/;
// iInfo.y: what an instance is.
const TRUNK = 0, BROAD = 1, SPIRE = 2, CACTUS = 3;
// A hole that holds nothing.
const NO_HOLE = [1e9, 1e9, -1e9, -1e9];

const VS = /* glsl */ `
precision highp float;
attribute vec3 iPos;
attribute vec3 iSize;
attribute vec4 iInfo;
uniform vec4 uHole;
uniform float uHide;
uniform vec3 uTones[5];
varying vec3 vPos;
varying vec3 vN;
varying float vLayer;
varying float vLeafy;
varying vec3 vTint;
varying float vShade;
void main() {
  // Where a finer ring (or the real trees) is drawn, none.
  if (uHide > 0.5 || (iPos.x >= uHole.x && iPos.z >= uHole.y && iPos.x < uHole.z && iPos.z < uHole.w)) {
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
    return;
  }
  vec3 p = position;
  vec3 n = normal;
  // A conifer narrows to a point.
  if (abs(iInfo.y - ${SPIRE}.0) < 0.5) {
    p.xz *= 1.0 - 0.85 * p.y;
    n = normalize(n + vec3(0.0, 0.42 * (1.0 - abs(n.y)), 0.0));
  }
  vec3 w = iPos + p * iSize;
  vPos = w;
  vN = n;
  vLayer = iInfo.x;
  vLeafy = abs(iInfo.y - ${BROAD}.0) < 0.5 || abs(iInfo.y - ${SPIRE}.0) < 0.5 ? 1.0 : 0.0;
  vTint = vLeafy > 0.5 ? uTones[int(iInfo.z)] : vec3(1.0);
  // A crown is darker toward its base and inside, as the real ones are under their own leaves.
  vShade = vLeafy > 0.5 ? 0.45 + 0.55 * clamp(p.y, 0.0, 1.0) : 1.0;
  gl_Position = projectionMatrix * viewMatrix * vec4(w, 1.0);
}
`;

const FS = /* glsl */ `
precision highp float;
precision highp sampler2DArray;
uniform sampler2DArray uFlora;
varying vec3 vPos;
varying vec3 vN;
varying float vLayer;
varying float vLeafy;
varying vec3 vTint;
varying float vShade;
${ATMOSPHERE}
void main() {
  vec3 n = normalize(vN);
  // The texture a block at a time, on whichever face this is.
  vec2 uv = abs(n.y) > 0.6 ? vPos.xz : abs(n.x) > abs(n.z) ? vec2(vPos.z, -vPos.y) : vec2(vPos.x, -vPos.y);
  vec3 albedo = toLinear(textureGrad(uFlora, vec3(fract(uv), vLayer), dFdx(uv), dFdy(uv)).rgb * vTint);
  vec3 col;
  if (vLeafy > 0.5) {
    float ndl = 0.55 + 0.45 * max(dot(n, uSun), 0.0);
    vec3 sky = mix((uHorizon + uHorizonSun) * 0.28, uZenith * 1.1, 0.75);
    // About as much sun as a real crown's leaves get on average, most of them in the shade of
    // others, and the sky through the gaps.
    col = albedo * (uSunColor * ndl * 0.5 + sky * 0.45) * vShade;
  } else {
    col = lightOf(albedo, n, 1.0, 0.8);
  }
  gl_FragColor = vec4(hazeOf(col, vPos), 1.0);
}
`;

/** A rounded crown: a box subdivided and pulled most of the way to a sphere. */
function blob() {
  const g = new THREE.BoxGeometry(1, 1, 1, 3, 3, 3);
  const pos = g.attributes.position;
  const v = new THREE.Vector3();
  for (let i = 0; i < pos.count; i++) {
    v.fromBufferAttribute(pos, i);
    const s = v.clone().normalize().multiplyScalar(0.5);
    v.lerp(s, 0.7);
    pos.setXYZ(i, v.x, v.y + 0.5, v.z);
  }
  g.computeVertexNormals();
  return g;
}

/** A box standing on the origin, 1 wide and 1 tall. */
function column() {
  const g = new THREE.BoxGeometry(1, 1, 1);
  g.translate(0, 0.5, 0);
  return g;
}

export class FarForest {
  /** `r`: the renderer (its scene, shared uniforms and the forest's block models). */
  constructor(r) {
    this.r = r;
    this.blocks = r.forest.blocks;
    this.group = new THREE.Group();
    r.scene.add(this.group);
    this.rings = []; // per ring: { boxes, blobs, mat, version }
    this.geo = { box: column(), blob: blob() };
    this.layers = new Map(); // kind key → { leaf, log }
  }

  /** Texture layers of a kind's foliage and bark (loaded with the block models if need be). */
  async layersFor(kinds) {
    const want = kinds.filter((k) => !this.layers.has(`${k.leaf}|${k.wood}|${k.form}`));
    if (want.length) {
      await this.blocks.prepare([...new Set(want.flatMap((k) => [`terraintool:${k.leaf}_foliage`, `minecraft:${k.wood}_log`, 'minecraft:cactus']))]);
      const find = (test) => { for (const [id, l] of this.blocks.layerOf) if (test(id)) return l; return 0; };
      for (const k of want) {
        const leaf = this.blocks.bake(`terraintool:${k.leaf}_foliage`, 0)[0]?.layer
          ?? find((id) => id.includes(`foliage_${k.leaf}`) || id.includes(`${k.leaf}_foliage`) || id.includes(`${k.leaf}_leaves`));
        const log = this.blocks.layerOf.get(`minecraft:block/${k.wood}_log`) ?? find((id) => id.includes(`${k.wood}_log`));
        const cactus = this.blocks.layerOf.get('minecraft:block/cactus_side') ?? find((id) => id.includes('cactus'));
        this.layers.set(`${k.leaf}|${k.wood}|${k.form}`, { leaf, log, cactus });
      }
    }
    return kinds.map((k) => this.layers.get(`${k.leaf}|${k.wood}|${k.form}`));
  }

  ring(k) {
    let fr = this.rings[k];
    if (!fr) {
      const mat = new THREE.ShaderMaterial({
        uniforms: {
          ...this.r.shared,
          uFlora: { value: this.blocks.texture },
          uHole: { value: new THREE.Vector4(...NO_HOLE) },
          uHide: { value: 0 },
          uTones: { value: TONES },
        },
        vertexShader: VS,
        fragmentShader: FS,
      });
      fr = this.rings[k] = { mat, boxes: null, blobs: null, version: 0 };
    }
    return fr;
  }

  /** Ring `k`'s trees, from its square's far trees (\`layer.lod\`, see main.js parse). */
  async set(k, lod) {
    const fr = this.ring(k);
    const version = ++fr.version;
    if (!lod || !lod.count) {
      this.clearRing(fr);
      return;
    }
    const layers = await this.layersFor(lod.kinds);
    if (version !== fr.version) return; // newer trees came in meanwhile
    const dv = lod.view;
    // Instances: boxes (trunks, spires, cacti) and blobs (broadleaf crowns).
    const box = [], blobs = [];
    for (let i = 0; i < lod.count; i++) {
      const o = 16 * i;
      const x = dv.getInt32(o, true) + 0.5, z = dv.getInt32(o + 4, true) + 0.5, y = dv.getInt16(o + 8, true);
      const kind = lod.kinds[dv.getUint8(o + 10)], lay = layers[dv.getUint8(o + 10)];
      const flags = dv.getUint8(o + 11), dead = (flags & 4) !== 0;
      const tone = BIOME_TINTED.test(kind.leaf) ? 4 : flags & 3;
      const h = dv.getUint8(o + 12), base = Math.min(dv.getUint8(o + 13), h - 1), rad = dv.getUint8(o + 14) / 4;
      if (kind.form === 'cactus') {
        box.push(x, y, z, 1, h, 1, lay.cactus, CACTUS, 0, 0);
        continue;
      }
      // The trunk, up into the crown (only the trunk, broken off, if it's dead).
      const tw = Math.min(2, Math.max(0.6, 0.16 * rad));
      const th = dead ? 0.7 * h : base + 0.35 * (h - base);
      box.push(x, y, z, tw, Math.max(1, th), tw, lay.log, TRUNK, 0, 0);
      if (dead) continue;
      const cw = Math.max(1, 2 * rad), ch = Math.max(1, h - base);
      if (kind.form === 'conifer') box.push(x, y + base, z, cw, ch, cw, lay.leaf, SPIRE, tone, 0);
      else blobs.push(x, y + base, z, cw, ch, cw, lay.leaf, BROAD, tone, 0);
    }
    this.clearRing(fr);
    fr.boxes = this.mesh(this.geo.box, box, fr.mat);
    fr.blobs = this.mesh(this.geo.blob, blobs, fr.mat);
  }

  /** An instanced mesh of \`geo\` with instances of 10 floats each: position, size, info. */
  mesh(geo, data, mat) {
    const n = data.length / 10;
    if (!n) return null;
    const g = new THREE.InstancedBufferGeometry();
    g.index = geo.index;
    g.setAttribute('position', geo.attributes.position);
    g.setAttribute('normal', geo.attributes.normal);
    const buf = new THREE.InstancedInterleavedBuffer(new Float32Array(data), 10);
    g.setAttribute('iPos', new THREE.InterleavedBufferAttribute(buf, 3, 0));
    g.setAttribute('iSize', new THREE.InterleavedBufferAttribute(buf, 3, 3));
    g.setAttribute('iInfo', new THREE.InterleavedBufferAttribute(buf, 4, 6));
    g.instanceCount = n;
    const m = new THREE.Mesh(g, mat);
    m.frustumCulled = false;
    this.group.add(m);
    return m;
  }

  clearRing(fr) {
    for (const m of [fr.boxes, fr.blobs]) {
      if (!m) continue;
      this.group.remove(m);
      m.geometry.dispose();
    }
    fr.boxes = fr.blobs = null;
  }

  clear() {
    for (const fr of this.rings) if (fr) { fr.version++; this.clearRing(fr); }
  }

  /** Ring `k` is shown (or not), leaving `hole` (a finer ring's rect, or null) to what's inside. */
  show(k, visible, hole) {
    const fr = this.rings[k];
    if (!fr) return;
    for (const m of [fr.boxes, fr.blobs]) if (m) m.visible = visible;
    fr.mat.uniforms.uHole.value.set(...(hole ?? NO_HOLE));
  }

  /** Whether ring `k`'s trees stand aside for the real ones (the ring of real blocks, planted). */
  hide(k, on) {
    const fr = this.rings[k];
    if (fr) fr.mat.uniforms.uHide.value = on ? 1 : 0;
  }
}
