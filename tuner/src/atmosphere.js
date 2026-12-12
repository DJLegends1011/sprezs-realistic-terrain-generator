// The look: sky, sun, haze and the final grade, shared by everything the view draws.
import * as THREE from 'three';
import { SHADOWS } from './shadows.js';

// The sky, the sun and the haze, shared by everything drawn (terrain, water, trees, plants):
// colours are linear and bright as daylight is, and the last pass tone-maps them, as shader
// packs like Bliss do.
export const ATMOSPHERE = /* glsl */ `
uniform vec3 uSun;
uniform vec3 uSunColor;
uniform vec3 uZenith;
uniform vec3 uHorizon;
uniform vec3 uHorizonSun;
uniform vec3 uGlow;
uniform float uFogDensity;
uniform float uFogFalloff;
uniform float uSeaLevel;
uniform float uTime;
vec3 toLinear(vec3 c) {
  return pow(c, vec3(2.2));
}
// The sky's colour looking along d (a unit vector), without the sun's disc: deep blue overhead,
// pale at the horizon, warmer on the sun's side of it (golden when the sun is low), and
// glowing toward the sun.
vec3 skyColour(vec3 d) {
  float s = max(dot(d, uSun), 0.0);
  vec2 a = d.xz / max(length(d.xz), 1e-4), b = uSun.xz / max(length(uSun.xz), 1e-4);
  float side = pow(0.5 + 0.5 * dot(a, b), 2.0);
  vec3 horizon = mix(uHorizon, uHorizonSun, side);
  vec3 glow = uGlow * (0.55 * pow(s, 5.0) + 1.4 * pow(s, 40.0));
  if (d.y < 0.0) return mix(horizon, horizon * 0.6, min(1.0, -d.y * 3.0)) + glow * 0.5;
  return mix(horizon, uZenith, pow(d.y, 0.42)) + glow;
}
// Light on a surface of colour 'albedo' facing n: the sun's by its angle and 'sunlit' (1 in
// full sun, 0 in shadow), the sky's by how much of it the surface faces and 'open' (1 out in
// the open, less in hollows and under leaves), and a little warm light back from the ground.
vec3 lightOf(vec3 albedo, vec3 n, float sunlit, float open) {
  float ndl = max(dot(n, uSun), 0.0);
  vec3 sky = mix((uHorizon + uHorizonSun) * 0.28, uZenith * 1.1, 0.5 + 0.5 * n.y);
  vec3 bounce = vec3(0.32, 0.28, 0.22) * dot(uSunColor, vec3(0.08)) * (0.6 - 0.4 * n.y);
  return albedo * (uSunColor * ndl * sunlit + (sky * 0.55 + bounce) * open);
}
// Haze between the camera and p: thicker low down, thinning with height, and lit by the sun.
vec3 hazeOf(vec3 col, vec3 p) {
  vec3 rd = p - cameraPosition;
  float dist = length(rd);
  rd /= max(dist, 1e-3);
  float b = uFogFalloff;
  float a = uFogDensity * exp(-(cameraPosition.y - uSeaLevel) * b);
  float k = abs(rd.y) > 1e-4 ? (1.0 - exp(-dist * rd.y * b)) / (rd.y * b) : dist;
  return mix(col, skyColour(rd), clamp(1.0 - exp(-a * k), 0.0, 1.0));
}
`;

export const COMMON_FS = /* glsl */ `
precision highp float;
precision highp int;
precision highp sampler2DArray;
uniform sampler2DArray uTex;
varying vec3 vPos;
varying vec3 vNrm;
varying float vDist;
${ATMOSPHERE}
${SHADOWS}
// Block-aligned UVs repeat every block, so take mip levels from the continuous coordinate
// instead; otherwise every block edge shows a seam.
vec4 sampleLayer(float layer, vec2 uv, vec2 cont) {
  return textureGrad(uTex, vec3(uv, layer), dFdx(cont), dFdy(cont));
}
`;

