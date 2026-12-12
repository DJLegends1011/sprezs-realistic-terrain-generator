// The sun's shadows from trees and plants (the terrain shades itself from its heights, in the
// ground pass): their depth as the sun sees them, in two maps, a fine one around where you
// look and a coarse one over the whole ring of real blocks; and the lookup everything lit
// uses to find how much of the sun reaches it.
import * as THREE from 'three';

// Each cascade: texels across, half its width in blocks (the coarse one's follows the ring),
// and how far its depth reaches either side of its centre, along the sun.
const FINE = { size: 2048, radius: 64, reach: 400 };
const COARSE = { size: 4096, radius: 640, reach: 1000 };

export const SHADOWS = /* glsl */ `
precision highp sampler2DShadow;
uniform sampler2DShadow uShadow0;
uniform sampler2DShadow uShadow1;
uniform mat4 uShadowM0;
uniform mat4 uShadowM1;
uniform vec2 uShadowTexel; // a texel's width in blocks, in each cascade
uniform vec2 uShadowDepth; // a block's depth along the sun, in each cascade's depth units
uniform float uShadowOn;
// Nine compared taps a texel apart, each blended between its four texels: soft edges.
float shadowTaps(sampler2DShadow s, vec3 c, float texel) {
  float sum = 0.0;
  for (int i = -1; i <= 1; i++)
    for (int j = -1; j <= 1; j++) sum += texture(s, vec3(c.xy + vec2(i, j) * texel, c.z));
  return sum / 9.0;
}
// Where p (on a surface facing n) falls in a cascade: x, y in the map, z its depth (moved off
// the surface a little, so it doesn't shade itself), w how far from the middle (0.5 at the edge).
vec4 shadowCoord(mat4 m, vec3 p, vec3 n, float texel, float depth, float bias) {
  vec4 c = m * vec4(p + n * texel * 1.5, 1.0);
  vec3 s = c.xyz * 0.5 + 0.5;
  vec2 e = abs(s.xy - 0.5);
  return vec4(s.xy, min(s.z - depth * bias, 1.0), max(e.x, e.y));
}
// How much of the sun reaches p, on a surface facing n: 1 in full sun, 0 behind leaves or a trunk.
float sunShadow(vec3 p, vec3 n) {
  if (uShadowOn < 0.5) return 1.0;
  vec4 a = shadowCoord(uShadowM0, p, n, uShadowTexel.x, uShadowDepth.x, 0.05);
  vec4 b = shadowCoord(uShadowM1, p, n, uShadowTexel.y, uShadowDepth.y, 0.2);
  float coarse = b.w < 0.5 ? mix(shadowTaps(uShadow1, b.xyz, 1.0 / ${COARSE.size}.0), 1.0, smoothstep(0.42, 0.5, b.w)) : 1.0;
  if (a.w >= 0.5) return coarse;
  // Easing from the fine map to the coarse one at its edge.
  return mix(shadowTaps(uShadow0, a.xyz, 1.0 / ${FINE.size}.0), coarse, smoothstep(0.42, 0.48, a.w));
}
`;

export class SunShadows {
  /** Adds the lookup's uniforms to `shared`. */
  constructor(shared) {
    this.cascades = [FINE, COARSE].map((c) => {
      const depth = new THREE.DepthTexture(c.size, c.size, THREE.UnsignedIntType);
      depth.compareFunction = THREE.LessEqualCompare;
      depth.minFilter = depth.magFilter = THREE.LinearFilter;
      const target = new THREE.WebGLRenderTarget(c.size, c.size, { format: THREE.RedFormat, depthTexture: depth });
      const cam = new THREE.OrthographicCamera(-c.radius, c.radius, c.radius, -c.radius, 0, 2 * c.reach);
      return { ...c, depth, target, cam, matrix: new THREE.Matrix4(), key: '' };
    });
    this.u = {
      uShadow0: { value: this.cascades[0].depth },
      uShadow1: { value: this.cascades[1].depth },
      uShadowM0: { value: this.cascades[0].matrix },
      uShadowM1: { value: this.cascades[1].matrix },
      uShadowTexel: { value: new THREE.Vector2() },
      uShadowDepth: { value: new THREE.Vector2(1 / (2 * FINE.reach), 1 / (2 * COARSE.reach)) },
      uShadowOn: { value: 0 },
    };
    Object.assign(shared, this.u);
    this.setCoarseRadius(COARSE.radius);
  }

  /**
   * Makes both maps on the GPU, clear (all in sun). Until a map exists, a shader sampling it
   * has no depth texture there, and WebGL refuses the whole draw: nothing would show before
   * the first trees are planted.
   */
  init(gl) {
    for (const c of this.cascades) {
      gl.setRenderTarget(c.target);
      gl.clear();
    }
    gl.setRenderTarget(null);
  }

  setCoarseRadius(r) {
    const c = this.cascades[1];
    if (c.radius === r && this.u.uShadowTexel.value.y) return;
    c.radius = r;
    Object.assign(c.cam, { left: -r, right: r, top: r, bottom: -r });
    c.cam.updateProjectionMatrix();
    c.key = '';
    this.u.uShadowTexel.value.set((2 * FINE.radius) / FINE.size, (2 * r) / COARSE.size);
  }

  /**
   * Draws the maps with `cast(camera)` (which draws whatever casts shadows), the fine one
   * around `fine` (null for none) and the coarse one around `coarse` (world positions), with
   * the sun toward `sun`. The fine one is drawn every frame (leaves move in the wind); the
   * coarse one only when it moves, the sun moves or `stamp` (what casts) changes.
   */
  draw(gl, fine, coarse, sun, stamp, cast) {
    const [f, c] = this.cascades;
    if (fine) this.drawCascade(gl, f, fine, sun, stamp, cast, true);
    else {
      // None (seen from far off, it would add nothing): everything falls outside it.
      f.matrix.makeScale(0, 0, 0).setPosition(10, 10, 10);
      f.key = '';
    }
    this.drawCascade(gl, c, coarse, sun, stamp, cast, false);
    gl.setRenderTarget(null);
  }

  drawCascade(gl, c, centre, sun, stamp, cast, always) {
    const cam = c.cam;
    // Facing along the sun's light; up is north, unless the sun is straight overhead.
    cam.up.set(0, 1, 0);
    if (Math.abs(sun.y) > 0.999) cam.up.set(0, 0, -1);
    cam.position.copy(sun);
    cam.lookAt(0, 0, 0);
    // The centre moved only by whole texels across the sun's view (and whole blocks along it),
    // so the shadows' edges stay put as the camera moves rather than crawling.
    const texel = (2 * c.radius) / c.size;
    const back = cam.quaternion.clone().invert();
    const v = centre.clone().applyQuaternion(back);
    v.set(Math.round(v.x / texel) * texel, Math.round(v.y / texel) * texel, Math.round(v.z / 8) * 8);
    const key = `${v.x},${v.y},${v.z}|${sun.x},${sun.y},${sun.z}|${stamp}`;
    if (!always && key === c.key) return;
    c.key = key;
    v.applyQuaternion(cam.quaternion);
    cam.position.copy(v).addScaledVector(sun, c.reach);
    cam.updateMatrixWorld();
    c.matrix.multiplyMatrices(cam.projectionMatrix, cam.matrixWorldInverse);
    gl.setRenderTarget(c.target);
    gl.clear();
    cast(cam);
  }
}
