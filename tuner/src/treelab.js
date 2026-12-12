// The tree lab's view: variants of one species side by side on a gridded floor, block by block
// as an export places them. Branch blocks are stems as thick as theirs with arms to the faces
// and edges they join, logs are full blocks, foliage is leaf cubes, saguaros ribbed columns.
// A figure two blocks tall stands beside them for scale.
import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';

// Face arms (north, east, south, west, up, down) and diagonal half arms, as in terrain-core.
const DIRS = [[0, 0, -1], [1, 0, 0], [0, 0, 1], [-1, 0, 0], [0, 1, 0], [0, -1, 0]];
const DIAGONALS = [
  [0, 1, -1], [0, -1, -1], [0, 1, 1], [0, -1, 1], [1, 1, 0], [1, -1, 0],
  [-1, 1, 0], [-1, -1, 0], [1, 0, -1], [-1, 0, -1], [1, 0, 1], [-1, 0, 1],
];
const BARK = {
  oak: '#6b5236', spruce: '#4a3a2a', birch: '#d9d4c6', dark_oak: '#3e2f20', acacia: '#6e655a',
  poplar: '#9a8f80', cherry: '#4a2a2e', pale_oak: '#8a8478', mangrove: '#5a3a2e', jungle: '#6a5236',
};
const FOLIAGE = {
  maple: '#4e7432', oak: '#3c5e2c', birch: '#709446', willow: '#7a9a48', beech: '#5c883c', aspen: '#b09e42',
  hawthorn: '#304e24', dark_oak: '#304e24', acacia: '#62703c', juniper: '#365440', spruce: '#28462f', fir: '#24402c',
  pine: '#3a5c42', cherry: '#d8a0b8', jungle: '#3f7a2a', azalea: '#5e7a32', pale_oak: '#8e9488',
  orange_poplar: '#c47a2c', red_poplar: '#a8372c', yellow_poplar: '#c9ac34', mangrove: '#4a7a2c',
  palm: '#4a7d28', fan_palm: '#46792f', larch: '#748c31',
};
const CACTUS = '#4c7a3e';

/** Unpacks `grow_trees` (layout in src-tauri/src/lib.rs): [{ voxels, height, reach, vox: [...] }]. */
export function parseTrees(raw) {
  const buf = raw instanceof ArrayBuffer ? raw : new Uint8Array(raw).buffer;
  const dv = new DataView(buf);
  const hl = dv.getUint32(0, true);
  const header = JSON.parse(new TextDecoder().decode(new Uint8Array(buf, 4, hl)));
  let off = (4 + hl + 3) & ~3;
  return header.trees.map((t) => {
    const vox = new Array(t.voxels);
    for (let i = 0; i < t.voxels; i++, off += 12) {
      vox[i] = {
        x: dv.getInt16(off, true), y: dv.getInt16(off + 2, true), z: dv.getInt16(off + 4, true),
        kind: dv.getUint8(off + 6), thick: dv.getUint8(off + 7), conn: dv.getUint8(off + 8), extra: dv.getUint8(off + 9),
        diag: dv.getUint16(off + 10, true),
      };
    }
    return { ...t, vox };
  });
}