export const TERRAIN_FS = /* glsl */ `
${COMMON_FS}
uniform sampler2D uGrass;
uniform vec4 uMatA[32];
uniform vec4 uMatB[32];
uniform float uBands[64];
uniform float uGrid;
uniform float uRingTint;
uniform float uStride;
// Region of each continent cell (R + 256 G), for dimming all but the selected region.
uniform sampler2D uOwner;
uniform float uOwnerSize;
uniform float uSelected;
varying float vSurf;
varying float vSoil;
varying vec2 vClim;
varying vec2 vGrad;
varying float vAO;
varying float vShadow;
flat varying int vMat;

// A texture layer, or the canyon bed at height y for the BAND marker (-2).
float layerAt(float layer, float y) {
  return layer < -1.5 ? uBands[int(mod(floor(y), 64.0))] : layer;
}

// Minecraft's grass colormap, indexed by temperature and downfall.
vec3 grassTint() {
  float T = vClim.x * 255.0 - 64.0;
  float P = vClim.y * 255.0 * 16.0;
  float t = clamp((T + 8.0) / 25.0, 0.0, 1.0);
  float d = clamp(P / 2000.0, 0.0, 1.0) * t;
  return texture(uGrass, vec2(1.0 - t, 1.0 - d)).rgb;
}

void main() {
  vec3 n = normalize(vNrm);
  vec4 A = uMatA[vMat]; // top, side, overlay, sub
  vec4 B = uMatB[vMat]; // deep, tintTop, tintOverlay
  vec3 albedo;
  // Tops are lit by the ground's slope over a few blocks, sides as the faces they are.
  vec3 lit = normalize(vec3(-vGrad.x, 1.0, -vGrad.y));
  if (n.y > 0.5) {
    albedo = sampleLayer(layerAt(A.x, vPos.y - 0.5), fract(vPos.xz), vPos.xz).rgb;
    if (B.y > 0.5) albedo *= grassTint();
  } else {
    float u = abs(n.x) > 0.5 ? vPos.z : vPos.x;
    vec2 cont = vec2(u, -vPos.y);
    float depth = vSurf - vPos.y;
    float surfBase = ceil(vSurf - 0.001) - 1.0; // bottom of the block holding the surface
    if (vPos.y >= surfBase - 0.001) {
      // The surface block, partial or whole: the texture hangs from its top edge so the
      // grass fringe stays visible on partial layers.
      vec2 uv = vec2(fract(u), clamp(depth, 0.0, 0.999));
      albedo = sampleLayer(layerAt(A.y, vPos.y), uv, cont).rgb;
      if (A.z >= 0.0) {
        vec4 o = sampleLayer(A.z, uv, cont);
        albedo = mix(albedo, o.rgb * (B.z > 0.5 ? grassTint() : vec3(1.0)), o.a);
      }
    } else {
      float layer = (surfBase - vPos.y) < vSoil ? A.w : B.x;
      albedo = sampleLayer(layerAt(layer, vPos.y), vec2(fract(u), 1.0 - fract(vPos.y)), cont).rgb;
    }
    // Deep cross-sections (a ring's edge, cliffs) darker the further down.
    albedo *= mix(1.0, 0.6, clamp(depth / 16.0, 0.0, 1.0));
    lit = n;
  }
  // In the shade of the hills (from the ground pass) and of trees and plants (the sun's maps).
  vec3 col = lightOf(toLinear(albedo), lit, (1.0 - 0.9 * vShadow) * sunShadow(vPos, n), 1.0 - 0.6 * vAO);
  if (uSelected >= 0.0) {
    vec4 o = texture(uOwner, vPos.xz / uOwnerSize);
    float region = floor(o.r * 255.0 + 0.5) + 256.0 * floor(o.g * 255.0 + 0.5);
    if (abs(region - uSelected) > 0.5 && region < 65534.5) col = mix(col, vec3(dot(col, vec3(0.3, 0.55, 0.15))), 0.55) * 0.5;
  }
  if (uGrid > 0.5 && n.y > 0.5) {
    vec2 g = abs(fract(vPos.xz / 16.0 + 0.5) - 0.5) * 16.0;
    col = mix(col, vec3(0.005), 0.55 * (1.0 - smoothstep(0.0, 0.14, min(g.x, g.y))));
  }
  // Debugging: each ring in its own colour.
  if (uRingTint > 0.5) col = mix(col, vec3(mod(log2(uStride), 2.0), mod(log2(uStride) / 2.0, 2.0) > 0.99 ? 1.0 : 0.0, 1.0 - mod(log2(uStride), 2.0)), 0.35);
  gl_FragColor = vec4(hazeOf(col, vPos), 1.0);
}
`;

export const WATER_FS = /* glsl */ `
${COMMON_FS}
uniform float uWaterLayer;
uniform vec3 uWaterTint;
void main() {
  vec3 n0 = normalize(vNrm);
  vec2 cont = n0.y > 0.5 ? vPos.xz : vec2(abs(n0.x) > 0.5 ? vPos.z : vPos.x, -vPos.y);
  vec3 n = n0;
  if (n0.y > 0.5) {
    // Small waves, moving.
    vec2 p = vPos.xz, t = vec2(uTime);
    vec2 g = 0.05 * vec2(cos(p.x * 0.9 + t.x * 1.3 + sin(p.y * 0.7)), cos(p.y * 1.1 - t.y * 1.1 + sin(p.x * 0.6)))
      + 0.025 * vec2(cos(p.x * 2.7 - p.y * 1.9 + t.x * 2.1), cos(p.y * 2.3 + p.x * 1.7 - t.y * 1.8));
    // Fading with distance, before they're too fine to draw (they'd shimmer into stripes).
    n = normalize(vec3(-g.x, 1.0, -g.y) * vec3(1.0 - smoothstep(40.0, 300.0, vDist), 1.0, 1.0 - smoothstep(40.0, 300.0, vDist)));
  }
  vec3 v = normalize(cameraPosition - vPos);
  vec3 body = lightOf(toLinear(sampleLayer(uWaterLayer, fract(cont), cont).rgb * uWaterTint) * 0.55, vec3(0.0, 1.0, 0.0), 1.0, 1.0);
  // The sky and sun reflected, more at grazing angles.
  float f = 0.02 + 0.98 * pow(1.0 - max(dot(n, v), 0.0), 5.0);
  vec3 r = reflect(-v, n);
  vec3 refl = skyColour(r) + uSunColor * 10.0 * pow(max(dot(r, uSun), 0.0), 700.0) * sunShadow(vPos, n0);
  vec3 col = mix(body, refl, n0.y > 0.5 ? f : 0.1);
  gl_FragColor = vec4(hazeOf(col, vPos), mix(0.78, 0.97, f));
}
`;