export class TreeLab {
  constructor(canvas) {
    this.canvas = canvas;
    this.gl = new THREE.WebGLRenderer({ canvas, antialias: true });
    this.gl.setPixelRatio(Math.min(window.devicePixelRatio, 2));
    this.scene = new THREE.Scene();
    this.scene.background = new THREE.Color('#bcd3e8');
    this.scene.fog = new THREE.Fog('#bcd3e8', 120, 400);
    this.camera = new THREE.PerspectiveCamera(45, 1, 0.1, 2000);
    this.camera.position.set(30, 18, 40);
    this.orbit = new OrbitControls(this.camera, canvas);
    this.orbit.enableDamping = true;
    this.orbit.maxPolarAngle = Math.PI * 0.495;
    this.scene.add(new THREE.HemisphereLight(0xe4efff, 0x5c5444, 1.5));
    const sun = new THREE.DirectionalLight(0xffffff, 1.6);
    sun.position.set(-0.55, 0.72, -0.42);
    this.scene.add(sun);
    const back = new THREE.DirectionalLight(0xffffff, 0.35);
    back.position.set(0.5, 0.3, 0.6);
    this.scene.add(back);
    this.box = new THREE.BoxGeometry(1, 1, 1);
    this.wood = new THREE.MeshLambertMaterial({ color: 0xffffff });
    this.leaves = new THREE.MeshLambertMaterial({ color: 0xffffff });
    this.group = new THREE.Group();
    this.scene.add(this.group);
    // Floor: grass with a grid of blocks, and chunk lines every 16.
    this.floor = new THREE.Mesh(new THREE.PlaneGeometry(1, 1).rotateX(-Math.PI / 2), new THREE.MeshLambertMaterial({ color: '#7c9a58' }));
    this.scene.add(this.floor);
    this.grid = null;
    this.figure = new THREE.Group();
    const skin = new THREE.MeshLambertMaterial({ color: '#c8956d' }), shirt = new THREE.MeshLambertMaterial({ color: '#3a8fb7' }),
      legs = new THREE.MeshLambertMaterial({ color: '#3b3f8f' });
    const part = (m, w, h, d, y) => { const p = new THREE.Mesh(this.box, m); p.scale.set(w, h, d); p.position.y = y; this.figure.add(p); };
    part(legs, 0.5, 0.75, 0.25, 0.375);
    part(shirt, 0.5, 0.75, 0.25, 1.125);
    part(skin, 0.5, 0.5, 0.5, 1.75);
    this.scene.add(this.figure);
    this.foliage = 'solid';
    this.visible = false;
    new ResizeObserver(() => this.resize()).observe(canvas.parentElement);
    this.resize();
  }

  resize() {
    const r = this.canvas.parentElement.getBoundingClientRect();
    if (!r.width || !r.height) return;
    this.gl.setSize(r.width, r.height, false);
    this.camera.aspect = r.width / r.height;
    this.camera.updateProjectionMatrix();
  }

  show(on) {
    this.visible = on;
    this.canvas.hidden = !on;
    if (on) {
      this.resize();
      this.gl.setAnimationLoop(() => { this.orbit.update(); this.gl.render(this.scene, this.camera); });
    } else {
      this.gl.setAnimationLoop(null);
    }
  }

  /** 'solid', 'see-through' or 'hidden' foliage, to see the branches inside a crown. */
  setFoliage(mode) {
    this.foliage = mode;
    this.leaves.transparent = mode === 'see-through';
    this.leaves.opacity = mode === 'see-through' ? 0.28 : 1;
    this.leaves.depthWrite = mode !== 'see-through';
    this.leaves.needsUpdate = true;
    for (const m of this.group.children) if (m.userData.leaves) m.visible = mode !== 'hidden';
  }