export const SKY_VS = /* glsl */ `
varying vec3 vDir;
void main() {
  vDir = position;
  gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
  gl_Position.z = gl_Position.w * 0.99999;
}
`;

export const SKY_FS = /* glsl */ `
precision highp float;
varying vec3 vDir;
${ATMOSPHERE}
void main() {
  vec3 d = normalize(vDir);
  vec3 c = skyColour(d);
  // The sun's disc, bright enough to bloom.
  c += uSunColor * 8.0 * smoothstep(0.99955, 0.99975, dot(d, uSun)) * step(0.0, uSun.y);
  gl_FragColor = vec4(c, 1.0);
}
`;

// The last pass: exposure, a filmic curve, a little more colour and contrast, as a shader pack.
export const GRADE = {
  uniforms: {
    tDiffuse: { value: null },
    uExposure: { value: 1.0 },
    uSaturation: { value: 1.2 },
    uContrast: { value: 1.1 },
  },
  vertexShader: /* glsl */ `
varying vec2 vUv;
void main() {
  vUv = uv;
  gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
}
`,
  fragmentShader: /* glsl */ `
uniform sampler2D tDiffuse;
uniform float uExposure;
uniform float uSaturation;
uniform float uContrast;
varying vec2 vUv;
vec3 aces(vec3 x) {
  return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}
void main() {
  vec3 c = aces(texture2D(tDiffuse, vUv).rgb * uExposure);
  float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
  // Vibrance: muted colours gain more than vivid ones, so sunlit moss and grass don't go neon.
  float vivid = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
  c = max(mix(vec3(l), c, 1.0 + (uSaturation - 1.0) * (1.0 - vivid) - 0.15 * vivid * vivid), 0.0);
  c = pow(c, vec3(1.0 / 2.2));
  c = clamp((c - 0.5) * uContrast + 0.5, 0.0, 1.0);
  vec2 q = vUv - 0.5;
  c *= 1.0 - 0.35 * dot(q, q);
  gl_FragColor = vec4(c, 1.0);
}
`,
};

const smooth = (a, b, x) => {
  const t = Math.min(1, Math.max(0, (x - a) / (b - a)));
  return t * t * (3 - 2 * t);
};
const mix3 = (a, b, t) => a.map((v, i) => v + (b[i] - v) * t);

/**
 * The sky and light at `hours` (0–24): the sun rises in the east, crosses the sky tilted
 * `tilt` degrees to the south (as shader packs tilt its path, so midday light comes from an
 * angle) and sets in the west; at night a dim moon opposite. Colours are linear.
 */
export function skyAt(hours, tilt = 35) {
  const theta = ((hours - 6) / 12) * Math.PI;
  const t = (tilt * Math.PI) / 180;
  const sun = new THREE.Vector3(Math.cos(theta), Math.sin(theta) * Math.cos(t), Math.sin(theta) * Math.sin(t)).normalize();
  const e = sun.y;
  const day = smooth(-0.08, 0.22, e);
  // Low sun: warm, then red at the horizon.
  const low = 1 - smooth(0.05, 0.45, e);
  const sunlight = mix3([1.0, 0.93, 0.82], [1.0, 0.52, 0.24], low).map((v) => v * 2.9 * smooth(-0.03, 0.08, e));
  const zenith = mix3([0.014, 0.022, 0.055], mix3([0.075, 0.2, 0.62], [0.12, 0.17, 0.42], low), day);
  // The horizon away from the sun, and on its side (gold when it's low).
  const horizon = mix3([0.04, 0.055, 0.095], mix3([0.48, 0.64, 0.92], [0.36, 0.42, 0.64], low), day);
  const horizonSun = mix3([0.05, 0.065, 0.11], mix3([0.62, 0.74, 0.94], [1.15, 0.6, 0.26], low * low), day);
  const glow = mix3([0.9, 0.85, 0.7], [1.2, 0.55, 0.22], low).map((v) => v * 0.55 * day);
  if (e > -0.02) return { sun, sunColor: sunlight, zenith, horizon, horizonSun, glow, night: false };
  // Night: moonlight from the other side, faint and blue.
  const moon = sun.clone().negate();
  const k = smooth(0.0, 0.2, -e);
  return { sun: moon, sunColor: [0.24 * k, 0.3 * k, 0.45 * k], zenith, horizon, horizonSun, glow: [0, 0, 0], night: true };
}