  /** Trees from `parseTrees`, of `species` ({ wood, leaf }). Keeps the camera unless `frame`. */
  setTrees(trees, species, frame = false) {
    for (const m of [...this.group.children]) { this.group.remove(m); m.dispose?.(); }
    const reach = Math.max(3, ...trees.map((t) => t.reach));
    const gap = 2 * reach + 5;
    const width = gap * (trees.length - 1);
    const offsets = trees.map((_, i) => i * gap - width / 2);
    // Count instances first.
    let woodN = 0, leafN = 0;
    for (const t of trees) {
      for (const v of t.vox) {
        if (v.kind === 2) leafN++;
        else if (v.kind === 1) woodN++;
        else {
          woodN++;
          for (let k = 0; k < 6; k++) woodN += (v.conn >> k) & 1;
          for (let k = 0; k < 12; k++) woodN += (v.diag >> k) & 1;
        }
      }
    }
    const woodMesh = new THREE.InstancedMesh(this.box, this.wood, Math.max(1, woodN));
    const leafMesh = new THREE.InstancedMesh(this.box, this.leaves, Math.max(1, leafN));
    leafMesh.userData.leaves = true;
    const m = new THREE.Matrix4(), q = new THREE.Quaternion(), s = new THREE.Vector3(), p = new THREE.Vector3(), c = new THREE.Color();
    const X = new THREE.Vector3(1, 0, 0), dir = new THREE.Vector3();
    const bark = new THREE.Color(BARK[species.wood] ?? BARK.oak), green = new THREE.Color(CACTUS);
    const leaf = new THREE.Color(FOLIAGE[species.leaf] ?? FOLIAGE.oak);
    let wi = 0, li = 0;
    const put = (mesh, i, colour) => { m.compose(p, q, s); mesh.setMatrixAt(i, m); mesh.setColorAt(i, colour); };
    trees.forEach((t, ti) => {
      const ox = offsets[ti];
      // A tone per tree, as in game.
      const tone = 0.92 + 0.08 * ((ti * 7) % 4) / 3;
      for (const v of t.vox) {
        const cx = ox + v.x + 0.5, cy = v.y + 0.5, cz = v.z + 0.5;
        if (v.kind === 2) {
          // Foliage a shade lighter toward the outside of the crown.
          const shade = tone * (0.8 + 0.06 * Math.min(v.extra, 4)) * (0.96 + 0.08 * (((v.x * 73856093) ^ (v.y * 19349663) ^ (v.z * 83492791)) & 7) / 7);
          c.copy(leaf).multiplyScalar(shade);
          p.set(cx, cy, cz); q.identity(); s.set(1, 1, 1);
          put(leafMesh, li++, c);
          continue;
        }
        const colour = v.kind === 3 ? green : bark;
        if (v.kind === 1) {
          p.set(cx, cy, cz); q.identity(); s.set(1, 1, 1);
          put(woodMesh, wi++, colour);
          continue;
        }
        const w = v.thick / 16;
        p.set(cx, cy, cz); q.identity(); s.set(w, w, w);
        put(woodMesh, wi++, colour);
        for (let k = 0; k < 6; k++) {
          if (!((v.conn >> k) & 1)) continue;
          const d = DIRS[k];
          p.set(cx + d[0] * 0.25, cy + d[1] * 0.25, cz + d[2] * 0.25);
          q.identity();
          s.set(d[0] ? 0.5 : w, d[1] ? 0.5 : w, d[2] ? 0.5 : w);
          put(woodMesh, wi++, colour);
        }
        for (let k = 0; k < 12; k++) {
          if (!((v.diag >> k) & 1)) continue;
          const d = DIAGONALS[k];
          p.set(cx + d[0] * 0.25, cy + d[1] * 0.25, cz + d[2] * 0.25);
          q.setFromUnitVectors(X, dir.set(d[0], d[1], d[2]).normalize());
          s.set(Math.SQRT1_2, w, w);
          put(woodMesh, wi++, colour);
        }
      }
    });
    woodMesh.count = wi;
    leafMesh.count = li;
    leafMesh.visible = this.foliage !== 'hidden';
    this.group.add(woodMesh, leafMesh);
    // Floor and grid under all of them, the figure beside the first.
    const height = Math.max(4, ...trees.map((t) => t.height + 1));
    const span = Math.ceil((width + 2 * reach + 24) / 16) * 16;
    this.floor.scale.set(span * 3, 1, span * 3);
    if (this.grid) { this.scene.remove(this.grid); this.grid.dispose?.(); }
    this.grid = new THREE.Group();
    const fine = new THREE.GridHelper(span, span, 0x5d7a40, 0x5d7a40);
    fine.material.transparent = true;
    fine.material.opacity = 0.35;
    const chunks = new THREE.GridHelper(span, span / 16, 0x3c5228, 0x3c5228);
    fine.position.y = chunks.position.y = 0.01;
    this.grid.add(fine, chunks);
    this.scene.add(this.grid);
    this.figure.position.set(offsets[0] - reach - 2.5, 0, 2.5);
    if (frame || !this.framed) {
      this.framed = true;
      const fit = Math.max(width + 2 * reach + 6, height * 1.4);
      this.orbit.target.set(0, height * 0.45, 0);
      this.camera.position.set(fit * 0.35, height * 0.55 + fit * 0.12, fit * 0.95);
    }
    return { height, width };
  }
}
